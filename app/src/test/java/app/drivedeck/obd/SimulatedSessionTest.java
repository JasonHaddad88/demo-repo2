package app.drivedeck.obd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.junit.Test;

/** Runs the real adapter driver against the simulated car, end to end. */
public class SimulatedSessionTest {

    private long nanos;
    private final SimulatedCar car = new SimulatedCar(new SimulatedCar.Clock() {
        @Override public long nanos() { return nanos; }
    });
    private final Elm327 elm = new Elm327(car);

    private void advanceSeconds(double seconds) {
        // Step in small increments like a real clock would.
        for (int i = 0; i < seconds * 20; i++) {
            nanos += 50_000_000L;
            car.lateralG();
        }
    }

    @Test
    public void fullSession() throws Exception {
        elm.initialize();
        assertEquals("CAN 11-bit 500k", elm.protocol());

        Set<Integer> supported = elm.supportedPids();
        assertTrue(supported.contains(Pid.RPM.code));
        assertTrue(supported.contains(Pid.MODULE_VOLTAGE.code));
        assertFalse(supported.contains(Pid.OIL_TEMP.code));

        assertEquals(750f, elm.read(Pid.RPM), 5f);
        assertEquals(0f, elm.read(Pid.SPEED), 0f);
        assertTrue(Float.isNaN(elm.read(Pid.OIL_TEMP)));

        // Into the city segment: the car should be moving and revving.
        advanceSeconds(14);
        float speed = elm.read(Pid.SPEED);
        float rpm = elm.read(Pid.RPM);
        assertTrue("speed " + speed, speed > 20 && speed < 60);
        assertTrue("rpm " + rpm, rpm > 1200 && rpm < 4000);
        assertEquals(14.2f, elm.read(Pid.MODULE_VOLTAGE), 0.05f);
        assertEquals(14.2f, elm.adapterVoltage(), 0.05f);

        assertEquals(SimulatedCar.DEMO_VIN, elm.vin());

        Elm327.Status status = elm.status();
        assertNotNull(status);
        assertTrue(status.milOn);
        assertEquals(1, status.codeCount);
        assertEquals(Collections.singletonList("P0456"), elm.readCodes(0x03));
        assertTrue(elm.readCodes(0x07).isEmpty());

        assertTrue(elm.clearCodes());
        assertTrue(elm.readCodes(0x03).isEmpty());
        assertFalse(elm.status().milOn);
    }

    @Test
    public void batteryTestAgainstSimulatedRestart() throws Exception {
        elm.initialize();
        car.startEngineRestartScenario();
        BatteryTest test = new BatteryTest();
        long ms = 0;
        while (!test.isDone() && ms < 60000) {
            nanos += 40_000_000L;
            ms += 40;
            test.add(ms, elm.adapterVoltage());
        }
        BatteryTest.Snapshot s = test.snapshot();
        assertTrue(s.problem, s.problem == null);
        assertEquals(12.6f, s.resting, 0.06f);
        assertTrue("crank " + s.crankMin, s.crankMin > 10.0f && s.crankMin < 10.6f);
        assertEquals(14.4f, s.charging, 0.05f);
        assertEquals(BatteryTest.Grade.GOOD, s.overall());
    }

    @Test
    public void corneringProducesLateralG() throws Exception {
        advanceSeconds(23); // into the right-hand corner at ~50 km/h
        double lat = car.lateralG();
        assertTrue("lateral " + lat, lat > 0.1 && lat < 0.6);
    }

    @Test
    public void sessionPollsValuesAndComputesFuelRate() throws Exception {
        final List<String> statuses = Collections.synchronizedList(new java.util.ArrayList<String>());
        final ObdSession.CodeReport[] codes = new ObdSession.CodeReport[1];
        ObdSession session = new ObdSession(new ObdSession.Opener() {
            @Override public ObdTransport open() { return new SimulatedCar(); }
        }, new ObdSession.Listener() {
            @Override public void onStatus(String text, boolean connected, boolean busy) { statuses.add(text); }
            @Override public void onCodes(ObdSession.CodeReport report) { codes[0] = report; }
            @Override public void onBatteryTest(BatteryTest.Snapshot snapshot) { }
        });
        session.start();
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline
                && (Float.isNaN(session.fuelRateLph()) || Float.isNaN(session.get(Pid.COOLANT_TEMP)))) {
            Thread.sleep(50);
        }
        assertTrue(statuses.toString(), session.isConnected());
        assertFalse(Float.isNaN(session.get(Pid.RPM)));
        assertFalse(Float.isNaN(session.get(Pid.COOLANT_TEMP)));
        float fuel = session.fuelRateLph();
        assertTrue("idle fuel " + fuel, fuel > 0.3f && fuel < 3f);
        assertNotNull(codes[0]);
        assertEquals(Collections.singletonList("P0456"), codes[0].stored);
        assertEquals(SimulatedCar.DEMO_VIN, session.vin());
        session.stop();
    }
}
