package app.drivedeck;

/** Latest readings from the phone's own sensors, shared between the sources and the screens. */
final class Hub {
    static final int GPS_UNAVAILABLE = 0;
    static final int GPS_NO_PERMISSION = 1;
    static final int GPS_OFF = 2;
    static final int GPS_SEARCHING = 3;

    volatile int gpsState = GPS_UNAVAILABLE;
    volatile float gpsSpeedKmh = Float.NaN;
    volatile long gpsFixAtMs;
    volatile float headingDeg = Float.NaN;
    volatile double altitudeM = Double.NaN;

    volatile boolean gAvailable;
    /** True while Demo mode drives the G values instead of the real sensor. */
    volatile boolean gSimulated;
    volatile float gLat;
    volatile float gLon;
    float peakAccel;
    float peakBrake;
    float peakLeft;
    float peakRight;

    boolean gpsFresh(long nowMs) {
        return gpsFixAtMs > 0 && nowMs - gpsFixAtMs < 3000;
    }

    void updatePeaks() {
        peakAccel = Math.max(peakAccel, gLon);
        peakBrake = Math.max(peakBrake, -gLon);
        peakRight = Math.max(peakRight, gLat);
        peakLeft = Math.max(peakLeft, -gLat);
    }

    void resetPeaks() {
        peakAccel = peakBrake = peakLeft = peakRight = 0;
    }
}
