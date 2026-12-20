package app.drivedeck;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.Surface;

/**
 * G-forces from the phone's accelerometer, relative to however the phone is mounted.
 *
 * "Zero" records which way gravity points while the car is stopped. From then on the
 * screen's left-right axis, flattened onto the road plane, is "lateral" and the direction
 * perpendicular to it (away from the driver) is "forward". Gravity is subtracted, leaving
 * only the car's own acceleration.
 */
final class GForceSource implements SensorEventListener {

    private static final float G = 9.80665f;
    private static final int CALIBRATION_SAMPLES = 25;

    private final SensorManager manager;
    private final Sensor sensor;
    private final Hub hub;
    private final float[] gravity = new float[3];
    private final float[] sum = new float[3];
    private int samples;
    private boolean calibrated;
    private int rotation;
    private float lat;
    private float lon;

    GForceSource(Context context, Hub hub) {
        this.manager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        this.sensor = manager == null ? null : manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        this.hub = hub;
        hub.gAvailable = sensor != null;
    }

    void start(int displayRotation) {
        rotation = displayRotation;
        if (sensor != null) manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
    }

    void stop() {
        if (sensor != null) manager.unregisterListener(this);
    }

    void setRotation(int displayRotation) {
        if (displayRotation != rotation) {
            rotation = displayRotation;
            zero();
        }
    }

    /** Re-learn "level" from the next half second of readings (car should be stopped). */
    void zero() {
        calibrated = false;
        samples = 0;
        sum[0] = sum[1] = sum[2] = 0;
        lat = lon = 0;
        hub.resetPeaks();
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (hub.gSimulated) return;
        float[] v = e.values;
        if (!calibrated) {
            for (int i = 0; i < 3; i++) sum[i] += v[i];
            if (++samples >= CALIBRATION_SAMPLES) {
                for (int i = 0; i < 3; i++) gravity[i] = sum[i] / samples;
                calibrated = true;
            }
            return;
        }

        float gm = len(gravity[0], gravity[1], gravity[2]);
        if (gm < 1f) return;
        float ux = gravity[0] / gm, uy = gravity[1] / gm, uz = gravity[2] / gm;

        // The screen's "right" direction in the phone's own sensor coordinates.
        float sx, sy;
        switch (rotation) {
            case Surface.ROTATION_90: sx = 0; sy = -1; break;
            case Surface.ROTATION_180: sx = -1; sy = 0; break;
            case Surface.ROTATION_270: sx = 0; sy = 1; break;
            default: sx = 1; sy = 0; break;
        }
        // Flatten it onto the road plane to get "lateral".
        float dot = sx * ux + sy * uy;
        float lx = sx - dot * ux, ly = sy - dot * uy, lz = -dot * uz;
        float ll = len(lx, ly, lz);
        if (ll < 0.2f) return;
        lx /= ll; ly /= ll; lz /= ll;
        // forward = up x right
        float fx = uy * lz - uz * ly;
        float fy = uz * lx - ux * lz;
        float fz = ux * ly - uy * lx;

        float ax = v[0] - gravity[0], ay = v[1] - gravity[1], az = v[2] - gravity[2];
        float newLat = (ax * lx + ay * ly + az * lz) / G;
        float newLon = (ax * fx + ay * fy + az * fz) / G;
        lat += (newLat - lat) * 0.2f; // smooth out road buzz
        lon += (newLon - lon) * 0.2f;
        hub.gLat = lat;
        hub.gLon = lon;
        hub.updatePeaks();
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    private static float len(float x, float y, float z) {
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
