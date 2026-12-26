package com.lunapear.app

import kotlin.math.ceil

/**
 * Gaps between consecutive controller reports.
 *
 * The controller only reports when something changes, so a long gap means the sticks
 * were still rather than the link being slow. Gaps over [PAUSE_NANOS] are ignored.
 */
class ReportTiming {
    data class Summary(
        val reportsPerSecond: Double,
        val medianMs: Double,
        val p95Ms: Double,
        val gaps: Int,
    )

    private val gaps = ArrayDeque<Long>()
    private var last: Long? = null

    fun add(timestampNanos: Long) {
        val previous = last
        last = timestampNanos
        if (previous == null) return
        val gap = timestampNanos - previous
        if (gap < 0 || gap > PAUSE_NANOS) return
        if (gaps.size == MAX_GAPS) gaps.removeFirst()
        gaps.addLast(gap)
    }

    /** Forgets the last report, so the next one doesn't create a gap across an interruption. */
    fun interrupt() {
        last = null
    }

    fun reset() {
        gaps.clear()
        last = null
    }

    fun summary(): Summary? {
        if (gaps.size < MIN_GAPS) return null
        val sorted = gaps.sorted()
        val total = sorted.sum()
        if (total == 0L) return null
        return Summary(
            reportsPerSecond = sorted.size * 1e9 / total,
            medianMs = percentile(sorted, 0.50) / 1e6,
            p95Ms = percentile(sorted, 0.95) / 1e6,
            gaps = sorted.size,
        )
    }

    private fun percentile(sorted: List<Long>, fraction: Double): Long =
        sorted[(ceil(sorted.size * fraction).toInt() - 1).coerceAtLeast(0)]

    companion object {
        const val PAUSE_NANOS = 100_000_000L
        const val MIN_GAPS = 100
        const val MAX_GAPS = 5_000
    }
}
