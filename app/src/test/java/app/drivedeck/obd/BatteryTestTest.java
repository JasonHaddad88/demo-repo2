package app.drivedeck.obd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BatteryTestTest {

    private long ms;

    private void feed(BatteryTest t, float volts, long durationMs) {
        for (long end = ms + durationMs; ms < end; ms += 50) t.add(ms, volts);
    }

    @Test
    public void healthyBattery() {
        BatteryTest t = new BatteryTest();
        feed(t, 12.65f, 2000);
        assertEquals(BatteryTest.Phase.WAITING_FOR_CRANK, t.snapshot().phase);
        feed(t, 12.6f, 3000);
        feed(t, 10.4f, 300);
        feed(t, 10.2f, 300);
        assertEquals(BatteryTest.Phase.CRANKING, t.snapshot().phase);
        feed(t, 14.3f, 5000);
        BatteryTest.Snapshot s = t.snapshot();
        assertTrue(s.done());
        assertEquals(12.65f, s.resting, 0.001f);
        assertEquals(10.2f, s.crankMin, 0.001f);
        assertEquals(14.3f, s.charging, 0.001f);
        assertEquals(BatteryTest.Grade.GOOD, s.overall());
    }

    @Test
    public void weakBatteryOnAColdMorning() {
        BatteryTest t = new BatteryTest();
        feed(t, 12.3f, 2000);
        feed(t, 9.2f, 800);
        feed(t, 14.1f, 5000);
        BatteryTest.Snapshot s = t.snapshot();
        assertEquals(BatteryTest.Grade.POOR, s.restingGrade());
        assertEquals(BatteryTest.Grade.POOR, s.crankGrade());
        assertEquals(BatteryTest.Grade.POOR, s.overall());
        assertTrue(s.verdict().contains("load-tested"));
    }

    @Test
    public void notChargingAfterStart() {
        BatteryTest t = new BatteryTest();
        feed(t, 12.6f, 2000);
        feed(t, 10.1f, 600);
        assertEquals(BatteryTest.Phase.CRANKING, t.snapshot().phase);
        // Voltage recovers a little but the alternator never kicks in.
        feed(t, 12.3f, 16000);
        assertNotNull(t.snapshot().problem);
    }

    @Test
    public void engineAlreadyRunning() {
        BatteryTest t = new BatteryTest();
        feed(t, 14.2f, 2000);
        BatteryTest.Snapshot s = t.snapshot();
        assertTrue(s.done());
        assertTrue(s.problem.contains("running already"));
    }
}
