package app.drivedeck;

import android.content.SharedPreferences;

/** Distance, driving time, average/top speed and fuel used, integrated from live speed. */
final class TripComputer {
    double distanceKm;
    double movingSec;
    double fuelL;
    float maxKmh;
    private long lastMs;

    void update(float speedKmh, float fuelLph, long nowMs) {
        if (lastMs == 0) {
            lastMs = nowMs;
            return;
        }
        double dt = (nowMs - lastMs) / 1000.0;
        lastMs = nowMs;
        if (dt <= 0 || dt > 5) return; // skip gaps (app paused, signal lost)
        if (!Float.isNaN(speedKmh)) {
            distanceKm += speedKmh * dt / 3600.0;
            if (speedKmh > 2) movingSec += dt;
            maxKmh = Math.max(maxKmh, speedKmh);
        }
        if (!Float.isNaN(fuelLph)) fuelL += fuelLph * dt / 3600.0;
    }

    float avgKmh() {
        return movingSec > 10 ? (float) (distanceKm / (movingSec / 3600.0)) : Float.NaN;
    }

    /** Average fuel economy in L/100 km, once there is enough distance to be meaningful. */
    float avgLper100() {
        return distanceKm > 0.2 && fuelL > 0 ? (float) (fuelL / distanceKm * 100.0) : Float.NaN;
    }

    void reset() {
        distanceKm = movingSec = fuelL = 0;
        maxKmh = 0;
        lastMs = 0;
    }

    void save(SharedPreferences prefs) {
        prefs.edit()
                .putLong("trip_km", Double.doubleToLongBits(distanceKm))
                .putLong("trip_sec", Double.doubleToLongBits(movingSec))
                .putLong("trip_fuel", Double.doubleToLongBits(fuelL))
                .putFloat("trip_max", maxKmh)
                .apply();
    }

    void load(SharedPreferences prefs) {
        distanceKm = Double.longBitsToDouble(prefs.getLong("trip_km", 0));
        movingSec = Double.longBitsToDouble(prefs.getLong("trip_sec", 0));
        fuelL = Double.longBitsToDouble(prefs.getLong("trip_fuel", 0));
        maxKmh = prefs.getFloat("trip_max", 0);
    }
}
