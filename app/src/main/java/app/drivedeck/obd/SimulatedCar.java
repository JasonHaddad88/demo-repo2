package app.drivedeck.obd;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A pretend ELM327 adapter plugged into a pretend car, for Demo mode and tests.
 *
 * It answers the same text commands a real adapter does, so Demo mode exercises the
 * real parsing code. The "car" loops through a short drive: idle, city driving with a
 * corner, a stop, then a highway run with curves.
 */
public final class SimulatedCar implements ObdTransport {

    /** Time source, so tests can control the simulated drive. */
    public interface Clock {
        long nanos();
    }

    private static final Charset ASCII = Charset.forName("US-ASCII");
    public static final String DEMO_VIN = "DEMO0DRIVEDECK000";

    private static final Set<Integer> SUPPORTED = new HashSet<Integer>(Arrays.asList(
            0x01, 0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11,
            0x1F, 0x20, 0x2F, 0x33, 0x40, 0x42, 0x46));

    /** Drive segments: {seconds, target km/h, road curvature in 1/m (positive = right turn)}. */
    private static final double[][] ROUTE = {
            {6, 0, 0},
            {14, 50, 0},
            {6, 50, 1 / 60.0},
            {8, 50, 0},
            {7, 0, 0},
            {4, 0, 0},
            {18, 100, 0},
            {10, 100, 1 / 400.0},
            {10, 100, -1 / 350.0},
            {8, 100, 0},
            {8, 60, 0},
            {6, 60, -1 / 80.0},
            {9, 0, 0},
    };
    private static final double ROUTE_SECONDS;

    /** Engine-restart scenario for the battery test: off, then cranking, then charging. */
    private static final double CRANK_START = 3.0;
    private static final double CRANK_END = 3.9;
    private static final double RESTART_SECONDS = 10.0;

    static {
        double total = 0;
        for (double[] seg : ROUTE) total += seg[0];
        ROUTE_SECONDS = total;
    }

    private final Clock clock;
    private final StringBuilder input = new StringBuilder();
    private final StringBuilder output = new StringBuilder();
    private boolean echo = true;
    private boolean spaces = true;
    private volatile boolean closed;

    // Physics state.
    private long lastNs;
    private double t;
    private double routeT;
    private double restartAt = -1;
    private double speed;      // m/s
    private double accel;      // m/s^2
    private double curvature;  // 1/m
    private double throttle;   // %
    private double rpm = 750;
    private double coolant = 22;
    private double fuel = 0.62;

    // Trouble code state: one stored code so Demo mode has something to show.
    private boolean milOn = true;
    private final List<String> stored = new ArrayList<String>(Arrays.asList("P0456"));

    public SimulatedCar() {
        this(new Clock() {
            @Override public long nanos() { return System.nanoTime(); }
        });
    }

    public SimulatedCar(Clock clock) {
        this.clock = clock;
        this.lastNs = clock.nanos();
    }

    // ------------------------------------------------------------- transport

    @Override
    public synchronized void write(byte[] data) {
        input.append(new String(data, ASCII));
        int cr;
        while ((cr = input.indexOf("\r")) >= 0) {
            String cmd = input.substring(0, cr);
            input.delete(0, cr + 1);
            respond(cmd);
        }
    }

    @Override
    public int read(byte[] buffer, int timeoutMs) {
        if (closed) return -1;
        synchronized (this) {
            if (output.length() > 0) {
                int n = Math.min(buffer.length, output.length());
                byte[] bytes = output.substring(0, n).getBytes(ASCII);
                System.arraycopy(bytes, 0, buffer, 0, n);
                output.delete(0, n);
                return n;
            }
        }
        try {
            Thread.sleep(Math.min(timeoutMs, 10));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        }
        return 0;
    }

    @Override
    public void close() {
        closed = true;
    }

    // --------------------------------------------------------------- physics

    /** Sideways acceleration in g (positive = turning right). */
    public synchronized double lateralG() {
        step();
        return speed * speed * curvature / 9.80665;
    }

    /** Forward acceleration in g (positive = speeding up, negative = braking). */
    public synchronized double longitudinalG() {
        step();
        return accel / 9.80665;
    }

    private void step() {
        long now = clock.nanos();
        double dt = Math.min(0.5, Math.max(0, (now - lastNs) / 1e9));
        lastNs = now;
        if (dt == 0) return;
        t += dt;

        boolean restarting = restartAt >= 0;
        if (restarting && t - restartAt > RESTART_SECONDS) {
            restartAt = -1;
            restarting = false;
        }
        if (!restarting) routeT += dt; // the drive pauses while the engine restarts
        double[] seg = segmentAt(routeT % ROUTE_SECONDS);
        double target = restarting ? 0 : seg[1] / 3.6;
        double diff = target - speed;
        double desired = clamp(diff * 0.6, -3.8, 2.6);
        accel += (desired - accel) * Math.min(1, dt * 3);
        speed = Math.max(0, speed + accel * dt);
        if (speed == 0 && accel < 0) accel = 0;
        curvature += (seg[2] - curvature) * Math.min(1, dt * 1.5);

        double wantThrottle;
        if (accel > 0.05) wantThrottle = 15 + accel * 28;
        else if (target > 0 && diff > -0.5) wantThrottle = 8 + speed * 0.25;
        else wantThrottle = 0;
        throttle += (clamp(wantThrottle, 0, 100) - throttle) * Math.min(1, dt * 5);

        // A CVT keeps revs low when cruising and lets them rise when you press harder.
        double wantRpm = speed < 1 ? 750 : clamp(1100 + speed * 3.6 * 14 + Math.max(0, accel) * 700, 750, 6200);
        rpm += (wantRpm - rpm) * Math.min(1, dt * 4);
        if (restarting) {
            speed = 0;
            accel = 0;
            double s = t - restartAt;
            if (s < CRANK_END) rpm = s < CRANK_START ? 0 : 220;
        }
        coolant += (90 - coolant) * Math.min(1, dt / 45);
        fuel = Math.max(0.05, fuel - dt * 0.00002);
    }

    /**
     * Simulates switching the engine off and starting it again, as the battery test expects:
     * about 3 s with the ignition on, a short crank, then the alternator charging.
     */
    public synchronized void startEngineRestartScenario() {
        step();
        restartAt = t;
    }

    private double voltage() {
        if (restartAt >= 0) {
            double s = t - restartAt;
            if (s < CRANK_START) return 12.64 + 0.01 * Math.sin(t * 3);
            if (s < CRANK_END) return 10.45 + 0.25 * Math.sin(s * 47);
            if (s < CRANK_END + 0.4) return 12.2 + (s - CRANK_END) * 5.5;
            return 14.4;
        }
        return 14.2 + 0.03 * Math.sin(t * 0.7);
    }

    private static double[] segmentAt(double time) {
        double acc = 0;
        for (double[] seg : ROUTE) {
            acc += seg[0];
            if (time < acc) return seg;
        }
        return ROUTE[ROUTE.length - 1];
    }

    // ------------------------------------------------------------- protocol

    private void respond(String cmd) {
        String c = cmd.trim().toUpperCase(Locale.US).replace(" ", "");
        StringBuilder r = new StringBuilder();
        if (echo) r.append(cmd).append('\r');
        if (c.isEmpty()) {
            // A bare CR repeats the last command on a real ELM327; nothing to do here.
        } else if (c.startsWith("AT")) {
            r.append(at(c.substring(2))).append('\r');
        } else if (c.matches("[0-9A-F]+") && c.length() >= 2) {
            r.append(obd(c)).append('\r');
        } else {
            r.append("?\r");
        }
        r.append("\r>");
        output.append(r);
    }

    private String at(String a) {
        if (a.equals("Z")) {
            echo = true;
            spaces = true;
            return "\rELM327 v1.5";
        }
        if (a.equals("I")) return "ELM327 v1.5";
        if (a.equals("E0")) { echo = false; return "OK"; }
        if (a.equals("E1")) { echo = true; return "OK"; }
        if (a.equals("S0")) { spaces = false; return "OK"; }
        if (a.equals("S1")) { spaces = true; return "OK"; }
        if (a.equals("DPN")) return "A6";
        if (a.equals("DP")) return "AUTO, ISO 15765-4 (CAN 11/500)";
        if (a.equals("RV")) {
            step();
            return String.format(Locale.US, "%.1fV", voltage());
        }
        if (a.matches("(H|L|AT|SP|ST|CAF|M)[0-9A-F]*")) return "OK";
        return "?";
    }

    private synchronized String obd(String c) {
        step();
        int mode = Integer.parseInt(c.substring(0, 2), 16);
        switch (mode) {
            case 0x01: {
                if (c.length() < 4) return "?";
                int pid = Integer.parseInt(c.substring(2, 4), 16);
                int[] data = pidData(pid);
                if (data == null) return "NO DATA";
                int[] msg = new int[data.length + 2];
                msg[0] = 0x41;
                msg[1] = pid;
                System.arraycopy(data, 0, msg, 2, data.length);
                return hex(msg);
            }
            case 0x03: {
                int[] msg = new int[2 + stored.size() * 2];
                msg[0] = 0x43;
                msg[1] = stored.size();
                for (int i = 0; i < stored.size(); i++) {
                    int[] code = encode(stored.get(i));
                    msg[2 + i * 2] = code[0];
                    msg[3 + i * 2] = code[1];
                }
                return hex(msg);
            }
            case 0x07:
                return hex(new int[]{0x47, 0x00});
            case 0x04:
                stored.clear();
                milOn = false;
                return hex(new int[]{0x44});
            case 0x09:
                if (c.equals("0902")) return vinFrames();
                return "NO DATA";
            default:
                return "NO DATA";
        }
    }

    private int[] pidData(int pid) {
        if (pid % 0x20 == 0) return bitmap(pid);
        if (!SUPPORTED.contains(pid)) return null;
        double load = 18 + throttle * 0.7;
        switch (pid) {
            case 0x01: return new int[]{(milOn ? 0x80 : 0) | stored.size(), 0x07, 0x65, 0x00};
            case 0x04: return one(load * 255 / 100);
            case 0x05: return one(coolant + 40);
            case 0x06: return one(128 + 3 * Math.sin(t * 1.7));
            case 0x07: return one(131);
            case 0x0B: return one(30 + throttle * 0.7);
            case 0x0C: return two(rpm * 4);
            case 0x0D: return one(speed * 3.6);
            case 0x0E: return one((12 + throttle * 0.1 + 64) * 2);
            case 0x0F: return one(31 + 40);
            case 0x10: return two(1.996 * rpm / 120 * 1.18 * (0.1 + 0.9 * load / 100) * 100);
            case 0x11: return one(throttle * 255 / 100);
            case 0x1F: return two(t);
            case 0x2F: return one(fuel * 255);
            case 0x33: return one(100);
            case 0x42: return two(voltage() * 1000);
            case 0x46: return one(-3 + 40);
            default: return null;
        }
    }

    private int[] bitmap(int base) {
        if (base != 0 && !SUPPORTED.contains(base)) return null;
        int[] b = new int[4];
        for (int i = 0; i < 32; i++) {
            if (SUPPORTED.contains(base + i + 1)) b[i / 8] |= 1 << (7 - (i % 8));
        }
        return b;
    }

    private String vinFrames() {
        byte[] vin = DEMO_VIN.getBytes(ASCII);
        int[] all = new int[3 + vin.length];
        all[0] = 0x49;
        all[1] = 0x02;
        all[2] = 0x01;
        for (int i = 0; i < vin.length; i++) all[3 + i] = vin[i];
        StringBuilder r = new StringBuilder(String.format(Locale.US, "%03X", all.length));
        int index = 0;
        int frame = 0;
        while (index < all.length) {
            int len = frame == 0 ? 6 : 7;
            int[] chunk = Arrays.copyOfRange(all, index, Math.min(all.length, index + len));
            r.append('\r').append(frame).append(':').append(spaces ? " " : "").append(hex(chunk));
            index += len;
            frame++;
        }
        return r.toString();
    }

    private static int[] encode(String code) {
        int system = "PCBU".indexOf(code.charAt(0));
        int a = (system << 6) | ((code.charAt(1) - '0') << 4) | Character.digit(code.charAt(2), 16);
        int b = Integer.parseInt(code.substring(3, 5), 16);
        return new int[]{a, b};
    }

    private String hex(int[] bytes) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0 && spaces) b.append(' ');
            b.append(String.format(Locale.US, "%02X", bytes[i] & 0xFF));
        }
        return b.toString();
    }

    private static int[] one(double v) {
        return new int[]{(int) clamp(Math.round(v), 0, 255)};
    }

    private static int[] two(double v) {
        int x = (int) clamp(Math.round(v), 0, 65535);
        return new int[]{x >> 8, x & 0xFF};
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
