package app.drivedeck;

import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import app.drivedeck.obd.ObdSession;
import app.drivedeck.obd.Pid;
import app.drivedeck.ui.GaugeView;

/**
 * Renders each screen with sample data to PNG files (build/screenshots), at the head unit's
 * 800x480 landscape size and at a phone's portrait size, to check the layout without a device.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34)
public class ScreenshotTest {

    @Test
    @Config(qualifiers = "w800dp-h480dp-land-mdpi")
    public void headUnit() throws Exception {
        renderAll("headunit");
    }

    @Test
    @Config(qualifiers = "w400dp-h860dp-port-xhdpi")
    public void phone() throws Exception {
        renderAll("phone");
    }

    private void renderAll(String device) throws Exception {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        fillSampleData(a);
        String[] names = {"drive", "gforce", "engine"};
        for (int tab = 0; tab < 3; tab++) {
            a.selectTab(tab);
            if (tab == MainActivity.TAB_G) {
                // Build up a trail through a right-hand corner under braking.
                for (int i = 0; i < 40; i++) {
                    a.hub.gLat = 0.05f + i * 0.011f;
                    a.hub.gLon = -0.25f + i * 0.004f;
                    a.tick();
                }
            }
            a.tick();
            snap(a.speedGauge);
            snap(a.rpmGauge);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            save(a.getWindow().getDecorView(), device + "-" + names[tab]);
        }
    }

    private static void fillSampleData(MainActivity a) {
        ObdSession s = new ObdSession(null, null);
        s.put(Pid.SPEED, 87);
        s.put(Pid.RPM, 2240);
        s.put(Pid.COOLANT_TEMP, 89);
        s.put(Pid.INTAKE_TEMP, 18);
        s.put(Pid.ENGINE_LOAD, 34);
        s.put(Pid.THROTTLE, 21);
        s.put(Pid.MODULE_VOLTAGE, 14.2f);
        s.put(Pid.FUEL_LEVEL, 58);
        s.put(Pid.MAF, 14.6f);
        s.put(Pid.AMBIENT_TEMP, -6);
        s.put(Pid.TIMING_ADVANCE, 21.5f);
        s.recomputeFuelRate();
        s.setConnectedForPreview(true);
        a.obd = s;
        a.obdStatus = "Connected · CAN 11-bit 500k";
        ObdSession.CodeReport r = new ObdSession.CodeReport();
        r.milOn = true;
        r.milCount = 1;
        r.stored.add("P0456");
        a.codes = r;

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
        File dir = new File(System.getProperty("screenshot.dir", "build/screenshots"));
        dir.mkdirs();
        FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"));
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        out.close();
    }
}
