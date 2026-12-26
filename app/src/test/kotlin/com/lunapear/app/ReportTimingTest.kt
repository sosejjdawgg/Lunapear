package com.lunapear.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportTimingTest {
    private val ms = 1_000_000L

    @Test
    fun `needs enough reports before summarising`() {
        val timing = ReportTiming()
        repeat(ReportTiming.MIN_GAPS) { timing.add(it * 10 * ms) }
        assertNull(timing.summary())
        timing.add(ReportTiming.MIN_GAPS * 10 * ms)
        assertEquals(ReportTiming.MIN_GAPS, timing.summary()?.gaps)
    }

    @Test
    fun `steady reports give their own rate`() {
        val timing = ReportTiming()
        repeat(201) { timing.add(it * 10 * ms) }
        val summary = timing.summary()!!
        assertEquals(100.0, summary.reportsPerSecond, 0.001)
        assertEquals(10.0, summary.medianMs, 0.001)
        assertEquals(10.0, summary.p95Ms, 0.001)
    }

    @Test
    fun `slow tail shows in p95 but not the median`() {
        val timing = ReportTiming()
        var now = 0L
        timing.add(now)
        repeat(200) {
            now += if (it % 10 == 0) 40 * ms else 10 * ms
            timing.add(now)
        }
        val summary = timing.summary()!!
        assertEquals(10.0, summary.medianMs, 0.001)
        assertEquals(40.0, summary.p95Ms, 0.001)
    }

    @Test
    fun `pauses and interruptions are not counted`() {
        val timing = ReportTiming()
        repeat(101) { timing.add(it * 10 * ms) }
        timing.add(5_000 * ms)
        timing.interrupt()
        timing.add(5_050 * ms)
        assertEquals(100, timing.summary()?.gaps)
    }
}
