package app.drivedeck.obd;

import java.util.Locale;

/** Standard OBD-II mode 01 values (SAE J1979) that the app reads, with their formulas. */
public enum Pid {
    ENGINE_LOAD(0x04, 1),
    COOLANT_TEMP(0x05, 1),
    SHORT_FUEL_TRIM(0x06, 1),
    LONG_FUEL_TRIM(0x07, 1),
    INTAKE_PRESSURE(0x0B, 1),
    RPM(0x0C, 2),
    SPEED(0x0D, 1),
    TIMING_ADVANCE(0x0E, 1),
    INTAKE_TEMP(0x0F, 1),
    MAF(0x10, 2),
    THROTTLE(0x11, 1),
    RUNTIME(0x1F, 2),
    FUEL_LEVEL(0x2F, 1),
    BARO(0x33, 1),
    MODULE_VOLTAGE(0x42, 2),
    AMBIENT_TEMP(0x46, 1),
    OIL_TEMP(0x5C, 1);

    public final int code;
    public final int bytes;

    Pid(int code, int bytes) {
        this.code = code;
        this.bytes = bytes;
    }

    public String command() {
        return String.format(Locale.US, "01%02X", code);
    }

    /** Decodes a full response message ("41", pid, data...). Returns NaN if it is too short. */
    public float decode(byte[] m) {
        if (m == null || m.length < 2 + bytes) return Float.NaN;
        int a = m[2] & 0xFF;
        int b = bytes > 1 ? m[3] & 0xFF : 0;
        switch (this) {
            case ENGINE_LOAD:
            case THROTTLE:
            case FUEL_LEVEL:
                return a * 100f / 255f;
            case COOLANT_TEMP:
            case INTAKE_TEMP:
            case AMBIENT_TEMP:
            case OIL_TEMP:
                return a - 40f;
            case SHORT_FUEL_TRIM:
            case LONG_FUEL_TRIM:
                return (a - 128) * 100f / 128f;
            case INTAKE_PRESSURE:
            case BARO:
            case SPEED:
                return a;
            case RPM:
                return (a * 256 + b) / 4f;
            case TIMING_ADVANCE:
                return a / 2f - 64f;
            case MAF:
                return (a * 256 + b) / 100f;
            case RUNTIME:
                return a * 256 + b;
            case MODULE_VOLTAGE:
                return (a * 256 + b) / 1000f;
            default:
                return Float.NaN;
        }
    }
}
