package com.webneneh.app

import org.junit.Assert.*
import org.junit.Test

class LiveTest {
    @Test fun failingSourceBacksOffThenRecovers() {
        val s = Schedule(60_000)
        assertTrue(s.isDue(0))
        s.failed(0)
        assertFalse(s.isDue(19_999)); assertTrue(s.isDue(20_000))
        repeat(20) { s.failed(0) }
        assertTrue(s.isDue(Schedule.MAX_RETRY_MS))
        s.succeeded(0)
        assertFalse(s.isDue(59_999)); assertTrue(s.isDue(60_000))
    }

    @Test fun hurryNeverHammersASource() {
        val s = Schedule(60_000)
        s.succeeded(1_000_000)
        s.hurry(1_005_000)
        assertFalse(s.isDue(1_005_000)); assertTrue(s.isDue(1_015_000))
    }

    @Test fun keepsOldRecordsButDropsOldNews() {
        val now = 1_800_000_000_000L
        fun i(t: String, topic: Set<Topic>) = Item(t, "https://a.test", "S", now - 30L * 24 * 3600_000, "en", topic)
        val m = listOf(i("old news", emptySet()), i("old record", setOf(Topic.RECORD)), i("today", emptySet()).copy(time = now))
            .associateByTo(LinkedHashMap()) { it.key }
        Retention.trim(m, now)
        assertEquals(setOf("old record", "today"), m.keys)
    }
}
