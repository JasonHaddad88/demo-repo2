package app.drivedeck;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import app.drivedeck.obd.BluetoothTransport;
import app.drivedeck.obd.Dtc;
import app.drivedeck.obd.ObdSession;
import app.drivedeck.obd.ObdTransport;
import app.drivedeck.obd.Pid;
import app.drivedeck.obd.SimulatedCar;
import app.drivedeck.ui.GMeterView;
import app.drivedeck.ui.GaugeView;
import app.drivedeck.ui.Palette;
import app.drivedeck.ui.StatTile;

/**
 * DriveDeck: a dashboard for the phone or the car's head unit.
 *
 * DRIVE   - speedometer (GPS, or the car's own speed when an OBD adapter is connected),
 *           rev counter and trip computer.
 * G-FORCE - live acceleration/braking/cornering meter from the motion sensor.
 * ENGINE  - live engine data and check-engine codes through a Bluetooth ELM327 adapter,
 *           or a simulated drive in Demo mode.
 */
public class MainActivity extends Activity {

    static final int TAB_DRIVE = 0;
    static final int TAB_G = 1;
    static final int TAB_ENGINE = 2;
    private static final String[] TAB_NAMES = {"DRIVE", "G-FORCE", "ENGINE"};
    private static final int REQ_LOCATION = 1;
    private static final int REQ_BLUETOOTH = 2;

    final Hub hub = new Hub();
    final TripComputer trip = new TripComputer();
    final TripComputer demoTrip = new TripComputer();
    private GpsSource gps;
    private GForceSource gforce;
    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private long lastSaveMs;

    // OBD state (touched on the UI thread only).
    ObdSession obd;
    SimulatedCar demoCar;
    boolean demo;
    boolean obdBusy;
    String obdStatus = "Not connected";
    ObdSession.CodeReport codes;

    int tab = TAB_DRIVE;
    private FrameLayout content;
    private TextView[] tabViews;
    private TextView gpsChip;
    private TextView obdChip;

    // DRIVE views.
    GaugeView speedGauge;
    GaugeView rpmGauge;
    private StatTile tTrip, tTime, tAvg, tMax, tHeading, tAlt, tEco, tCoolant;

    // G-FORCE views.
    GMeterView gMeter;
    private StatTile gLatTile, gLonTile, gAccTile, gBrkTile, gLeftTile, gRightTile;

    // ENGINE views.
    private final StatTile[] eTiles = new StatTile[12];
    private TextView eStatus, eHint, eCodes, eMil;
    private Button eConnect, eDemo, eDisconnect, eRead, eClear;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            tick();
            ui.postDelayed(this, 50);
        }
    };

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("drivedeck", MODE_PRIVATE);
        trip.load(prefs);
        gps = new GpsSource(this, hub);
        gforce = new GForceSource(this, hub);
        buildUi();
        if (Build.VERSION.SDK_INT >= 23 && !hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        gps.start();
        gforce.start(getWindowManager().getDefaultDisplay().getRotation());
        ui.removeCallbacks(ticker);
        ui.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        gps.stop();
        gforce.stop();
        ui.removeCallbacks(ticker);
        trip.save(prefs);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopObd(false);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        gforce.setRotation(getWindowManager().getDefaultDisplay().getRotation());
        buildUi();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQ_LOCATION) {
            gps.stop();
            gps.start();
        } else if (requestCode == REQ_BLUETOOTH) {
            if (granted) pickAdapter();
            else toast("Bluetooth permission is needed to talk to the OBD adapter.");
        }
    }

    // ------------------------------------------------------------------ tick

    /** Runs 20 times a second: feeds the trip computer and refreshes the visible screen. */
    void tick() {
        long now = SystemClock.elapsedRealtime();
        ObdSession s = obd;
        boolean live = s != null && s.isConnected();

        float obdSpeed = live ? s.get(Pid.SPEED) : Float.NaN;
        float speed;
        String source;
        if (!Float.isNaN(obdSpeed)) {
            speed = obdSpeed;
            source = demo ? "DEMO" : "CAR";
        } else if (hub.gpsFresh(now)) {
            speed = hub.gpsSpeedKmh;
            source = "GPS";
        } else {
            speed = Float.NaN;
            source = gpsProblem();
        }
        float fuelLph = live ? s.fuelRateLph() : Float.NaN;
        TripComputer t = demo ? demoTrip : trip;
        t.update(speed, fuelLph, now);

        if (demo && demoCar != null && live) {
            hub.gLat = (float) demoCar.lateralG();
            hub.gLon = (float) demoCar.longitudinalG();
            hub.updatePeaks();
        }

        updateChips(now, live);
        switch (tab) {
            case TAB_DRIVE: renderDrive(speed, source, t, s, live, fuelLph); break;
            case TAB_G: renderG(); break;
            default: renderEngine(s, live, speed, fuelLph); break;
        }

        if (!demo && now - lastSaveMs > 10000) {
            trip.save(prefs);
            lastSaveMs = now;
        }
    }

    private void renderDrive(float speed, String source, TripComputer t, ObdSession s, boolean live, float fuelLph) {
        speedGauge.setLabel("SPEED · " + source);
        speedGauge.setValue(speed);
        rpmGauge.setLabel(live ? "RPM" : "RPM · NEEDS OBD");
        rpmGauge.setValue(live ? s.get(Pid.RPM) : Float.NaN);

        tTrip.set(fmt(t.distanceKm, 1), "km");
        tTime.set(duration(t.movingSec), "");
        tAvg.set(fmt(t.avgKmh(), 0), "km/h");
        tMax.set(t.maxKmh > 0 ? fmt(t.maxKmh, 0) : "—", "km/h");

        float heading = demo ? Float.NaN : hub.headingDeg;
        tHeading.set(Float.isNaN(heading) ? "—" : compass(heading) + " " + Math.round(heading) + "°", "");
        tAlt.set(demo ? "—" : fmt(hub.altitudeM, 0), "m");

        if (!Float.isNaN(fuelLph) && !Float.isNaN(speed) && speed > 5) {
            float l100 = fuelLph / speed * 100f;
            tEco.set(fmt(l100, 1), "L/100km");
            tEco.setValueColor(l100 < 6.5f ? Palette.GOOD : l100 < 10f ? Palette.TEXT : Palette.WARN);
        } else if (!Float.isNaN(fuelLph)) {
            tEco.set(fmt(fuelLph, 1), "L/h");
            tEco.setValueColor(Palette.TEXT);
        } else {
            tEco.set("—", "L/100km");
            tEco.setValueColor(Palette.TEXT);
        }

        float coolant = live ? s.get(Pid.COOLANT_TEMP) : Float.NaN;
        tCoolant.set(fmt(coolant, 0), "°C");
        tCoolant.setValueColor(coolantColor(coolant));
    }

    private void renderG() {
        boolean on = hub.gAvailable || hub.gSimulated;
        gMeter.setAvailable(on);
        if (!on) return;
        float lat = hub.gLat;
        float lon = hub.gLon;
        gMeter.setG(lat, lon);
        gLatTile.set(fmt(Math.abs(lat), 2) + (lat > 0.03f ? " R" : lat < -0.03f ? " L" : ""), "g");
        gLonTile.set(fmt(Math.abs(lon), 2) + (lon > 0.03f ? " ▲" : lon < -0.03f ? " ▼" : ""), "g");
        gAccTile.set(fmt(hub.peakAccel, 2), "g");
        gBrkTile.set(fmt(hub.peakBrake, 2), "g");
        gLeftTile.set(fmt(hub.peakLeft, 2), "g");
        gRightTile.set(fmt(hub.peakRight, 2), "g");
    }

    private void renderEngine(ObdSession s, boolean live, float speed, float fuelLph) {
        eStatus.setText(obdStatus);
        eStatus.setTextColor(live ? Palette.GOOD : obdBusy ? Palette.WARN : Palette.DIM);
        float[] v = new float[12];
        for (int i = 0; i < v.length; i++) v[i] = Float.NaN;
        if (live) {
            v[0] = s.get(Pid.RPM);
            v[1] = s.get(Pid.SPEED);
            v[2] = s.get(Pid.COOLANT_TEMP);
            v[3] = s.get(Pid.INTAKE_TEMP);
            v[4] = s.get(Pid.ENGINE_LOAD);
            v[5] = s.get(Pid.THROTTLE);
            v[6] = s.batteryVolts();
            v[7] = s.get(Pid.FUEL_LEVEL);
            v[8] = fuelLph;
            v[9] = !Float.isNaN(fuelLph) && !Float.isNaN(speed) && speed > 5 ? fuelLph / speed * 100f : Float.NaN;
            v[10] = s.get(Pid.AMBIENT_TEMP);
            v[11] = s.get(Pid.TIMING_ADVANCE);
        }
        eTiles[0].set(fmt(v[0], 0), "rpm");
        eTiles[1].set(fmt(v[1], 0), "km/h");
        eTiles[2].set(fmt(v[2], 0), "°C");
        eTiles[2].setValueColor(coolantColor(v[2]));
        eTiles[3].set(fmt(v[3], 0), "°C");
        eTiles[4].set(fmt(v[4], 0), "%");
        eTiles[5].set(fmt(v[5], 0), "%");
        eTiles[6].set(fmt(v[6], 1), "V");
        eTiles[6].setValueColor(Float.isNaN(v[6]) || v[6] >= 12.2f ? Palette.TEXT : Palette.WARN);
        eTiles[7].set(fmt(v[7], 0), "%");
        eTiles[7].setValueColor(Float.isNaN(v[7]) || v[7] > 12 ? Palette.TEXT : Palette.WARN);
        eTiles[8].set(fmt(v[8], 1), "L/h");
        eTiles[9].set(fmt(v[9], 1), "L/100km");
        eTiles[10].set(fmt(v[10], 0), "°C");
        eTiles[11].set(fmt(v[11], 1), "°");
        updateEngineControls(live);
    }

    // ------------------------------------------------------------------- OBD

    private void pickAdapter() {
        if (Build.VERSION.SDK_INT >= 31 && !hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_BLUETOOTH);
            return;
        }
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            toast("This device has no Bluetooth.");
            return;
        }
        if (!adapter.isEnabled()) {
            toast("Turn on Bluetooth first.");
            return;
        }
        Set<BluetoothDevice> bonded;
        try {
            bonded = adapter.getBondedDevices();
        } catch (SecurityException e) {
            toast("Bluetooth permission is needed to talk to the OBD adapter.");
            return;
        }
        if (bonded == null || bonded.isEmpty()) {
            dialog("Pair your adapter first",
                    "1. Plug the ELM327 adapter into the OBD-II port under the dashboard on the driver's side.\n"
                            + "2. Turn the ignition ON.\n"
                            + "3. In Android Settings > Bluetooth, pair with it (it's usually called OBDII, "
                            + "and the PIN is 1234 or 0000).\n"
                            + "4. Come back and tap CONNECT ADAPTER.");
            return;
        }
        // Put likely adapters first.
        final List<BluetoothDevice> devices = new ArrayList<BluetoothDevice>();
        List<String> names = new ArrayList<String>();
        String lastAddress = prefs.getString("adapter", "");
        for (int pass = 0; pass < 2; pass++) {
            for (BluetoothDevice d : bonded) {
                String name = d.getName() == null ? d.getAddress() : d.getName();
                boolean likely = d.getAddress().equals(lastAddress)
                        || name.toUpperCase(Locale.US).matches(".*(OBD|ELM|V-LINK|VLINK|VGATE|VEEPEAK|KONNWEI|SCAN).*");
                if ((pass == 0) == likely) {
                    devices.add(d);
                    names.add(name + (d.getAddress().equals(lastAddress) ? "  (last used)" : ""));
                }
            }
        }
        new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK)
                .setTitle("Choose your OBD adapter")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        final BluetoothDevice device = devices.get(which);
                        prefs.edit().putString("adapter", device.getAddress()).apply();
                        startObd(new ObdSession.Opener() {
                            @Override public ObdTransport open() throws IOException {
                                return BluetoothTransport.connect(device);
                            }
                        }, false);
                    }
                })
                .show();
    }

    void startDemo() {
        final SimulatedCar car = new SimulatedCar();
        demoCar = car;
        demoTrip.reset();
        hub.resetPeaks();
        startObd(new ObdSession.Opener() {
            @Override public ObdTransport open() { return car; }
        }, true);
    }

    private void startObd(ObdSession.Opener opener, boolean demoMode) {
        stopObd(false);
        demo = demoMode;
        hub.gSimulated = demoMode;
        codes = null;
        obdBusy = true;
        final ObdSession[] holder = new ObdSession[1];
        ObdSession session = new ObdSession(opener, new ObdSession.Listener() {
            @Override public void onStatus(final String text, final boolean connected, final boolean busy) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (obd != holder[0]) return; // an old session
                        obdStatus = (demo ? "DEMO · " : "") + text;
                        obdBusy = busy;
                        if (!connected && !busy) endDemoState();
                        refreshCodes();
                    }
                });
            }

            @Override public void onCodes(final ObdSession.CodeReport report) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (obd != holder[0]) return;
                        codes = report;
                        refreshCodes();
                    }
                });
            }
        });
        holder[0] = session;
        obd = session;
        session.start();
        refreshCodes();
    }

    private void stopObd(boolean announce) {
        if (obd != null) {
            obd.stop();
            obd = null;
        }
        endDemoState();
        obdBusy = false;
        if (announce) obdStatus = "Disconnected";
    }

    private void endDemoState() {
        if (demo) {
            demo = false;
            demoCar = null;
            hub.gSimulated = false;
            hub.gLat = hub.gLon = 0;
            hub.resetPeaks();
        }
    }

    private void confirmClear() {
        dialog("Clear trouble codes?",
                "This turns off the check-engine light and erases the stored codes.\n\n"
                        + "It also resets the emissions readiness checks, which need some normal driving "
                        + "to complete again. If the problem isn't fixed, the light will come back.\n\n"
                        + "Best done with the engine off and the ignition ON.",
                "CLEAR CODES", new Runnable() {
                    @Override public void run() {
                        if (obd != null) obd.requestClearCodes();
                    }
                });
    }

    // ---------------------------------------------------------------- layout

    private void buildUi() {
        boolean land = isLandscape();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Palette.BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(land ? 14 : 6), 0, dp(10), 0);
        if (land) {
            TextView brand = new TextView(this);
            SpannableString s = new SpannableString("DRIVEDECK");
            s.setSpan(new ForegroundColorSpan(Palette.ACCENT), 5, 9, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            brand.setText(s);
            brand.setTextColor(Palette.TEXT);
            brand.setTypeface(Palette.bold());
            brand.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            bar.addView(brand);
            bar.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 1f));
        }
        tabViews = new TextView[TAB_NAMES.length];
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int index = i;
            TextView t = new TextView(this);
            t.setText(TAB_NAMES[i]);
            t.setTypeface(Palette.bold());
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(16), dp(8), dp(16), dp(8));
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(index); }
            });
            LinearLayout.LayoutParams lp = land
                    ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(2), dp(6), dp(2), dp(6));
            bar.addView(t, lp);
            tabViews[i] = t;
        }
        if (land) bar.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 1f));
        gpsChip = chip();
        obdChip = chip();
        bar.addView(gpsChip);
        bar.addView(obdChip);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        selectTab(tab);
    }

    void selectTab(int index) {
        tab = index;
        for (int i = 0; i < tabViews.length; i++) {
            boolean on = i == index;
            tabViews[i].setTextColor(on ? Palette.ACCENT : Palette.DIM);
            tabViews[i].setBackground(on ? rounded(Palette.PANEL, Palette.alpha(Palette.ACCENT, 120), 18) : null);
        }
        content.removeAllViews();
        boolean land = isLandscape();
        View screen = index == TAB_DRIVE ? buildDrive(land) : index == TAB_G ? buildG(land) : buildEngine(land);
        content.addView(screen);
        tick();
    }

    private View buildDrive(boolean land) {
        speedGauge = new GaugeView(this).scale(0, 200, 20, 2, Float.NaN).text("SPEED", "km/h", 0);
        rpmGauge = new GaugeView(this).scale(0, 7000, 1000, 4, 6500).tickLabels(1000).text("RPM", "rpm", 0);
        tTrip = tile("TRIP");
        tTime = tile("DRIVE TIME");
        tAvg = tile("AVG SPEED");
        tMax = tile("TOP SPEED");
        tHeading = tile("HEADING");
        tAlt = tile("ALTITUDE");
        tEco = tile("ECONOMY");
        tCoolant = tile("COOLANT");
        tTrip.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                dialog("Reset trip?", "Distance, drive time, average and top speed go back to zero.",
                        "RESET", new Runnable() {
                            @Override public void run() {
                                (demo ? demoTrip : trip).reset();
                                trip.save(prefs);
                            }
                        });
                return true;
            }
        });
        View tiles = grid(2, tTrip, tTime, tAvg, tMax, tHeading, tAlt, tEco, tCoolant);
        TextView hint = caption("Long-press TRIP to reset it.");

        LinearLayout root = new LinearLayout(this);
        root.setPadding(dp(8), 0, dp(8), dp(6));
        if (land) {
            root.setOrientation(LinearLayout.HORIZONTAL);
            root.addView(speedGauge, hw(1.25f));
            root.addView(rpmGauge, hw(1f));
            LinearLayout right = vertical();
            right.addView(tiles, vw(1f));
            right.addView(hint);
            root.addView(right, hw(1.15f));
        } else {
            root.setOrientation(LinearLayout.VERTICAL);
            root.addView(speedGauge, vw(1.25f));
            root.addView(rpmGauge, vw(0.85f));
            root.addView(tiles, vw(1.3f));
            root.addView(hint);
        }
        return root;
    }

    private View buildG(boolean land) {
        gMeter = new GMeterView(this);
        gLatTile = tile("CORNERING");
        gLonTile = tile("ACCEL / BRAKE");
        gAccTile = tile("PEAK ACCEL");
        gBrkTile = tile("PEAK BRAKING");
        gLeftTile = tile("PEAK LEFT");
        gRightTile = tile("PEAK RIGHT");
        View tiles = grid(2, gLatTile, gLonTile, gAccTile, gBrkTile, gLeftTile, gRightTile);

        Button zero = button("ZERO SENSOR", new View.OnClickListener() {
            @Override public void onClick(View v) {
                gforce.zero();
                toast("Hold still: learning which way is level…");
            }
        });
        Button reset = button("RESET PEAKS", new View.OnClickListener() {
            @Override public void onClick(View v) { hub.resetPeaks(); }
        });
        LinearLayout buttons = horizontal();
        buttons.addView(zero, hw(1f));
        buttons.addView(reset, hw(1f));
        TextView hint = caption(hub.gAvailable
                ? "Mount the phone firmly, stop the car, then tap ZERO SENSOR."
                : "This device has no motion sensor. Use your phone, or start Demo mode in ENGINE.");

        LinearLayout root = new LinearLayout(this);
        root.setPadding(dp(8), 0, dp(8), dp(6));
        if (land) {
            root.setOrientation(LinearLayout.HORIZONTAL);
            root.addView(gMeter, hw(1.1f));
            LinearLayout right = vertical();
            right.addView(tiles, vw(1f));
            right.addView(buttons);
            right.addView(hint);
            root.addView(right, hw(1f));
        } else {
            root.setOrientation(LinearLayout.VERTICAL);
            root.addView(gMeter, vw(1.3f));
            root.addView(tiles, vw(1f));
            root.addView(buttons);
            root.addView(hint);
        }
        return root;
    }

    private View buildEngine(boolean land) {
        LinearLayout col = vertical();
        col.setPadding(dp(10), dp(2), dp(10), dp(12));

        eStatus = new TextView(this);
        eStatus.setTypeface(Palette.bold());
        eStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        col.addView(eStatus);

        LinearLayout buttons = horizontal();
        eConnect = button("CONNECT ADAPTER", new View.OnClickListener() {
            @Override public void onClick(View v) { pickAdapter(); }
        });
        eDemo = button("DEMO MODE", new View.OnClickListener() {
            @Override public void onClick(View v) { startDemo(); }
        });
        eDisconnect = button("DISCONNECT", new View.OnClickListener() {
            @Override public void onClick(View v) { stopObd(true); refreshCodes(); }
        });
        buttons.addView(eConnect, hw(1.3f));
        buttons.addView(eDemo, hw(1f));
        buttons.addView(eDisconnect, hw(1f));
        col.addView(buttons);

        eHint = caption("Needs a Bluetooth ELM327 OBD-II adapter (about $15–25) plugged in under the "
                + "dashboard on the driver's side and paired in Android's Bluetooth settings. "
                + "No adapter yet? Tap DEMO MODE to see a simulated drive.");
        col.addView(eHint);

        String[] labels = {"RPM", "SPEED", "COOLANT", "INTAKE AIR", "ENGINE LOAD", "THROTTLE",
                "BATTERY", "FUEL LEVEL", "FUEL RATE", "ECONOMY", "OUTSIDE", "TIMING"};
        for (int i = 0; i < labels.length; i++) eTiles[i] = tile(labels[i]);
        int cols = land ? 4 : 2;
        int rows = (eTiles.length + cols - 1) / cols;
        col.addView(grid(cols, eTiles), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, rows * dp(land ? 74 : 80)));

        LinearLayout codesHeader = horizontal();
        codesHeader.setGravity(Gravity.CENTER_VERTICAL);
        codesHeader.setPadding(0, dp(14), 0, dp(4));
        TextView title = new TextView(this);
        title.setText("CHECK ENGINE LIGHT");
        title.setTypeface(Palette.bold());
        title.setTextColor(Palette.ACCENT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        codesHeader.addView(title);
        eMil = new TextView(this);
        eMil.setTypeface(Palette.bold());
        eMil.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        eMil.setPadding(dp(10), dp(2), dp(10), dp(2));
        LinearLayout.LayoutParams milLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        milLp.leftMargin = dp(10);
        codesHeader.addView(eMil, milLp);
        col.addView(codesHeader);

        LinearLayout codeButtons = horizontal();
        eRead = button("READ CODES", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (obd != null) obd.requestCodes();
                toast("Reading codes…");
            }
        });
        eClear = button("CLEAR CODES", new View.OnClickListener() {
            @Override public void onClick(View v) { confirmClear(); }
        });
        codeButtons.addView(eRead, hw(1f));
        codeButtons.addView(eClear, hw(1f));
        col.addView(codeButtons);

        eCodes = new TextView(this);
        eCodes.setTextColor(Palette.TEXT);
        eCodes.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        eCodes.setLineSpacing(dp(3), 1f);
        eCodes.setPadding(dp(14), dp(12), dp(14), dp(12));
        eCodes.setBackground(rounded(Palette.PANEL, Palette.PANEL_EDGE, 10));
        LinearLayout.LayoutParams codesLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        codesLp.topMargin = dp(4);
        col.addView(eCodes, codesLp);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        refreshCodes();
        return scroll;
    }

    private void updateEngineControls(boolean live) {
        if (eConnect == null) return;
        boolean active = obd != null && (live || obdBusy);
        eConnect.setVisibility(active ? View.GONE : View.VISIBLE);
        eDemo.setVisibility(active ? View.GONE : View.VISIBLE);
        eDisconnect.setVisibility(active ? View.VISIBLE : View.GONE);
        eHint.setVisibility(active ? View.GONE : View.VISIBLE);
        eRead.setEnabled(live);
        eClear.setEnabled(live);
    }

    void refreshCodes() {
        if (eCodes == null) return;
        boolean live = obd != null && obd.isConnected();
        if (codes == null) {
            eMil.setText(live ? "…" : "UNKNOWN");
            eMil.setTextColor(Palette.DIM);
            eMil.setBackground(rounded(Palette.PANEL, Palette.PANEL_EDGE, 12));
            eCodes.setText(live || obdBusy ? "Reading…" : "Connect to the car to read trouble codes.");
            eCodes.setTextColor(Palette.DIM);
            updateEngineControls(live);
            return;
        }
        boolean on = codes.milOn;
        eMil.setText(on ? "ON" : "OFF");
        eMil.setTextColor(on ? Palette.HOT : Palette.GOOD);
        eMil.setBackground(rounded(Palette.alpha(on ? Palette.HOT : Palette.GOOD, 30),
                on ? Palette.HOT : Palette.GOOD, 12));

        StringBuilder b = new StringBuilder();
        if (codes.note != null) b.append(codes.note).append("\n\n");
        if (codes.error != null) {
            b.append(codes.error);
        } else if (codes.stored.isEmpty() && codes.pending.isEmpty()) {
            b.append("No trouble codes. All clear.");
        } else {
            for (String c : codes.stored) b.append(c).append("   ").append(Dtc.describe(c)).append('\n');
            for (String c : codes.pending) {
                b.append(c).append("   ").append(Dtc.describe(c)).append("  (pending: not confirmed yet)\n");
            }
            b.append("\nCodes starting with P1 are Honda-specific. Search the code with \"Civic\" for details.");
        }
        eCodes.setText(b.toString().trim());
        eCodes.setTextColor(Palette.TEXT);
        updateEngineControls(live);
    }

    private void updateChips(long now, boolean live) {
        int gpsColor;
        if (hub.gpsFresh(now)) gpsColor = Palette.GOOD;
        else if (hub.gpsState == Hub.GPS_SEARCHING) gpsColor = Palette.WARN;
        else gpsColor = Palette.DIM;
        setChip(gpsChip, "GPS", gpsColor);
        if (demo) setChip(obdChip, "DEMO", Palette.ACCENT2);
        else setChip(obdChip, "OBD", live ? Palette.GOOD : obdBusy ? Palette.WARN : Palette.DIM);
    }

    // --------------------------------------------------------------- helpers

    private String gpsProblem() {
        switch (hub.gpsState) {
            case Hub.GPS_NO_PERMISSION: return "NO GPS PERMISSION";
            case Hub.GPS_OFF: return "GPS OFF";
            case Hub.GPS_SEARCHING: return "FINDING GPS";
            default: return "NO GPS";
        }
    }

    private boolean isLandscape() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private boolean hasPermission(String permission) {
        return Build.VERSION.SDK_INT < 23 || checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private StatTile tile(String label) {
        return new StatTile(this, label);
    }

    /** Lays cells out in rows of {@code cols}, each cell sharing the space equally. */
    private View grid(int cols, View... cells) {
        LinearLayout g = vertical();
        for (int i = 0; i < cells.length; i += cols) {
            LinearLayout row = horizontal();
            for (int j = 0; j < cols; j++) {
                View cell = i + j < cells.length ? cells[i + j] : new Space(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                row.addView(cell, lp);
            }
            g.addView(row, vw(1f));
        }
        return g;
    }

    private Button button(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setTypeface(Palette.bold());
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(Palette.TEXT);
        b.setAllCaps(false);
        b.setMinHeight(dp(52));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, rounded(Palette.alpha(Palette.ACCENT, 70), Palette.ACCENT, 12));
        bg.addState(new int[]{-android.R.attr.state_enabled}, rounded(Palette.PANEL, Palette.TRACK, 12));
        bg.addState(new int[]{}, rounded(Palette.PANEL, Palette.alpha(Palette.ACCENT, 140), 12));
        b.setBackground(bg);
        b.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView caption(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Palette.DIM);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setPadding(dp(4), dp(6), dp(4), dp(4));
        return t;
    }

    private TextView chip() {
        TextView t = new TextView(this);
        t.setTypeface(Palette.bold());
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setPadding(dp(8), dp(4), dp(4), dp(4));
        return t;
    }

    private static void setChip(TextView chip, String name, int color) {
        SpannableString s = new SpannableString("● " + name);
        s.setSpan(new ForegroundColorSpan(color), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        chip.setText(s);
        chip.setTextColor(color == Palette.DIM ? Palette.DIM : Palette.TEXT);
    }

    private GradientDrawable rounded(int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        d.setStroke(Math.max(1, dp(1)), stroke);
        return d;
    }

    private LinearLayout vertical() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout horizontal() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    /** Weighted width inside a horizontal layout. */
    private LinearLayout.LayoutParams hw(float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        return lp;
    }

    /** Weighted height inside a vertical layout. */
    private LinearLayout.LayoutParams vw(float weight) {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, weight);
    }

    private void dialog(String title, String message) {
        new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK)
                .setTitle(title).setMessage(message).setPositiveButton("OK", null).show();
    }

    private void dialog(String title, String message, String action, final Runnable onConfirm) {
        new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK)
                .setTitle(title).setMessage(message)
                .setNegativeButton("CANCEL", null)
                .setPositiveButton(action, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { onConfirm.run(); }
                })
                .show();
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private static int coolantColor(float c) {
        if (Float.isNaN(c)) return Palette.TEXT;
        if (c < 60) return Palette.ACCENT;  // still warming up
        if (c > 105) return Palette.HOT;    // running hot
        return Palette.TEXT;
    }

    static String fmt(double v, int decimals) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "—";
        return decimals == 0 ? String.valueOf(Math.round(v)) : String.format(Locale.US, "%." + decimals + "f", v);
    }

    static String duration(double seconds) {
        long s = (long) seconds;
        return s >= 3600
                ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
                : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    static String compass(float deg) {
        String[] dirs = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return dirs[(int) Math.floor(((deg % 360) + 360 + 22.5) % 360 / 45)];
    }
}
