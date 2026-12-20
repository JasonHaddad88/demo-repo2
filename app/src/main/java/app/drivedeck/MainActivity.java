package app.drivedeck;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import app.drivedeck.obd.BatteryTest;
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
import app.drivedeck.ui.WarmupBar;

/**
 * DriveDeck: a dashboard for the phone or the car's head unit.
 *
 * DRIVE   - speedometer (GPS, or the car's own speed with an OBD adapter), rev counter,
 *           warm-up guide and trip computer.
 * G-FORCE - live acceleration/braking/cornering meter from the motion sensor.
 * ENGINE  - live engine data judged against healthy ranges, fuel trims, check-engine codes
 *           and a winter battery test, through a Bluetooth ELM327 adapter (or Demo mode).
 * TRIPS   - automatic trip logbook with fuel used and cost.
 */
public class MainActivity extends Activity {

    static final int TAB_DRIVE = 0;
    static final int TAB_G = 1;
    static final int TAB_ENGINE = 2;
    static final int TAB_TRIPS = 3;
    private static final String[] TAB_NAMES = {"DRIVE", "G-FORCE", "ENGINE", "TRIPS"};
    private static final int REQ_LOCATION = 1;
    private static final int REQ_BLUETOOTH = 2;

    final Hub hub = new Hub();
    final TripComputer trip = new TripComputer();
    final TripComputer demoTrip = new TripComputer();
    final TripLog tripLog = new TripLog();
    private GpsSource gps;
    private GForceSource gforce;
    Alerts alerts;
    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private long lastSaveMs;
    private int tickCount;

    float fuelPrice;
    float fallbackLPer100;

    // OBD state (UI thread only).
    ObdSession obd;
    SimulatedCar demoCar;
    boolean demo;
    boolean obdBusy;
    String obdStatus = "Not connected";
    ObdSession.CodeReport codes;
    BatteryTest.Snapshot battery;
    private final Set<String> announcedCodes = new HashSet<String>();

    // Alert state.
    String bannerText;
    int bannerLevel;
    private long lowVoltSince;
    private long highVoltSince;
    private boolean coldSeen;
    private boolean warmAnnounced;

    int tab = TAB_DRIVE;
    private FrameLayout content;
    private TextView[] tabViews;
    private TextView gpsChip;
    private TextView obdChip;
    private TextView banner;

    // DRIVE views.
    GaugeView speedGauge;
    GaugeView rpmGauge;
    private WarmupBar warmup;
    private StatTile tTrip, tTime, tAvg, tMax, tHeading, tAlt, tEco, tCoolant;

    // G-FORCE views.
    GMeterView gMeter;
    private StatTile gLatTile, gLonTile, gAccTile, gBrkTile, gLeftTile, gRightTile;

    // ENGINE views.
    private static final String[] ENGINE_LABELS = {"RPM", "SPEED", "COOLANT", "INTAKE AIR",
            "ENGINE LOAD", "THROTTLE", "BATTERY", "FUEL LEVEL", "FUEL RATE", "ECONOMY",
            "SHORT TRIM", "LONG TRIM", "FUEL MIX", "MANIFOLD", "TIMING", "OUTSIDE"};
    private static final String[] ENGINE_HINTS = {"idle 650–800", "", "85–100", "< 60",
            "idle 15–30", "", "", "", "idle 0.6–1", "rated 5.5–8",
            "±10", "±5 ideal", "", "idle 25–35", "idle 5–15", ""};
    private final StatTile[] eTiles = new StatTile[ENGINE_LABELS.length];
    ScrollView engineScroll;
    private TextView eStatus, eHint, eCodes, eMil, eBattery;
    private Button eConnect, eDemo, eDisconnect, eRead, eClear, eSound, eBatteryStart;

    // TRIPS views.
    ScrollView tripsScroll;
    private TextView tCurrent;
    private StatTile mDistance, mFuel, mCost;
    private LinearLayout tripList;
    private Button priceButton, fallbackButton;
    private int tripListVersion = -1;
    private int tripLogVersion;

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
        fuelPrice = prefs.getFloat("fuel_price", 1.55f);
        fallbackLPer100 = prefs.getFloat("fallback_l100", 7.0f);
        trip.load(prefs);
        tripLog.load(prefs.getString("trips", ""));
        if (tripLog.restoreActive(prefs.getString("trip_active", ""), SystemClock.elapsedRealtime(),
                System.currentTimeMillis(), fallbackLPer100)) {
            saveTrips();
        }
        alerts = new Alerts(this, prefs.getBoolean("sound", true));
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
        saveTrips();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopObd(false);
        alerts.shutdown();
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

    /** Runs 20 times a second: feeds the trip computers, checks alerts, refreshes the screen. */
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
        if (!demo && tripLog.update(now, System.currentTimeMillis(), speed, fuelLph, fallbackLPer100)) {
            tripLogVersion++;
            saveTrips();
        }

        if (demo && demoCar != null && live) {
            hub.gLat = (float) demoCar.lateralG();
            hub.gLon = (float) demoCar.longitudinalG();
            hub.updatePeaks();
        }

        if (tickCount++ % 20 == 0) checkAlerts(now, live, s);
        renderBanner();
        updateChips(now, live);
        switch (tab) {
            case TAB_DRIVE: renderDrive(speed, source, t, s, live, fuelLph); break;
            case TAB_G: renderG(); break;
            case TAB_ENGINE: renderEngine(s, live, speed, fuelLph); break;
            default: renderTrips(); break;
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

        float coolant = live ? s.get(Pid.COOLANT_TEMP) : Float.NaN;
        if (Float.isNaN(coolant)) {
            warmup.setVisibility(View.GONE);
        } else {
            warmup.setVisibility(View.VISIBLE);
            warmup.set(coolant, Health.warmupAdvice(coolant));
        }

        tTrip.set(fmt(t.distanceKm, 1), "km");
        tTime.set(duration(t.movingSec), "");
        tAvg.set(fmt(t.avgKmh(), 0), "km/h");
        tMax.set(t.maxKmh > 0 ? fmt(t.maxKmh, 0) : "—", "km/h");

        float heading = demo ? Float.NaN : hub.headingDeg;
        tHeading.set(Float.isNaN(heading) ? "—" : compass(heading) + " " + Math.round(heading) + "°", "");
        tAlt.set(demo ? "—" : fmt(hub.altitudeM, 0), "m");

        float l100 = economy(fuelLph, speed);
        if (!Float.isNaN(l100)) {
            tEco.set(fmt(l100, 1), "L/100km");
        } else if (!Float.isNaN(fuelLph)) {
            tEco.set(fmt(fuelLph, 1), "L/h");
        } else {
            tEco.set("—", "L/100km");
        }
        applyLevel(tEco, Health.economy(l100));

        tCoolant.set(fmt(coolant, 0), "°C");
        applyLevel(tCoolant, Health.coolant(coolant));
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
        float rpm = live ? s.get(Pid.RPM) : Float.NaN;
        float coolant = live ? s.get(Pid.COOLANT_TEMP) : Float.NaN;
        float volts = live ? s.batteryVolts() : Float.NaN;
        float shortTrim = live ? s.get(Pid.SHORT_FUEL_TRIM) : Float.NaN;
        float longTrim = live ? s.get(Pid.LONG_FUEL_TRIM) : Float.NaN;
        float manifold = live ? s.get(Pid.INTAKE_PRESSURE) : Float.NaN;
        float l100 = economy(fuelLph, speed);
        boolean running = Health.running(rpm);
        boolean idleWarm = Health.idleWarm(speed, rpm, coolant);

        set(0, fmt(rpm, 0), "rpm", Health.idleRpm(rpm, idleWarm));
        set(1, fmt(live ? s.get(Pid.SPEED) : Float.NaN, 0), "km/h", Health.NONE);
        set(2, fmt(coolant, 0), "°C", Health.coolant(coolant));
        set(3, fmt(live ? s.get(Pid.INTAKE_TEMP) : Float.NaN, 0), "°C",
                Health.intakeAir(live ? s.get(Pid.INTAKE_TEMP) : Float.NaN));
        set(4, fmt(live ? s.get(Pid.ENGINE_LOAD) : Float.NaN, 0), "%", Health.NONE);
        set(5, fmt(live ? s.get(Pid.THROTTLE) : Float.NaN, 0), "%", Health.NONE);
        eTiles[6].setHint(Health.batteryRange(running));
        set(6, fmt(volts, 1), "V", Health.battery(volts, running));
        float fuelLevel = live ? s.get(Pid.FUEL_LEVEL) : Float.NaN;
        set(7, fmt(fuelLevel, 0), "%", Health.fuelLevel(fuelLevel));
        set(8, fmt(fuelLph, 1), "L/h", Health.idleFuelRate(fuelLph, idleWarm));
        set(9, fmt(l100, 1), "L/100km", Health.economy(l100));
        set(10, signed(shortTrim), "%", Health.shortTrim(shortTrim));
        set(11, signed(longTrim), "%", Health.longTrim(longTrim));
        set(12, Health.fuelMixVerdict(shortTrim, longTrim), "", Health.fuelMix(shortTrim, longTrim));
        set(13, fmt(manifold, 0), "kPa", Health.manifoldPressure(manifold, idleWarm));
        set(14, fmt(live ? s.get(Pid.TIMING_ADVANCE) : Float.NaN, 1), "°", Health.NONE);
        set(15, fmt(live ? s.get(Pid.AMBIENT_TEMP) : Float.NaN, 0), "°C", Health.NONE);
        updateEngineControls(live);
    }

    private void set(int index, String value, String unit, int level) {
        eTiles[index].set(value, unit);
        applyLevel(eTiles[index], level);
    }

    private void renderTrips() {
        long wall = System.currentTimeMillis();
        TripLog.Trip cur = demo ? null : tripLog.current(wall, fallbackLPer100);
        String text = cur == null
                ? "No trip in progress. A trip starts by itself when you drive off and ends after "
                + "3 minutes parked."
                : String.format(Locale.US, "TRIP IN PROGRESS  ·  %.1f km  ·  %s  ·  %s$%.2f",
                cur.distanceKm, minutes(cur.durationSec), cur.fuelEstimated ? "~" : "", cur.cost(fuelPrice));
        if (!text.contentEquals(tCurrent.getText())) {
            tCurrent.setText(text);
            tCurrent.setTextColor(cur == null ? Palette.DIM : Palette.ACCENT);
        }
        if (tripListVersion != tripLogVersion) rebuildTripList();
    }

    // ---------------------------------------------------------------- alerts

    /** Runs once a second: decides which warning (if any) to show and speak. */
    void checkAlerts(long now, boolean live, ObdSession s) {
        String text = null;
        int level = Health.NONE;
        if (live) {
            float coolant = s.get(Pid.COOLANT_TEMP);
            float rpm = s.get(Pid.RPM);
            float volts = s.batteryVolts();
            float fuel = s.get(Pid.FUEL_LEVEL);
            boolean running = Health.running(rpm);

            if (!Float.isNaN(coolant)) {
                if (coolant < 60) coldSeen = true;
                if (coolant >= 110) {
                    text = "ENGINE OVERHEATING (" + Math.round(coolant) + " °C) · pull over safely and turn the engine off";
                    level = Health.ALERT;
                    alerts.say("hot", "Warning. The engine is overheating. Pull over safely and turn off the engine.",
                            true, 60000);
                } else if (coolant >= 105) {
                    text = "Engine running hot (" + Math.round(coolant) + " °C) · go easy and watch the gauge";
                    level = Health.WARN;
                    alerts.say("warm", "The engine is running hot.", false, 300000);
                }
                if (coldSeen && !warmAnnounced && coolant >= Health.WARM_C) {
                    warmAnnounced = true;
                    alerts.say("ready", "Engine warmed up.", false, Long.MAX_VALUE);
                }
            }

            lowVoltSince = running && !Float.isNaN(volts) && volts < 12.5f ? (lowVoltSince == 0 ? now : lowVoltSince) : 0;
            if (lowVoltSince > 0 && now - lowVoltSince > 20000 && level < Health.ALERT) {
                text = "Battery not charging (" + fmt(volts, 1) + " V) · have the alternator checked";
                level = Health.ALERT;
                alerts.say("charge", "Warning. The battery is not charging.", true, 300000);
            }
            highVoltSince = !Float.isNaN(volts) && volts > 15.0f ? (highVoltSince == 0 ? now : highVoltSince) : 0;
            if (highVoltSince > 0 && now - highVoltSince > 10000 && level < Health.ALERT) {
                text = "Charging voltage too high (" + fmt(volts, 1) + " V) · have the alternator checked";
                level = Health.ALERT;
                alerts.say("overcharge", "Warning. The charging voltage is too high.", true, 300000);
            }
            if (!Float.isNaN(fuel) && fuel < 10 && level == Health.NONE) {
                text = "Fuel low (" + Math.round(fuel) + " %)";
                level = Health.WARN;
                alerts.say("fuel", "Fuel is low.", false, 900000);
            }
        } else {
            lowVoltSince = highVoltSince = 0;
        }
        bannerText = text;
        bannerLevel = level;
    }

    private void announceCodes(ObdSession.CodeReport report) {
        if (report.error != null) return;
        for (String code : report.stored) {
            if (announcedCodes.add(code)) {
                alerts.say("code:" + code, "Check engine light. Code " + spell(code) + ".", true, Long.MAX_VALUE);
            }
        }
    }

    private void renderBanner() {
        if (bannerText == null) {
            banner.setVisibility(View.GONE);
            return;
        }
        int color = bannerLevel == Health.ALERT ? Palette.HOT : Palette.WARN;
        banner.setVisibility(View.VISIBLE);
        if (!bannerText.contentEquals(banner.getText())) banner.setText(bannerText);
        banner.setTextColor(color);
        banner.setBackground(rounded(Palette.alpha(color, 40), color, 10));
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
        battery = null;
        coldSeen = warmAnnounced = false;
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
                        announceCodes(report);
                        refreshCodes();
                    }
                });
            }

            @Override public void onBatteryTest(final BatteryTest.Snapshot snapshot) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (obd != holder[0]) return;
                        battery = snapshot;
                        renderBattery();
                    }
                });
            }
        });
        holder[0] = session;
        obd = session;
        session.start();
        refreshCodes();
        renderBattery();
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

    private void startBatteryTest() {
        if (obd == null || !obd.isConnected()) return;
        battery = new BatteryTest().snapshot();
        obd.requestBatteryTest();
        renderBattery();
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
        bar.setPadding(dp(land ? 14 : 4), 0, dp(land ? 10 : 6), 0);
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
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, land ? 16 : 14);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setPadding(dp(land ? 14 : 2), dp(8), dp(land ? 14 : 2), dp(8));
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
        gpsChip = chip(land);
        obdChip = chip(land);
        bar.addView(gpsChip);
        bar.addView(obdChip);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        banner = new TextView(this);
        banner.setTypeface(Palette.bold());
        banner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(dp(12), dp(8), dp(12), dp(8));
        banner.setVisibility(View.GONE);
        LinearLayout.LayoutParams bannerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bannerLp.setMargins(dp(10), 0, dp(10), dp(6));
        root.addView(banner, bannerLp);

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
        View screen;
        switch (index) {
            case TAB_DRIVE: screen = buildDrive(land); break;
            case TAB_G: screen = buildG(land); break;
            case TAB_ENGINE: screen = buildEngine(land); break;
            default: screen = buildTrips(land); break;
        }
        content.addView(screen);
        tick();
    }

    private View buildDrive(boolean land) {
        speedGauge = new GaugeView(this).scale(0, 200, 20, 2, Float.NaN).text("SPEED", "km/h", 0);
        rpmGauge = new GaugeView(this).scale(0, 7000, 1000, 4, 6500).tickLabels(1000).text("RPM", "rpm", 0);
        warmup = new WarmupBar(this);
        tTrip = tile("TRIP");
        tTime = tile("DRIVE TIME");
        tAvg = tile("AVG SPEED");
        tMax = tile("TOP SPEED");
        tHeading = tile("HEADING");
        tAlt = tile("ALTITUDE");
        tEco = tile("ECONOMY");
        tCoolant = tile("COOLANT");
        tCoolant.setHint("85–100");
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
        LinearLayout.LayoutParams warmLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34));
        warmLp.setMargins(dp(4), dp(2), dp(4), dp(4));

        LinearLayout root = new LinearLayout(this);
        root.setPadding(dp(8), 0, dp(8), dp(6));
        if (land) {
            root.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout left = vertical();
            LinearLayout gauges = horizontal();
            gauges.addView(speedGauge, hw(1.25f));
            gauges.addView(rpmGauge, hw(1f));
            left.addView(gauges, vw(1f));
            left.addView(warmup, warmLp);
            root.addView(left, hw(2.25f));
            LinearLayout right = vertical();
            right.addView(tiles, vw(1f));
            right.addView(hint);
            root.addView(right, hw(1.15f));
        } else {
            root.setOrientation(LinearLayout.VERTICAL);
            root.addView(speedGauge, vw(1.25f));
            root.addView(rpmGauge, vw(0.85f));
            root.addView(warmup, warmLp);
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
        col.setPadding(dp(10), dp(2), dp(10), dp(16));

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
            @Override public void onClick(View v) {
                stopObd(true);
                refreshCodes();
                renderBattery();
            }
        });
        eSound = button("", new View.OnClickListener() {
            @Override public void onClick(View v) {
                alerts.setEnabled(!alerts.isEnabled());
                prefs.edit().putBoolean("sound", alerts.isEnabled()).apply();
                updateSoundButton();
                if (alerts.isEnabled()) alerts.say("test-" + SystemClock.elapsedRealtime(), "Alerts on.", false, 0);
            }
        });
        updateSoundButton();
        buttons.addView(eConnect, hw(1.3f));
        buttons.addView(eDemo, hw(1f));
        buttons.addView(eDisconnect, hw(1.3f));
        buttons.addView(eSound, hw(1f));
        col.addView(buttons);

        eHint = caption("Needs a Bluetooth ELM327 OBD-II adapter (about $15–25) plugged in under the "
                + "dashboard on the driver's side and paired in Android's Bluetooth settings. "
                + "No adapter yet? Tap DEMO MODE to see a simulated drive.");
        col.addView(eHint);

        for (int i = 0; i < ENGINE_LABELS.length; i++) {
            eTiles[i] = tile(ENGINE_LABELS[i]);
            eTiles[i].setHint(ENGINE_HINTS[i]);
        }
        int cols = land ? 4 : 2;
        int rows = (eTiles.length + cols - 1) / cols;
        col.addView(grid(cols, eTiles), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, rows * dp(land ? 74 : 80)));
        col.addView(caption("Green dot = healthy, amber = keep an eye on it, red = needs attention. "
                + "Small grey numbers are the healthy range for a warm engine."));

        // Check-engine light.
        LinearLayout codesHeader = sectionHeader("CHECK ENGINE LIGHT");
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
        eCodes = panelText();
        col.addView(eCodes, panelLp());

        // Winter battery test.
        col.addView(sectionHeader("WINTER BATTERY TEST"));
        col.addView(caption("Connect the adapter with the ignition ON and the engine OFF. Tap START TEST, "
                + "and when asked, start the engine normally. It checks the battery at rest, while "
                + "cranking, and the alternator's charging."));
        eBatteryStart = button("START TEST", new View.OnClickListener() {
            @Override public void onClick(View v) { startBatteryTest(); }
        });
        col.addView(eBatteryStart, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        eBattery = panelText();
        col.addView(eBattery, panelLp());

        engineScroll = new ScrollView(this);
        engineScroll.addView(col);
        refreshCodes();
        renderBattery();
        return engineScroll;
    }

    private View buildTrips(boolean land) {
        LinearLayout col = vertical();
        col.setPadding(dp(10), dp(2), dp(10), dp(16));

        tCurrent = new TextView(this);
        tCurrent.setTypeface(Palette.bold());
        tCurrent.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tCurrent.setPadding(dp(4), dp(2), dp(4), dp(8));
        col.addView(tCurrent);

        col.addView(sectionHeader("THIS MONTH"));
        mDistance = tile("DISTANCE");
        mFuel = tile("FUEL");
        mCost = tile("FUEL COST");
        col.addView(grid(3, mDistance, mFuel, mCost), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(84)));

        LinearLayout settings = horizontal();
        priceButton = button("", new View.OnClickListener() {
            @Override public void onClick(View v) {
                askNumber("Fuel price (dollars per litre)", fuelPrice, 0.5f, 5f, new NumberCallback() {
                    @Override public void set(float v) {
                        fuelPrice = v;
                        prefs.edit().putFloat("fuel_price", v).apply();
                        tripListVersion = -1;
                        updateTripButtons();
                    }
                });
            }
        });
        fallbackButton = button("", new View.OnClickListener() {
            @Override public void onClick(View v) {
                askNumber("Your usual fuel economy (L/100 km), used when no OBD adapter is connected",
                        fallbackLPer100, 3f, 20f, new NumberCallback() {
                            @Override public void set(float v) {
                                fallbackLPer100 = v;
                                prefs.edit().putFloat("fallback_l100", v).apply();
                                updateTripButtons();
                            }
                        });
            }
        });
        settings.addView(priceButton, hw(1f));
        settings.addView(fallbackButton, hw(1f));
        col.addView(settings);

        LinearLayout actions = horizontal();
        actions.addView(button("EXPORT SPREADSHEET", new View.OnClickListener() {
            @Override public void onClick(View v) { exportTrips(); }
        }), hw(1.3f));
        actions.addView(button("CLEAR LOG", new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog("Clear the trip log?", "All saved trips will be deleted.", "CLEAR", new Runnable() {
                    @Override public void run() {
                        tripLog.clear();
                        tripLogVersion++;
                        saveTrips();
                    }
                });
            }
        }), hw(1f));
        col.addView(actions);
        col.addView(caption("Fuel is measured when the OBD adapter is connected. Otherwise it's estimated "
                + "from your usual L/100 km, shown with a ~."));

        col.addView(sectionHeader("TRIPS"));
        tripList = vertical();
        col.addView(tripList);

        updateTripButtons();
        tripListVersion = -1;
        tripsScroll = new ScrollView(this);
        tripsScroll.addView(col);
        return tripsScroll;
    }

    private void updateTripButtons() {
        if (priceButton == null) return;
        priceButton.setText(String.format(Locale.US, "FUEL $%.3f/L", fuelPrice));
        fallbackButton.setText(String.format(Locale.US, "NO-OBD %.1f L/100", fallbackLPer100));
    }

    private void rebuildTripList() {
        tripListVersion = tripLogVersion;
        double[] month = tripLog.monthTotals(System.currentTimeMillis());
        mDistance.set(fmt(month[0], 0), "km");
        mFuel.set(fmt(month[1], 1), "L");
        mCost.set(String.format(Locale.US, "$%.2f", month[1] * fuelPrice), "");

        tripList.removeAllViews();
        List<TripLog.Trip> trips = tripLog.trips();
        if (trips.isEmpty()) {
            tripList.addView(caption("No trips yet. Drive with DriveDeck open and trips appear here."));
            return;
        }
        SimpleDateFormat when = new SimpleDateFormat("EEE MMM d  ·  HH:mm", Locale.CANADA);
        int shown = Math.min(trips.size(), 100);
        for (int i = 0; i < shown; i++) {
            TripLog.Trip t = trips.get(i);
            LinearLayout card = horizontal();
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(14), dp(10), dp(14), dp(10));
            card.setBackground(rounded(Palette.PANEL, Palette.PANEL_EDGE, 10));

            LinearLayout left = vertical();
            left.addView(text(when.format(new Date(t.startWallMs)), 15, Palette.TEXT, true));
            left.addView(text(String.format(Locale.US, "%s  ·  avg %s km/h  ·  top %.0f",
                    minutes(t.durationSec), fmt(t.avgKmh(), 0), t.maxKmh), 13, Palette.DIM, false));
            card.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout right = vertical();
            right.setGravity(Gravity.END);
            right.addView(text(String.format(Locale.US, "%.1f km", t.distanceKm), 20, Palette.TEXT, true));
            String est = t.fuelEstimated ? "~" : "";
            TextView cost = text(String.format(Locale.US, "%s%s L/100  ·  %s$%.2f", est,
                    fmt(t.lPer100(), 1), est, t.cost(fuelPrice)), 13, Palette.ACCENT, false);
            right.addView(cost);
            card.addView(right);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(4), 0, dp(4));
            tripList.addView(card, lp);
        }
    }

    private void exportTrips() {
        if (tripLog.trips().isEmpty()) {
            toast("No trips to export yet.");
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "DriveDeck trip log");
        send.putExtra(Intent.EXTRA_TEXT, tripLog.csv(fuelPrice));
        try {
            startActivity(Intent.createChooser(send, "Export trips (CSV)"));
        } catch (ActivityNotFoundException e) {
            toast("No app available to share with.");
        }
    }

    private void saveTrips() {
        prefs.edit()
                .putString("trips", tripLog.serialize())
                .putString("trip_active", tripLog.saveActive())
                .apply();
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
        eBatteryStart.setEnabled(live && (battery == null || battery.done()));
    }

    private void updateSoundButton() {
        eSound.setText(alerts.isEnabled() ? "SOUND ON" : "SOUND OFF");
        eSound.setTextColor(alerts.isEnabled() ? Palette.TEXT : Palette.DIM);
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

    void renderBattery() {
        if (eBattery == null) return;
        BatteryTest.Snapshot b = battery;
        boolean live = obd != null && obd.isConnected();
        if (b == null) {
            eBattery.setText(live ? "Ready. Make sure the engine is OFF (ignition ON), then tap START TEST."
                    : "Connect the adapter to run the test.");
            eBattery.setTextColor(Palette.DIM);
            updateEngineControls(live);
            return;
        }
        SpannableStringBuilder s = new SpannableStringBuilder();
        eBattery.setTextColor(Palette.TEXT);
        switch (b.phase) {
            case MEASURING_REST:
                s.append("Measuring the battery at rest…  ").append(volts(b.latest));
                break;
            case WAITING_FOR_CRANK:
                line(s, "At rest", b.resting, b.restingText(), gradeColor(b.restingGrade()));
                appendStyled(s, "\n▶  START THE ENGINE NOW", Palette.ACCENT, true);
                s.append("\nLive: ").append(volts(b.latest));
                break;
            case CRANKING:
                line(s, "At rest", b.resting, b.restingText(), gradeColor(b.restingGrade()));
                s.append("\nCranking…  lowest so far ").append(volts(b.crankMin));
                break;
            case MEASURING_CHARGE:
                line(s, "At rest", b.resting, b.restingText(), gradeColor(b.restingGrade()));
                s.append('\n');
                line(s, "Cranking", b.crankMin, b.crankText(), gradeColor(b.crankGrade()));
                s.append("\nEngine started. Checking charging…  ").append(volts(b.latest));
                break;
            default:
                if (b.problem != null) {
                    appendStyled(s, b.problem, Palette.WARN, false);
                    break;
                }
                line(s, "At rest", b.resting, b.restingText(), gradeColor(b.restingGrade()));
                s.append('\n');
                line(s, "Cranking", b.crankMin, b.crankText(), gradeColor(b.crankGrade()));
                s.append('\n');
                line(s, "Charging", b.charging, b.chargingText(), gradeColor(b.chargingGrade()));
                s.append("\n\n");
                appendStyled(s, b.verdict(), gradeColor(b.overall()), true);
                s.append("\n\nHealthy: at rest 12.6 V or more · cranking stays above 10.0 V · charging 13.2–15.0 V.");
                break;
        }
        eBattery.setText(s);
        updateEngineControls(live);
    }

    private static void line(SpannableStringBuilder s, String label, float v, String verdict, int color) {
        s.append(label).append(":  ");
        appendStyled(s, volts(v), Palette.TEXT, true);
        s.append("  ");
        appendStyled(s, verdict, color, false);
    }

    private static void appendStyled(SpannableStringBuilder s, String text, int color, boolean bold) {
        int start = s.length();
        s.append(text);
        s.setSpan(new ForegroundColorSpan(color), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bold) s.setSpan(new StyleSpan(Typeface.BOLD), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static int gradeColor(BatteryTest.Grade g) {
        switch (g) {
            case GOOD: return Palette.GOOD;
            case FAIR: return Palette.WARN;
            case POOR: return Palette.HOT;
            default: return Palette.DIM;
        }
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

    private void applyLevel(StatTile t, int level) {
        switch (level) {
            case Health.GOOD: t.setStatus(Palette.GOOD, Palette.TEXT, false); break;
            case Health.COLD: t.setStatus(Palette.ACCENT, Palette.ACCENT, false); break;
            case Health.WARN: t.setStatus(Palette.WARN, Palette.WARN, true); break;
            case Health.ALERT: t.setStatus(Palette.HOT, Palette.HOT, true); break;
            default: t.setStatus(0, Palette.TEXT, false); break;
        }
    }

    private static float economy(float fuelLph, float speed) {
        return !Float.isNaN(fuelLph) && !Float.isNaN(speed) && speed > 5 ? fuelLph / speed * 100f : Float.NaN;
    }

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

    private LinearLayout sectionHeader(String title) {
        LinearLayout header = horizontal();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), dp(16), 0, dp(4));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTypeface(Palette.bold());
        t.setTextColor(Palette.ACCENT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        header.addView(t);
        return header;
    }

    private TextView panelText() {
        TextView t = new TextView(this);
        t.setTextColor(Palette.TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setLineSpacing(dp(3), 1f);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        t.setBackground(rounded(Palette.PANEL, Palette.PANEL_EDGE, 10));
        return t;
    }

    private LinearLayout.LayoutParams panelLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(3), dp(4), dp(3), 0);
        return lp;
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(bold ? Palette.bold() : Palette.regular());
        return t;
    }

    private Button button(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setTypeface(Palette.bold());
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(Palette.TEXT);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setMinHeight(dp(52));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, rounded(Palette.alpha(Palette.ACCENT, 70), Palette.ACCENT, 12));
        bg.addState(new int[]{-android.R.attr.state_enabled}, rounded(Palette.PANEL, Palette.TRACK, 12));
        bg.addState(new int[]{}, rounded(Palette.PANEL, Palette.alpha(Palette.ACCENT, 140), 12));
        b.setBackground(bg);
        b.setOnClickListener(listener);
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

    private TextView chip(boolean land) {
        TextView t = new TextView(this);
        t.setTypeface(Palette.bold());
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, land ? 13 : 12);
        t.setPadding(dp(land ? 8 : 4), dp(4), dp(2), dp(4));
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

    private interface NumberCallback {
        void set(float value);
    }

    private void askNumber(String title, float current, final float min, final float max, final NumberCallback cb) {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setText(String.format(Locale.US, current < 10 ? "%.3f" : "%.1f", current).replaceAll("0+$", "").replaceAll("\\.$", ""));
        input.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK)
                .setTitle(title)
                .setView(input)
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("SAVE", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        try {
                            float v = Float.parseFloat(input.getText().toString().trim().replace(',', '.'));
                            if (v < min || v > max) throw new NumberFormatException();
                            cb.set(v);
                        } catch (NumberFormatException e) {
                            toast(String.format(Locale.US, "Enter a number between %s and %s.", fmt(min, 1), fmt(max, 1)));
                        }
                    }
                })
                .show();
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

    static String fmt(double v, int decimals) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "—";
        return decimals == 0 ? String.valueOf(Math.round(v)) : String.format(Locale.US, "%." + decimals + "f", v);
    }

    static String signed(float v) {
        if (Float.isNaN(v)) return "—";
        return String.format(Locale.US, "%+.1f", v);
    }

    static String volts(float v) {
        return Float.isNaN(v) ? "— V" : String.format(Locale.US, "%.2f V", v);
    }

    /** "P0456" -> "P 0 4 5 6", so speech reads it character by character. */
    static String spell(String code) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < code.length(); i++) {
            if (i > 0) b.append(' ');
            b.append(code.charAt(i));
        }
        return b.toString();
    }

    static String duration(double seconds) {
        long s = (long) seconds;
        return s >= 3600
                ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
                : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** Trip length for people: "32 min", "1 h 05 min". */
    static String minutes(double seconds) {
        long m = Math.round(seconds / 60.0);
        return m >= 60 ? String.format(Locale.US, "%d h %02d min", m / 60, m % 60) : m + " min";
    }

    static String compass(float deg) {
        String[] dirs = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return dirs[(int) Math.floor(((deg % 360) + 360 + 22.5) % 360 / 45)];
    }
}
