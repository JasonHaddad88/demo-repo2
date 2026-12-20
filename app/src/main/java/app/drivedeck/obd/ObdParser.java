package app.drivedeck.obd;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns raw ELM327 text into OBD-II messages.
 *
 * Handles echo, spaces on or off, "SEARCHING...", several ECUs answering at once
 * (the Civic's engine and CVT computers often both reply), and ISO-TP multi-frame
 * answers such as the VIN, which the ELM327 prints as a byte count followed by
 * numbered "0:", "1:", ... lines.
 */
public final class ObdParser {

    private static final Pattern HEX = Pattern.compile("^[0-9A-F]+$");
    private static final Pattern FRAME = Pattern.compile("^([0-9A-F]):([0-9A-F]*)$");
    private static final Pattern BYTE_COUNT = Pattern.compile("^[0-9A-F]{3}$");

    private static final String[] ERRORS = {
            "NO DATA", "UNABLE TO CONNECT", "CAN ERROR", "BUS ERROR", "BUS BUSY", "FB ERROR",
            "DATA ERROR", "BUFFER FULL", "RX ERROR", "STOPPED", "ERROR", "?"
    };

    private ObdParser() { }

    /** Splits a raw reply into trimmed lines, dropping the prompt, the echoed command and status chatter. */
    public static List<String> lines(String raw, String sentCommand) {
        List<String> out = new ArrayList<String>();
        String sent = sentCommand == null ? "" : normalize(sentCommand);
        for (String line : raw.replace(">", "").split("[\r\n]+")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            String n = normalize(t);
            if (n.equals(sent)) continue;
            if (n.startsWith("SEARCHING") || n.startsWith("BUSINIT")) continue;
            out.add(t.toUpperCase(Locale.US));
        }
        return out;
    }

    /** Returns the first adapter error in the reply (e.g. "NO DATA"), or null if there is none. */
    public static String error(List<String> lines) {
        for (String line : lines) {
            String n = normalize(line);
            if (HEX.matcher(n).matches() || FRAME.matcher(n).matches()) continue;
            for (String e : ERRORS) {
                if (n.contains(normalize(e))) return e;
            }
        }
        return null;
    }

    /** Parses the reply lines into complete messages (mode byte first), one per ECU answer. */
    public static List<byte[]> messages(List<String> lines) {
        List<byte[]> out = new ArrayList<byte[]>();
        ByteArrayOutputStream current = null;
        int expected = -1;
        for (String line : lines) {
            String s = normalize(line);
            if (BYTE_COUNT.matcher(s).matches()) {
                flush(out, current, expected);
                current = new ByteArrayOutputStream();
                expected = Integer.parseInt(s, 16);
                continue;
            }
            Matcher frame = FRAME.matcher(s);
            if (frame.matches()) {
                if (current == null) {
                    current = new ByteArrayOutputStream();
                    expected = -1;
                } else if (frame.group(1).equals("0") && expected >= 0 && current.size() >= expected) {
                    // A new multi-frame answer started without its own byte-count line.
                    flush(out, current, expected);
                    current = new ByteArrayOutputStream();
                    expected = -1;
                }
                appendHex(current, frame.group(2));
                continue;
            }
            if (HEX.matcher(s).matches() && s.length() % 2 == 0) {
                flush(out, current, expected);
                current = null;
                expected = -1;
                out.add(hexToBytes(s));
            }
            // Anything else (errors, banners) is ignored here; see error().
        }
        flush(out, current, expected);
        return out;
    }

    /** Finds the first message whose first two bytes are {@code responseMode} and {@code pid}. */
    public static byte[] findResponse(List<byte[]> messages, int responseMode, int pid) {
        for (byte[] m : messages) {
            if (m.length >= 2 && (m[0] & 0xFF) == responseMode && (m[1] & 0xFF) == pid) return m;
        }
        return null;
    }

    static byte[] hexToBytes(String hex) {
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return b;
    }

    private static void appendHex(ByteArrayOutputStream out, String hex) {
        int len = hex.length() - (hex.length() % 2);
        for (int i = 0; i < len; i += 2) out.write(Integer.parseInt(hex.substring(i, i + 2), 16));
    }

    private static void flush(List<byte[]> out, ByteArrayOutputStream current, int expected) {
        if (current == null || current.size() == 0) return;
        byte[] bytes = current.toByteArray();
        if (expected > 0 && bytes.length > expected) {
            byte[] trimmed = new byte[expected];
            System.arraycopy(bytes, 0, trimmed, 0, expected);
            bytes = trimmed;
        }
        out.add(bytes);
    }

    private static String normalize(String s) {
        return s.replace(" ", "").toUpperCase(Locale.US);
    }
}
