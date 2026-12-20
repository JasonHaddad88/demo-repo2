package app.drivedeck;

/**
 * Healthy ranges for a warmed-up 2.0 L Civic engine (2016-2021 generation) and how to judge a
 * reading against them. These are typical values for a healthy engine, not Honda factory specs.
 */
final class Health {
    static final int NONE = 0;   // no judgement (e.g. speed, or not meaningful right now)
    static final int GOOD = 1;
    static final int COLD = 2;   // engine not warmed up yet
    static final int WARN = 3;
    static final int ALERT = 4;

    /** Coolant temperature at which the engine counts as warmed up. */
    static final float WARM_C = 70f;

    private Health() { }

    static boolean running(float rpm) {
        return !Float.isNaN(rpm) && rpm > 400;
    }

    /** Idling with a warm engine: the condition several "at idle" ranges assume. */
    static boolean idleWarm(float speedKmh, float rpm, float coolantC) {
        return running(rpm) && !Float.isNaN(speedKmh) && speedKmh < 1
                && !Float.isNaN(coolantC) && coolantC >= WARM_C;
    }

    static int coolant(float c) {
        if (Float.isNaN(c)) return NONE;
        if (c < 60) return COLD;
        if (c <= 104) return GOOD;
        if (c < 110) return WARN;
        return ALERT;
    }

    static int intakeAir(float c) {
        if (Float.isNaN(c)) return NONE;
        return c > 65 ? WARN : GOOD;
    }

    static int battery(float volts, boolean engineRunning) {
        if (Float.isNaN(volts)) return NONE;
        if (engineRunning) {
            // Honda's smart charging lets the voltage drop to about 12.5 V while cruising.
            if (volts > 15.0f || volts < 12.0f) return ALERT;
            if (volts > 14.8f || volts < 12.5f) return WARN;
            return GOOD;
        }
        if (volts < 12.0f) return ALERT;
        if (volts < 12.4f) return WARN;
        return GOOD;
    }

    static String batteryRange(boolean engineRunning) {
        return engineRunning ? "12.5–14.7" : "12.4–12.7";
    }

    static int idleRpm(float rpm, boolean idleWarm) {
        if (!idleWarm || Float.isNaN(rpm)) return NONE;
        return rpm > 1100 || rpm < 550 ? WARN : GOOD;
    }

    static int shortTrim(float pct) {
        if (Float.isNaN(pct)) return NONE;
        float a = Math.abs(pct);
        return a <= 10 ? GOOD : a <= 25 ? WARN : ALERT;
    }

    static int longTrim(float pct) {
        if (Float.isNaN(pct)) return NONE;
        float a = Math.abs(pct);
        return a <= 10 ? GOOD : a <= 20 ? WARN : ALERT;
    }

    /** Short + long trim: how much the computer is correcting the fuel mixture overall. */
    static int fuelMix(float shortPct, float longPct) {
        if (Float.isNaN(shortPct) || Float.isNaN(longPct)) return NONE;
        float a = Math.abs(shortPct + longPct);
        return a <= 10 ? GOOD : a <= 20 ? WARN : ALERT;
    }

    static String fuelMixVerdict(float shortPct, float longPct) {
        if (Float.isNaN(shortPct) || Float.isNaN(longPct)) return "—";
        float total = shortPct + longPct;
        if (total > 10) return "LEAN";
        if (total < -10) return "RICH";
        return "BALANCED";
    }

    static int manifoldPressure(float kpa, boolean idleWarm) {
        if (!idleWarm || Float.isNaN(kpa)) return NONE;
        return kpa > 45 ? WARN : GOOD;
    }

    static int idleFuelRate(float litresPerHour, boolean idleWarm) {
        if (!idleWarm || Float.isNaN(litresPerHour)) return NONE;
        return litresPerHour > 1.5f ? WARN : GOOD;
    }

    static int economy(float lPer100) {
        if (Float.isNaN(lPer100)) return NONE;
        if (lPer100 <= 6.5f) return GOOD;
        if (lPer100 > 10f) return WARN;
        return NONE;
    }

    static int fuelLevel(float pct) {
        if (Float.isNaN(pct)) return NONE;
        if (pct < 8) return ALERT;
        if (pct < 15) return WARN;
        return NONE;
    }

    /** Warm-up advice shown on the DRIVE screen. */
    static String warmupAdvice(float coolantC) {
        if (coolantC < 40) return "ENGINE COLD · drive gently, no hard acceleration";
        if (coolantC < WARM_C) return "WARMING UP · keep it under 3,000 rpm";
        if (coolantC >= 105) return "RUNNING HOT · go easy and watch the temperature";
        return "ENGINE WARM · ready for full power";
    }
}
