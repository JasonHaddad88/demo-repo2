package app.drivedeck.obd;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Winter battery test: measures the battery at rest (ignition ON, engine off), how far it
 * dips while the starter cranks the engine, and whether the alternator then charges it.
 *
 * Feed it voltage samples as fast as the adapter allows; it detects each phase by itself.
 */
public final class BatteryTest {

    public enum Phase { MEASURING_REST, WAITING_FOR_CRANK, CRANKING, MEASURING_CHARGE, DONE }

    public enum Grade { GOOD, FAIR, POOR, UNKNOWN }

    /** An immutable copy for the UI thread. */
    public static final class Snapshot {
        public final Phase phase;
        public final float latest;
        public final float resting;
        public final float crankMin;
        public final float charging;
        public final String problem;

        Snapshot(Phase phase, float latest, float resting, float crankMin, float charging, String problem) {
            this.phase = phase;
            this.latest = latest;
            this.resting = resting;
            this.crankMin = crankMin;
            this.charging = charging;
            this.problem = problem;
        }

        public boolean done() {
            return phase == Phase.DONE;
        }

        public Grade restingGrade() {
            if (Float.isNaN(resting)) return Grade.UNKNOWN;
            return resting >= 12.6f ? Grade.GOOD : resting >= 12.4f ? Grade.FAIR : Grade.POOR;
        }

        public String restingText() {
            switch (restingGrade()) {
                case GOOD: return "fully charged";
                case FAIR: return "partly charged";
                case POOR: return "low: charge it, then test again";
                default: return "";
            }
        }

        public Grade crankGrade() {
            if (Float.isNaN(crankMin)) return Grade.UNKNOWN;
            return crankMin >= 10.0f ? Grade.GOOD : crankMin >= 9.6f ? Grade.FAIR : Grade.POOR;
        }

        public String crankText() {
            switch (crankGrade()) {
                case GOOD: return "strong";
                case FAIR: return "OK, but getting weaker";
                case POOR: return "weak: likely to fail on a cold morning";
                default: return "";
            }
        }

        public Grade chargingGrade() {
            if (Float.isNaN(charging)) return Grade.UNKNOWN;
            if (charging > 15.0f || charging < 12.6f) return Grade.POOR;
            return charging >= 13.2f ? Grade.GOOD : Grade.FAIR;
        }

        public String chargingText() {
            if (Float.isNaN(charging)) return "";
            if (charging > 15.0f) return "too high: the alternator may be overcharging";
            if (charging < 12.6f) return "not charging: have the alternator checked";
            return charging >= 13.2f ? "alternator charging" : "low: recheck after a drive";
        }

        /** Worst of the three grades. */
        public Grade overall() {
            if (problem != null) return Grade.UNKNOWN;
            Grade worst = Grade.GOOD;
            for (Grade g : new Grade[]{restingGrade(), crankGrade(), chargingGrade()}) {
                if (g == Grade.UNKNOWN) return Grade.UNKNOWN;
                if (g.ordinal() > worst.ordinal()) worst = g;
            }
            return worst;
        }

        public String verdict() {
            switch (overall()) {
                case GOOD: return "Battery and charging look healthy.";
                case FAIR: return "Battery is OK for now. Test again in a few weeks, especially before a cold snap.";
                case POOR: return "Battery or charging needs attention soon. Have it load-tested at a shop.";
                default: return problem != null ? problem : "";
            }
        }
    }

    private static final long REST_MS = 1500;
    private static final long WAIT_FOR_CRANK_MS = 45000;
    private static final long CRANK_TIMEOUT_MS = 15000;
    private static final long CHARGE_SETTLE_MS = 1000;
    private static final long CHARGE_MEASURE_MS = 4000;
    /** A drop this far below resting voltage means the starter is cranking. */
    private static final float CRANK_DROP = 0.8f;

    private Phase phase = Phase.MEASURING_REST;
    private boolean started;
    private long startMs;
    private long phaseStartMs;
    private final List<Float> restSamples = new ArrayList<Float>();
    private float latest = Float.NaN;
    private float resting = Float.NaN;
    private float crankMin = Float.NaN;
    private float charging = Float.NaN;
    private double chargeSum;
    private int chargeCount;
    private String problem;

    public void add(long timeMs, float volts) {
        if (Float.isNaN(volts) || phase == Phase.DONE) return;
        if (!started) {
            started = true;
            startMs = timeMs;
            phaseStartMs = timeMs;
        }
        latest = volts;
        switch (phase) {
            case MEASURING_REST:
                restSamples.add(volts);
                if (timeMs - startMs >= REST_MS) {
                    resting = median(restSamples);
                    if (resting > 13.2f) {
                        fail("The engine seems to be running already. Turn it off, switch the ignition ON "
                                + "without starting, then run the test again.");
                    } else {
                        enter(Phase.WAITING_FOR_CRANK, timeMs);
                    }
                }
                break;
            case WAITING_FOR_CRANK:
                if (volts < resting - CRANK_DROP) {
                    crankMin = volts;
                    enter(Phase.CRANKING, timeMs);
                } else if (timeMs - phaseStartMs > WAIT_FOR_CRANK_MS) {
                    fail("No engine start detected within 45 seconds. Run the test again and start "
                            + "the engine when asked.");
                }
                break;
            case CRANKING:
                crankMin = Math.min(crankMin, volts);
                if (volts > 13.0f || volts > resting + 0.4f) {
                    enter(Phase.MEASURING_CHARGE, timeMs);
                } else if (timeMs - phaseStartMs > CRANK_TIMEOUT_MS) {
                    fail("The engine didn't seem to start (or the alternator isn't charging).");
                }
                break;
            case MEASURING_CHARGE:
                if (timeMs - phaseStartMs >= CHARGE_SETTLE_MS) {
                    chargeSum += volts;
                    chargeCount++;
                }
                if (timeMs - phaseStartMs >= CHARGE_MEASURE_MS && chargeCount > 0) {
                    charging = (float) (chargeSum / chargeCount);
                    phase = Phase.DONE;
                }
                break;
            default:
                break;
        }
    }

    public void fail(String message) {
        if (problem == null) problem = message;
        phase = Phase.DONE;
    }

    public boolean isDone() {
        return phase == Phase.DONE;
    }

    public Snapshot snapshot() {
        return new Snapshot(phase, latest, resting, crankMin, charging, problem);
    }

    private void enter(Phase next, long timeMs) {
        phase = next;
        phaseStartMs = timeMs;
    }

    private static float median(List<Float> values) {
        List<Float> sorted = new ArrayList<Float>(values);
        Collections.sort(sorted);
        return sorted.get(sorted.size() / 2);
    }
}
