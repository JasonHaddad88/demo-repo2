package app.drivedeck.obd;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Runs one adapter connection on a background thread: connects, then reads live values
 * in a loop. Fast-changing values (speed, revs, throttle) are read every cycle; slow ones
 * (temperatures, fuel level, voltage) take turns, one per cycle.
 */
public final class ObdSession {

    public interface Opener {
        ObdTransport open() throws IOException;
    }

    /** Called from the session thread; post to the UI thread yourself. */
    public interface Listener {
        void onStatus(String text, boolean connected, boolean busy);

        void onCodes(CodeReport report);

        void onBatteryTest(BatteryTest.Snapshot snapshot);
    }

    public static final class CodeReport {
        public boolean milOn;
        public int milCount;
        public final List<String> stored = new ArrayList<String>();
        public final List<String> pending = new ArrayList<String>();
        public String error;
        public String note;
    }

    private interface Job {
        void run(Elm327 elm) throws IOException;
    }

    private static final Pid[] FAST = {Pid.SPEED, Pid.RPM, Pid.THROTTLE, Pid.ENGINE_LOAD, Pid.MAF};
    private static final Pid[] SLOW = {Pid.COOLANT_TEMP, Pid.INTAKE_TEMP, Pid.FUEL_LEVEL,
            Pid.MODULE_VOLTAGE, Pid.AMBIENT_TEMP, Pid.TIMING_ADVANCE, Pid.INTAKE_PRESSURE, Pid.BARO, Pid.OIL_TEMP,
            Pid.SHORT_FUEL_TRIM, Pid.LONG_FUEL_TRIM, Pid.RUNTIME};

    /** Gasoline: stoichiometric air/fuel ratio and density (g/L). */
    private static final float AFR = 14.7f;
    private static final float FUEL_DENSITY = 745f;
    /** Civic 2.0 (K20C2) displacement in m^3, and a typical volumetric efficiency. */
    private static final double DISPLACEMENT = 0.001996;
    private static final double VOLUMETRIC_EFFICIENCY = 0.85;

    private final Opener opener;
    private final Listener listener;
    private final float[] values = new float[Pid.values().length];
    private final ConcurrentLinkedQueue<Job> jobs = new ConcurrentLinkedQueue<Job>();
    private volatile boolean stopRequested;
    private volatile boolean connected;
    private volatile float fuelRateLph = Float.NaN;
    private volatile float adapterVolts = Float.NaN;
    private volatile String vin;
    private volatile String protocol = "";
    private volatile ObdTransport transport;
    private Thread thread;

    public ObdSession(Opener opener, Listener listener) {
        this.opener = opener;
        this.listener = listener;
        Arrays.fill(values, Float.NaN);
    }

    public void start() {
        thread = new Thread(new Runnable() {
            @Override public void run() { loop(); }
        }, "obd-session");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        stopRequested = true;
        ObdTransport t = transport;
        if (t != null) t.close();
        if (thread != null) thread.interrupt();
    }

    public boolean isConnected() {
        return connected;
    }

    public synchronized float get(Pid pid) {
        return values[pid.ordinal()];
    }

    /** Stores a value. Used by the polling loop, and by previews/tests to show sample data. */
    public synchronized void put(Pid pid, float value) {
        values[pid.ordinal()] = value;
    }

    /** Marks the session connected without a car, for UI previews and tests. */
    public void setConnectedForPreview(boolean value) {
        connected = value;
    }

    /** Estimated fuel use in litres per hour, from the air flow into the engine. */
    public float fuelRateLph() {
        return fuelRateLph;
    }

    /** Battery voltage: from the car if it reports it, otherwise as measured by the adapter. */
    public float batteryVolts() {
        float v = get(Pid.MODULE_VOLTAGE);
        return Float.isNaN(v) ? adapterVolts : v;
    }

    public String vin() {
        return vin;
    }

    public String protocol() {
        return protocol;
    }

    public void requestCodes() {
        jobs.add(new Job() {
            @Override public void run(Elm327 elm) throws IOException { readCodes(elm, null); }
        });
    }

    public void requestClearCodes() {
        jobs.add(new Job() {
            @Override public void run(Elm327 elm) throws IOException {
                boolean ok = elm.clearCodes();
                readCodes(elm, ok ? "Codes cleared." : "The car did not confirm the clear. "
                        + "Try with the engine off and the ignition ON.");
            }
        });
    }

    /** Runs the winter battery test; normal readings pause until it finishes. */
    public void requestBatteryTest() {
        jobs.add(new Job() {
            @Override public void run(Elm327 elm) throws IOException { runBatteryTest(elm); }
        });
    }

    // ------------------------------------------------------------------ loop

    private void loop() {
        ObdTransport t = null;
        try {
            listener.onStatus("Connecting to the adapter…", false, true);
            t = opener.open();
            transport = t;
            if (stopRequested) return;

            Elm327 elm = new Elm327(t);
            listener.onStatus("Adapter found. Talking to the car…", false, true);
            elm.initialize();

            Set<Integer> supported = elm.supportedPids();
            List<Pid> fast = new ArrayList<Pid>();
            List<Pid> slow = new ArrayList<Pid>();
            for (Pid p : FAST) if (supported.contains(p.code)) fast.add(p);
            if (!supported.contains(Pid.MAF.code)) {
                // No air-flow sensor reading: estimate air flow from manifold pressure instead.
                for (Pid p : new Pid[]{Pid.INTAKE_PRESSURE, Pid.INTAKE_TEMP}) {
                    if (supported.contains(p.code)) fast.add(p);
                }
            }
            for (Pid p : SLOW) if (supported.contains(p.code) && !fast.contains(p)) slow.add(p);

            try {
                vin = elm.vin();
            } catch (Elm327.ObdException ignored) {
                // Optional.
            }
            protocol = elm.protocol();
            connected = true;
            listener.onStatus("Connected" + (protocol.isEmpty() ? "" : " · " + protocol), true, false);
            readCodes(elm, null);

            int cycle = 0;
            int slowIndex = 0;
            while (!stopRequested) {
                Job job;
                while ((job = jobs.poll()) != null) job.run(elm);
                for (Pid p : fast) put(p, elm.read(p));
                if (!slow.isEmpty()) {
                    Pid p = slow.get(slowIndex++ % slow.size());
                    put(p, elm.read(p));
                }
                if (!supported.contains(Pid.MODULE_VOLTAGE.code) && cycle % 25 == 0) {
                    adapterVolts = elm.adapterVoltage();
                }
                recomputeFuelRate();
                cycle++;
                Thread.sleep(t instanceof SimulatedCar ? 60 : 5);
            }
        } catch (IOException e) {
            if (!stopRequested) {
                listener.onStatus(e.getMessage() != null ? e.getMessage() : "Connection lost.", false, false);
            }
        } catch (InterruptedException ignored) {
            // Stopping.
        } catch (RuntimeException e) {
            if (!stopRequested) listener.onStatus("Connection failed: " + e.getMessage(), false, false);
        } finally {
            connected = false;
            if (t != null) t.close();
            if (stopRequested) listener.onStatus("Disconnected.", false, false);
        }
    }

    private void runBatteryTest(Elm327 elm) throws IOException {
        BatteryTest test = new BatteryTest();
        ObdTransport t = transport;
        if (t instanceof SimulatedCar) ((SimulatedCar) t).startEngineRestartScenario();
        long start = System.currentTimeMillis();
        long lastReport = 0;
        while (!stopRequested && !test.isDone()) {
            float volts;
            try {
                volts = elm.adapterVoltage();
            } catch (IOException e) {
                test.fail("The adapter lost power or connection during the test. Cheap adapters can "
                        + "reset while the engine cranks; reconnect and try again.");
                listener.onBatteryTest(test.snapshot());
                throw e;
            }
            long now = System.currentTimeMillis();
            test.add(now, volts);
            if (now - start > 90000) test.fail("The test timed out.");
            if (now - lastReport > 150) {
                listener.onBatteryTest(test.snapshot());
                lastReport = now;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        listener.onBatteryTest(test.snapshot());
    }

    private void readCodes(Elm327 elm, String note) throws IOException {
        CodeReport report = new CodeReport();
        report.note = note;
        try {
            Elm327.Status status = elm.status();
            if (status != null) {
                report.milOn = status.milOn;
                report.milCount = status.codeCount;
            }
            report.stored.addAll(elm.readCodes(0x03));
            report.pending.addAll(elm.readCodes(0x07));
            for (String p : new ArrayList<String>(report.pending)) {
                if (report.stored.contains(p)) report.pending.remove(p);
            }
        } catch (Elm327.ObdException e) {
            report.error = e.getMessage();
        }
        listener.onCodes(report);
    }

    /** Recomputes the fuel-rate estimate from the latest air-flow values. */
    public void recomputeFuelRate() {
        float maf = get(Pid.MAF);
        if (Float.isNaN(maf)) {
            float map = get(Pid.INTAKE_PRESSURE);
            float iat = get(Pid.INTAKE_TEMP);
            float rpm = get(Pid.RPM);
            if (!Float.isNaN(map) && !Float.isNaN(iat) && !Float.isNaN(rpm)) {
                // Ideal gas law: air mass = P * V / (R * T), with V the air volume pumped per second.
                double volumePerSecond = DISPLACEMENT * (rpm / 120.0) * VOLUMETRIC_EFFICIENCY;
                maf = (float) (map * 1000.0 * volumePerSecond / (287.05 * (iat + 273.15)) * 1000.0);
            }
        }
        fuelRateLph = Float.isNaN(maf) ? Float.NaN : maf * 3600f / (AFR * FUEL_DENSITY);
    }
}
