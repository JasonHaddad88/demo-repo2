package app.drivedeck;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Automatic trip logbook. A trip starts when the car moves off and ends after three minutes
 * without moving. Fuel comes from the OBD adapter when connected; for any distance driven
 * without it, fuel is estimated from the driver's usual L/100 km and the trip is marked "~".
 */
final class TripLog {

    static final long IDLE_END_MS = 3 * 60 * 1000L;
    static final int MAX_TRIPS = 300;
    private static final float START_KMH = 5f;
    private static final float MOVING_KMH = 3f;
    private static final double MIN_KM = 0.2;

    static final class Trip {
        long startWallMs;
        double durationSec;
        double distanceKm;
        double fuelL;
        float maxKmh;
        boolean fuelEstimated;

        float avgKmh() {
            return durationSec > 30 ? (float) (distanceKm / (durationSec / 3600.0)) : Float.NaN;
        }

        float lPer100() {
            return distanceKm > 0.1 ? (float) (fuelL / distanceKm * 100.0) : Float.NaN;
        }

        double cost(float pricePerLitre) {
            return fuelL * pricePerLitre;
        }

        String serialize() {
            return String.format(Locale.US, "%d;%.0f;%.4f;%.1f;%.4f;%d",
                    startWallMs, durationSec, distanceKm, maxKmh, fuelL, fuelEstimated ? 1 : 0);
        }

        static Trip parse(String line) {
            String[] f = line.trim().split(";");
            if (f.length != 6) return null;
            try {
                Trip t = new Trip();
                t.startWallMs = Long.parseLong(f[0]);
                t.durationSec = Double.parseDouble(f[1]);
                t.distanceKm = Double.parseDouble(f[2]);
                t.maxKmh = Float.parseFloat(f[3]);
                t.fuelL = Double.parseDouble(f[4]);
                t.fuelEstimated = f[5].equals("1");
                return t;
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    private final List<Trip> trips = new ArrayList<Trip>(); // newest first

    private boolean active;
    private long startWall;
    private long lastMovingWall;
    private long lastMs;
    private long lastMovingMs;
    private double km;
    private double measuredFuel;
    private double kmWithFuel;
    private float max;

    /**
     * Feeds one reading.
     *
     * @param nowMs monotonic clock (elapsedRealtime)
     * @param wallMs wall-clock time, for the log's dates
     * @return true when a trip just ended and was added to the log
     */
    boolean update(long nowMs, long wallMs, float speedKmh, float fuelLph, float fallbackLPer100) {
        boolean known = !Float.isNaN(speedKmh);
        if (!active) {
            lastMs = nowMs;
            if (known && speedKmh > START_KMH) {
                active = true;
                startWall = wallMs;
                lastMovingWall = wallMs;
                lastMovingMs = nowMs;
                km = measuredFuel = kmWithFuel = 0;
                max = speedKmh;
            }
            return false;
        }
        double dt = (nowMs - lastMs) / 1000.0;
        lastMs = nowMs;
        if (dt > 0 && dt <= 5 && known) {
            double d = speedKmh * dt / 3600.0;
            km += d;
            max = Math.max(max, speedKmh);
            if (!Float.isNaN(fuelLph)) {
                measuredFuel += fuelLph * dt / 3600.0;
                kmWithFuel += d;
            }
        }
        if (known && speedKmh > MOVING_KMH) {
            lastMovingMs = nowMs;
            lastMovingWall = wallMs;
            return false;
        }
        return nowMs - lastMovingMs > IDLE_END_MS && finish(fallbackLPer100);
    }

    /** Ends the trip in progress. Returns true if it was long enough to be logged. */
    boolean finish(float fallbackLPer100) {
        if (!active) return false;
        active = false;
        if (km < MIN_KM) return false;
        Trip t = snapshot(fallbackLPer100);
        t.durationSec = Math.max(0, (lastMovingWall - startWall) / 1000.0);
        trips.add(0, t);
        while (trips.size() > MAX_TRIPS) trips.remove(trips.size() - 1);
        return true;
    }

    /** The trip in progress (null if none), with fuel estimated so far. */
    Trip current(long wallMs, float fallbackLPer100) {
        if (!active) return null;
        Trip t = snapshot(fallbackLPer100);
        t.durationSec = Math.max(0, (wallMs - startWall) / 1000.0);
        return t;
    }

    List<Trip> trips() {
        return Collections.unmodifiableList(trips);
    }

    void clear() {
        trips.clear();
        active = false;
    }

    /** Totals for trips that started in the same calendar month as {@code wallMs}: km, litres. */
    double[] monthTotals(long wallMs) {
        Calendar now = Calendar.getInstance();
        now.setTimeInMillis(wallMs);
        Calendar c = Calendar.getInstance();
        double kmSum = 0;
        double fuelSum = 0;
        for (Trip t : trips) {
            c.setTimeInMillis(t.startWallMs);
            if (c.get(Calendar.YEAR) == now.get(Calendar.YEAR) && c.get(Calendar.MONTH) == now.get(Calendar.MONTH)) {
                kmSum += t.distanceKm;
                fuelSum += t.fuelL;
            }
        }
        return new double[]{kmSum, fuelSum};
    }

    String serialize() {
        StringBuilder b = new StringBuilder();
        for (Trip t : trips) b.append(t.serialize()).append('\n');
        return b.toString();
    }

    void load(String data) {
        trips.clear();
        if (data == null) return;
        for (String line : data.split("\n")) {
            Trip t = Trip.parse(line);
            if (t != null) trips.add(t);
        }
    }

    /** The unfinished trip, so it survives the app being closed; empty if none. */
    String saveActive() {
        if (!active) return "";
        return String.format(Locale.US, "%d;%d;%.4f;%.1f;%.5f;%.4f",
                startWall, lastMovingWall, km, max, measuredFuel, kmWithFuel);
    }

    /**
     * Restores an unfinished trip. If the car has not moved for too long since, the trip is
     * closed and logged instead. Returns true if a trip was added to the log.
     */
    boolean restoreActive(String data, long nowMs, long wallMs, float fallbackLPer100) {
        if (data == null || data.isEmpty()) return false;
        String[] f = data.split(";");
        if (f.length != 6) return false;
        try {
            startWall = Long.parseLong(f[0]);
            lastMovingWall = Long.parseLong(f[1]);
            km = Double.parseDouble(f[2]);
            max = Float.parseFloat(f[3]);
            measuredFuel = Double.parseDouble(f[4]);
            kmWithFuel = Double.parseDouble(f[5]);
        } catch (NumberFormatException e) {
            return false;
        }
        active = true;
        lastMs = nowMs;
        lastMovingMs = nowMs - Math.max(0, wallMs - lastMovingWall);
        return wallMs - lastMovingWall > IDLE_END_MS && finish(fallbackLPer100);
    }

    /** Spreadsheet export. */
    String csv(float pricePerLitre) {
        SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        SimpleDateFormat time = new SimpleDateFormat("HH:mm", Locale.US);
        StringBuilder b = new StringBuilder(
                "date,start,duration_min,distance_km,avg_kmh,top_kmh,fuel_l,l_per_100km,cost_cad,fuel_estimated\n");
        for (Trip t : trips) {
            Date d = new Date(t.startWallMs);
            b.append(date.format(d)).append(',')
                    .append(time.format(d)).append(',')
                    .append(String.format(Locale.US, "%.0f,%.1f,%s,%.0f,%.2f,%s,%.2f,%s",
                            t.durationSec / 60.0, t.distanceKm, num(t.avgKmh(), 0), t.maxKmh, t.fuelL,
                            num(t.lPer100(), 1), t.cost(pricePerLitre), t.fuelEstimated ? "yes" : "no"))
                    .append('\n');
        }
        return b.toString();
    }

    private Trip snapshot(float fallbackLPer100) {
        Trip t = new Trip();
        t.startWallMs = startWall;
        t.distanceKm = km;
        t.maxKmh = max;
        double unmeasured = Math.max(0, km - kmWithFuel);
        t.fuelL = measuredFuel + unmeasured * fallbackLPer100 / 100.0;
        t.fuelEstimated = unmeasured > km * 0.1;
        return t;
    }

    private static String num(float v, int decimals) {
        return Float.isNaN(v) ? "" : String.format(Locale.US, "%." + decimals + "f", v);
    }
}
