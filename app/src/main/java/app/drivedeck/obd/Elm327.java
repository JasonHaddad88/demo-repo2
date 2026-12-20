package app.drivedeck.obd;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Talks to an ELM327 (or clone) OBD-II adapter. Not thread-safe: use from one thread. */
public final class Elm327 {

    /** The adapter answered, but the car did not (ignition off, bus error, ...). */
    public static class ObdException extends IOException {
        public ObdException(String message) {
            super(message);
        }
    }

    /** Check-engine light state from mode 01 PID 01. */
    public static final class Status {
        public final boolean milOn;
        public final int codeCount;

        Status(boolean milOn, int codeCount) {
            this.milOn = milOn;
            this.codeCount = codeCount;
        }
    }

    private static final Charset ASCII = Charset.forName("US-ASCII");
    private static final Pattern VOLTS = Pattern.compile("(\\d+(?:\\.\\d+)?)V");

    private final ObdTransport transport;
    private final byte[] buffer = new byte[256];
    private String protocol = "";

    public Elm327(ObdTransport transport) {
        this.transport = transport;
    }

    /** Sends one command and returns everything up to the adapter's ">" prompt. */
    public String raw(String command, int timeoutMs) throws IOException {
        transport.write((command + "\r").getBytes(ASCII));
        StringBuilder reply = new StringBuilder();
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (reply.indexOf(">") < 0) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) throw new IOException("The adapter stopped responding.");
            int n = transport.read(buffer, (int) Math.min(left, 250));
            if (n < 0) throw new IOException("The adapter disconnected.");
            if (n > 0) reply.append(new String(buffer, 0, n, ASCII));
        }
        return reply.toString();
    }

    /** Resets the adapter, sets a compact reply format, and makes sure the car answers. */
    public void initialize() throws IOException {
        raw("ATZ", 5000);   // reset (prints the version banner)
        raw("ATE0", 2000);  // no echo
        raw("ATL0", 2000);  // no linefeeds
        raw("ATS0", 2000);  // no spaces
        raw("ATH0", 2000);  // no headers
        raw("ATAT1", 2000); // adaptive timing (some clones answer "?", which is fine)
        raw("ATSP0", 2000); // detect the protocol automatically (the Civic uses CAN 11-bit 500k)

        List<String> lines = ObdParser.lines(raw("0100", 20000), "0100");
        if (ObdParser.findResponse(ObdParser.messages(lines), 0x41, 0x00) == null) {
            String err = ObdParser.error(lines);
            throw new ObdException("The car didn't answer" + (err != null ? " (" + err + ")" : "")
                    + ". Turn the ignition ON and try again.");
        }
        protocol = describeProtocol(ObdParser.lines(raw("ATDPN", 2000), "ATDPN"));
    }

    public String protocol() {
        return protocol;
    }

    /** Sends an OBD request and returns the parsed messages; empty on "NO DATA". */
    public List<byte[]> request(String command, int timeoutMs) throws IOException {
        List<String> lines = ObdParser.lines(raw(command, timeoutMs), command);
        String err = ObdParser.error(lines);
        if (err != null && (err.equals("UNABLE TO CONNECT") || err.equals("CAN ERROR")
                || err.equals("BUS ERROR"))) {
            throw new ObdException("Lost contact with the car (" + err + "). Is the ignition still on?");
        }
        return ObdParser.messages(lines);
    }

    /** Reads one live value; NaN if the car doesn't report it. */
    public float read(Pid pid) throws IOException {
        byte[] m = ObdParser.findResponse(request(pid.command(), 2000), 0x41, pid.code);
        return m == null ? Float.NaN : pid.decode(m);
    }

    /** Asks the car which mode 01 PIDs it supports (merged across all ECUs that answer). */
    public Set<Integer> supportedPids() throws IOException {
        Set<Integer> supported = new HashSet<Integer>();
        for (int base = 0x00; base <= 0xC0; base += 0x20) {
            boolean answered = false;
            for (byte[] m : request(String.format(Locale.US, "01%02X", base), 3000)) {
                if (m.length < 6 || (m[0] & 0xFF) != 0x41 || (m[1] & 0xFF) != base) continue;
                answered = true;
                for (int i = 0; i < 32; i++) {
                    if (((m[2 + i / 8] >> (7 - (i % 8))) & 1) == 1) supported.add(base + i + 1);
                }
            }
            if (!answered || !supported.contains(base + 0x20)) break;
        }
        return supported;
    }

    public Status status() throws IOException {
        byte[] m = ObdParser.findResponse(request("0101", 2000), 0x41, 0x01);
        if (m == null || m.length < 3) return null;
        int a = m[2] & 0xFF;
        return new Status((a & 0x80) != 0, a & 0x7F);
    }

    /** Mode 03 = stored codes (check-engine light), mode 07 = pending codes (not yet confirmed). */
    public List<String> readCodes(int mode) throws IOException {
        Set<String> codes = new LinkedHashSet<String>();
        for (byte[] m : request(String.format(Locale.US, "%02X", mode), 5000)) {
            if ((m[0] & 0xFF) == 0x40 + mode) codes.addAll(Dtc.parse(m));
        }
        return new ArrayList<String>(codes);
    }

    /** Mode 04: clears codes and turns off the check-engine light. Returns true if the car confirmed. */
    public boolean clearCodes() throws IOException {
        for (byte[] m : request("04", 5000)) {
            if ((m[0] & 0xFF) == 0x44) return true;
        }
        return false;
    }

    /** Mode 09 PID 02: the vehicle identification number, or null if unavailable. */
    public String vin() throws IOException {
        List<byte[]> parts = new ArrayList<byte[]>();
        for (byte[] m : request("0902", 5000)) {
            if (m.length > 3 && (m[0] & 0xFF) == 0x49 && (m[1] & 0xFF) == 0x02) parts.add(m);
        }
        StringBuilder vin = new StringBuilder();
        for (byte[] m : parts) {
            for (int i = 3; i < m.length; i++) {
                int c = m[i] & 0xFF;
                if (c > 0x20 && c < 0x7F) vin.append((char) c);
            }
        }
        return vin.length() >= 17 ? vin.substring(vin.length() - 17) : null;
    }

    /** Battery voltage measured by the adapter itself (works even if the car lacks PID 42). */
    public float adapterVoltage() throws IOException {
        for (String line : ObdParser.lines(raw("ATRV", 2000), "ATRV")) {
            Matcher m = VOLTS.matcher(line.replace(" ", ""));
            if (m.find()) return Float.parseFloat(m.group(1));
        }
        return Float.NaN;
    }

    static String describeProtocol(List<String> lines) {
        if (lines.isEmpty()) return "";
        String p = lines.get(0).replace("A", "").trim();
        if (p.isEmpty()) return "";
        switch (p.charAt(0)) {
            case '1': return "SAE J1850 PWM";
            case '2': return "SAE J1850 VPW";
            case '3': return "ISO 9141-2";
            case '4':
            case '5': return "ISO 14230 KWP2000";
            case '6': return "CAN 11-bit 500k";
            case '7': return "CAN 29-bit 500k";
            case '8': return "CAN 11-bit 250k";
            case '9': return "CAN 29-bit 250k";
            default: return "";
        }
    }
}
