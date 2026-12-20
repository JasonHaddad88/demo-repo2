package app.drivedeck;

import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import java.io.File;
import java.io.FileOutputStream;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import app.drivedeck.obd.BatteryTest;
import app.drivedeck.obd.ObdSession;
import app.drivedeck.obd.Pid;
import app.drivedeck.ui.GaugeView;

/**
 * Renders each screen with sample data to PNG files (build/screenshots), at the head unit's
 * 800x480 landscape size and at a phone's portrait size, to check the layout without a device.
 * Scrolling screens are also rendered at full length ("-full").
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34)
public class ScreenshotTest {

    private static final long DAY = 24L * 3600 * 1000;

    @Test
    @Config(qualifiers = "w800dp-h480dp-land-mdpi")
    public void headUnit() throws Exception {
        renderAll("headunit", 89);
    }

    @Test
    @Config(qualifiers = "w400dp-h860dp-port-xhdpi")
    public void phone() throws Exception {
        renderAll("phone", 52);
    }

    @Test
    @Config(qualifiers = "w800dp-h480dp-land-mdpi")
    public void overheatingAlert() throws Exception {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        fillSampleData(a, 112);
        a.checkAlerts(SystemClock.elapsedRealtime(), true, a.obd);
        a.selectTab(MainActivity.TAB_DRIVE);
        settle(a);
        save(a.getWindow().getDecorView(), "headunit-alert");
    }

    private void renderAll(String device, float coolant) throws Exception {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        fillSampleData(a, coolant);
        String[] names = {"drive", "gforce", "engine", "trips"};
        for (int tab = 0; tab < names.length; tab++) {
            a.selectTab(tab);
            if (tab == MainActivity.TAB_G) {
                // Build up a trail through a right-hand corner under braking.
                for (int i = 0; i < 40; i++) {
                    a.hub.gLat = 0.05f + i * 0.011f;
                    a.hub.gLon = -0.25f + i * 0.004f;
                    a.tick();
                }
            }
            settle(a);
            save(a.getWindow().getDecorView(), device + "-" + names[tab]);
            if (tab == MainActivity.TAB_ENGINE) saveFull(a.engineScroll, device + "-engine-full");
            if (tab == MainActivity.TAB_TRIPS) saveFull(a.tripsScroll, device + "-trips-full");
        }
    }

    private static void settle(MainActivity a) {
        a.tick();
        snap(a.speedGauge);
        snap(a.rpmGauge);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        a.tick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static void fillSampleData(MainActivity a, float coolant) {
        ObdSession s = new ObdSession(null, null);
        s.put(Pid.SPEED, 87);
        s.put(Pid.RPM, 2240);
        s.put(Pid.COOLANT_TEMP, coolant);
        s.put(Pid.INTAKE_TEMP, 18);
        s.put(Pid.ENGINE_LOAD, 34);
        s.put(Pid.THROTTLE, 21);
        s.put(Pid.MODULE_VOLTAGE, 14.2f);
        s.put(Pid.FUEL_LEVEL, 58);
        s.put(Pid.MAF, 14.6f);
        s.put(Pid.AMBIENT_TEMP, -6);
        s.put(Pid.TIMING_ADVANCE, 21.5f);
        s.put(Pid.SHORT_FUEL_TRIM, 1.6f);
        s.put(Pid.LONG_FUEL_TRIM, 3.1f);
        s.put(Pid.INTAKE_PRESSURE, 52);
        s.recomputeFuelRate();
        s.setConnectedForPreview(true);
        a.obd = s;
        a.obdStatus = "Connected · CAN 11-bit 500k";
        ObdSession.CodeReport r = new ObdSession.CodeReport();
        r.milOn = true;
        r.milCount = 1;
        r.stored.add("P0456");
        a.codes = r;
        a.battery = sampleBatteryTest();

        a.trip.distanceKm = 42.7;
        a.trip.movingSec = 2580;
        a.trip.maxKmh = 104;
        a.hub.headingDeg = 62;
        a.hub.altitudeM = 76;
        a.hub.gAvailable = true;
        a.hub.peakAccel = 0.31f;
        a.hub.peakBrake = 0.48f;
        a.hub.peakLeft = 0.36f;
        a.hub.peakRight = 0.52f;

        long now = System.currentTimeMillis();
        a.tripLog.load(trip(now - 2 * 3600 * 1000, 1940, 28.4, 98, 1.79, false)
                + trip(now - DAY - 9 * 3600 * 1000, 1310, 12.1, 72, 0.98, false)
                + trip(now - 2 * DAY - 7 * 3600 * 1000, 2420, 41.6, 108, 2.91, true)
                + trip(now - 3 * DAY, 760, 6.3, 61, 0.58, false));
    }

    private static String trip(long start, double sec, double km, float max, double fuel, boolean est) {
        TripLog.Trip t = new TripLog.Trip();
        t.startWallMs = start;
        t.durationSec = sec;
        t.distanceKm = km;
        t.maxKmh = max;
        t.fuelL = fuel;
        t.fuelEstimated = est;
        return t.serialize() + "\n";
    }

    private static BatteryTest.Snapshot sampleBatteryTest() {
        BatteryTest t = new BatteryTest();
        long ms = 0;
        for (; ms < 2500; ms += 50) t.add(ms, 12.62f);
        for (long end = ms + 700; ms < end; ms += 50) t.add(ms, 10.35f);
        for (long end = ms + 5000; ms < end; ms += 50) t.add(ms, 14.31f);
        return t.snapshot();
    }

    private static void snap(GaugeView g) {
        if (g != null) g.snap();
    }

    private static void save(View root, String name) throws Exception {
        int w = root.getWidth();
        int h = root.getHeight();
        assertTrue("view not laid out", w > 0 && h > 0);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        write(bitmap, name);
    }

    /** Renders a scroll view's whole content, not just the visible part. */
    private static void saveFull(ViewGroup scroll, String name) throws Exception {
        View child = scroll.getChildAt(0);
        int w = scroll.getWidth();
        child.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        child.layout(0, 0, w, child.getMeasuredHeight());
        Bitmap bitmap = Bitmap.createBitmap(w, child.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0xFF090D12);
        child.draw(new Canvas(bitmap));
        write(bitmap, name);
    }

    private static void write(Bitmap bitmap, String name) throws Exception {
        File dir = new File(System.getProperty("screenshot.dir", "build/screenshots"));
        dir.mkdirs();
        FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"));
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        out.close();
    }
}
