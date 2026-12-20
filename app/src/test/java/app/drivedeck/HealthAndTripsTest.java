package app.drivedeck;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HealthAndTripsTest {

    @Test
    public void coolantRanges() {
        assertEquals(Health.COLD, Health.coolant(35));
        assertEquals(Health.GOOD, Health.coolant(90));
        assertEquals(Health.WARN, Health.coolant(107));
        assertEquals(Health.ALERT, Health.coolant(112));
        assertEquals(Health.NONE, Health.coolant(Float.NaN));
    }

    @Test
    public void batteryRangesDependOnEngineRunning() {
        assertEquals(Health.GOOD, Health.battery(14.2f, true));
        assertEquals(Health.GOOD, Health.battery(12.7f, true));  // Honda smart charging while cruising
        assertEquals(Health.WARN, Health.battery(12.3f, true));
        assertEquals(Health.ALERT, Health.battery(15.3f, true));
        assertEquals(Health.GOOD, Health.battery(12.6f, false));
        assertEquals(Health.WARN, Health.battery(12.3f, false));
        assertEquals(Health.ALERT, Health.battery(11.8f, false));
    }

    @Test
    public void fuelTrims() {
        assertEquals(Health.GOOD, Health.longTrim(4));
        assertEquals(Health.WARN, Health.longTrim(14));
        assertEquals("BALANCED", Health.fuelMixVerdict(2, 3));
        assertEquals("LEAN", Health.fuelMixVerdict(6, 9));
        assertEquals("RICH", Health.fuelMixVerdict(-4, -8));
        assertEquals(Health.WARN, Health.fuelMix(6, 9));
    }

    @Test
    public void idleChecksOnlyApplyWhenWarmAndStopped() {
        assertTrue(Health.idleWarm(0, 720, 88));
        assertFalse(Health.idleWarm(40, 1800, 88));
        assertFalse(Health.idleWarm(0, 1300, 40));
        assertEquals(Health.WARN, Health.idleRpm(1300, true));
        assertEquals(Health.NONE, Health.idleRpm(1300, false));
    }

    @Test
    public void warmupAdvice() {
        assertTrue(Health.warmupAdvice(20).startsWith("ENGINE COLD"));
        assertTrue(Health.warmupAdvice(55).startsWith("WARMING UP"));
        assertTrue(Health.warmupAdvice(80).startsWith("ENGINE WARM"));
        assertTrue(Health.warmupAdvice(108).startsWith("RUNNING HOT"));
    }

    @Test
    public void tripWithMeasuredFuel() {
        TripLog log = new TripLog();
        long t = 0;
        long wall = 1_766_000_000_000L;
        // 10 minutes at 60 km/h using 4 L/h.
        for (int i = 0; i < 600 * 10; i++, t += 100, wall += 100) {
            assertFalse(log.update(t, wall, 60, 4f, 7f));
        }
        TripLog.Trip cur = log.current(wall, 7f);
        assertNotNull(cur);
        assertEquals(10.0, cur.distanceKm, 0.05);
        // Then parked for more than 3 minutes: the trip ends by itself.
        boolean ended = false;
        for (int i = 0; i < 1900 && !ended; i++, t += 100, wall += 100) ended = log.update(t, wall, 0, 0.8f, 7f);
        assertTrue(ended);
        assertNull(log.current(wall, 7f));
        TripLog.Trip trip = log.trips().get(0);
        assertEquals(10.0, trip.distanceKm, 0.05);
        assertEquals(600, trip.durationSec, 1);
        assertFalse(trip.fuelEstimated);
        assertTrue("fuel " + trip.fuelL, trip.fuelL > 0.66 && trip.fuelL < 0.72); // driving + a little idling
        assertEquals(60f, trip.avgKmh(), 0.5f);
        assertEquals(trip.fuelL * 1.55, trip.cost(1.55f), 1e-6);
    }

    @Test
    public void tripWithoutAdapterIsEstimated() {
        TripLog log = new TripLog();
        long t = 0;
        for (int i = 0; i < 6000; i++, t += 100) log.update(t, t, 60, Float.NaN, 7f);
        assertTrue(log.finish(7f));
        TripLog.Trip trip = log.trips().get(0);
        assertTrue(trip.fuelEstimated);
        assertEquals(0.7, trip.fuelL, 0.01); // 10 km at 7 L/100 km
    }

    @Test
    public void tinyTripsAreNotLogged() {
        TripLog log = new TripLog();
        for (long t = 0; t < 5000; t += 100) log.update(t, t, 10, Float.NaN, 7f);
        assertFalse(log.finish(7f));
        assertTrue(log.trips().isEmpty());
    }

    @Test
    public void saveAndRestore() {
        TripLog log = new TripLog();
        long t = 0;
        for (int i = 0; i < 3000; i++, t += 100) log.update(t, 1000 + t, 50, 3f, 7f);
        log.finish(7f);
        for (int i = 0; i < 1000; i++, t += 100) log.update(t, 1000 + t, 50, 3f, 7f);
        String saved = log.serialize();
        String active = log.saveActive();
        assertFalse(active.isEmpty());

        TripLog restored = new TripLog();
        restored.load(saved);
        assertEquals(1, restored.trips().size());
        assertEquals(log.trips().get(0).distanceKm, restored.trips().get(0).distanceKm, 0.001);
        // Reopened long after the car was parked: the unfinished trip is closed and logged.
        assertTrue(restored.restoreActive(active, 0, 1000 + t + TripLog.IDLE_END_MS + 1000, 7f));
        assertEquals(2, restored.trips().size());

        String csv = restored.csv(1.5f);
        assertTrue(csv.startsWith("date,start,duration_min,distance_km"));
        assertEquals(3, csv.split("\n").length);
    }
}
