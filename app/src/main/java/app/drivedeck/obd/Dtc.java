package app.drivedeck.obd;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Diagnostic trouble codes ("check engine" codes): decoding and plain-English descriptions. */
public final class Dtc {

    private static final char[] SYSTEMS = {'P', 'C', 'B', 'U'};
    private static final String HEX = "0123456789ABCDEF";
    private static final Map<String, String> DESCRIPTIONS = new HashMap<String, String>();

    static {
        d("P0011", "Intake camshaft timing over-advanced (bank 1)");
        d("P0101", "Mass air flow (MAF) sensor range/performance");
        d("P0102", "Mass air flow (MAF) sensor circuit low");
        d("P0103", "Mass air flow (MAF) sensor circuit high");
        d("P0106", "Manifold pressure (MAP) sensor range/performance");
        d("P0107", "Manifold pressure (MAP) sensor circuit low");
        d("P0108", "Manifold pressure (MAP) sensor circuit high");
        d("P0113", "Intake air temperature sensor circuit high");
        d("P0117", "Engine coolant temperature sensor circuit low");
        d("P0118", "Engine coolant temperature sensor circuit high");
        d("P0121", "Throttle position sensor range/performance");
        d("P0128", "Coolant thermostat: engine not reaching operating temperature");
        d("P0133", "Oxygen (A/F) sensor slow response (bank 1 sensor 1)");
        d("P0134", "Oxygen (A/F) sensor no activity (bank 1 sensor 1)");
        d("P0135", "Oxygen (A/F) sensor heater circuit (bank 1 sensor 1)");
        d("P0137", "Oxygen sensor low voltage (bank 1 sensor 2)");
        d("P0138", "Oxygen sensor high voltage (bank 1 sensor 2)");
        d("P0141", "Oxygen sensor heater circuit (bank 1 sensor 2)");
        d("P0171", "System too lean (bank 1)");
        d("P0172", "System too rich (bank 1)");
        d("P0300", "Random/multiple cylinder misfire detected");
        d("P0301", "Cylinder 1 misfire detected");
        d("P0302", "Cylinder 2 misfire detected");
        d("P0303", "Cylinder 3 misfire detected");
        d("P0304", "Cylinder 4 misfire detected");
        d("P0325", "Knock sensor 1 circuit");
        d("P0335", "Crankshaft position sensor A circuit");
        d("P0340", "Camshaft position sensor A circuit");
        d("P0420", "Catalytic converter efficiency below threshold (bank 1)");
        d("P0441", "Evaporative emission (EVAP) system incorrect purge flow");
        d("P0442", "EVAP system small leak detected");
        d("P0455", "EVAP system large leak detected");
        d("P0456", "EVAP system very small leak detected (often a loose gas cap)");
        d("P0457", "EVAP system leak detected: fuel cap loose or off");
        d("P0496", "EVAP system high purge flow");
        d("P0500", "Vehicle speed sensor A");
        d("P0505", "Idle air control system");
        d("P0507", "Idle speed higher than expected");
        d("P0562", "System voltage low");
        d("P0563", "System voltage high");
        d("P0700", "Transmission control system fault (check transmission codes)");
        d("P0715", "Transmission input/turbine speed sensor circuit");
        d("P0720", "Transmission output speed sensor circuit");
        d("P0741", "Torque converter clutch performance or stuck off");
        d("U0100", "Lost communication with the engine computer (ECM/PCM)");
        d("U0101", "Lost communication with the transmission computer (TCM)");
    }

    private Dtc() { }

    private static void d(String code, String text) {
        DESCRIPTIONS.put(code, text);
    }

    /** Decodes the two bytes of one code, e.g. 0x04 0x56 -> "P0456". */
    public static String decode(int a, int b) {
        return new StringBuilder(5)
                .append(SYSTEMS[(a >> 6) & 0x03])
                .append((a >> 4) & 0x03)
                .append(HEX.charAt(a & 0x0F))
                .append(HEX.charAt((b >> 4) & 0x0F))
                .append(HEX.charAt(b & 0x0F))
                .toString();
    }

    /**
     * Parses one mode 03/07/0A response. On CAN cars (like the Civic) the byte after the mode
     * is the number of codes; older protocols send fixed groups of three codes padded with 0000.
     */
    public static List<String> parse(byte[] m) {
        List<String> out = new ArrayList<String>();
        if (m == null || m.length < 2) return out;
        int start;
        int count;
        if ((m.length - 1) % 2 == 1) {
            count = m[1] & 0xFF;
            start = 2;
        } else {
            count = Integer.MAX_VALUE;
            start = 1;
        }
        for (int i = start; i + 1 < m.length && out.size() < count; i += 2) {
            int a = m[i] & 0xFF;
            int b = m[i + 1] & 0xFF;
            if (a == 0 && b == 0) continue;
            out.add(decode(a, b));
        }
        return out;
    }

    /** A short description for well-known generic codes, or a hint about what kind of code it is. */
    public static String describe(String code) {
        String known = DESCRIPTIONS.get(code);
        if (known != null) return known;
        if (code.length() < 2) return "Unknown code";
        String area;
        switch (code.charAt(0)) {
            case 'P': area = "Powertrain (engine/transmission)"; break;
            case 'C': area = "Chassis (brakes/steering)"; break;
            case 'B': area = "Body"; break;
            default: area = "Network/communication"; break;
        }
        boolean generic = code.charAt(1) == '0' || (code.charAt(0) == 'P' && code.charAt(1) == '2');
        return area + (generic ? " code: look it up for details" : " code, Honda-specific: look it up for details");
    }
}
