package com.mediclog.medicationlogger.data

import java.time.LocalDate
import java.time.LocalTime

/** One day of the weekly lot's count: its pills at 00:00 and each change after, in order. */
data class LotDay(val date: LocalDate, val startPills: Int, val changes: List<Change> = emptyList()) {
    /** Pills at the end of the day, or now for today. */
    val endPills: Int get() = changes.lastOrNull()?.pillsAfter ?: startPills

    /**
     * A change at [time] (null for a lost dose counted before its day's pill time): a refill's pills, or the day's
     * pill (-1) with its missed (+1 each) and lost (-1 each) doses, and the pills after it, which can be below 0.
     */
    data class Change(
        val time: LocalTime?,
        val refill: Int = 0,
        val pill: Int = 0,
        val missed: Int = 0,
        val lost: Int = 0,
        val pillsAfter: Int,
    )
}
