package com.mediclog.medicationlogger.data

import java.time.LocalDate
import java.time.LocalTime

/**
 * Pills moved from a box for the week's doses on [date] at [time], with the user's [notes];
 * a link is null once what it points to is deleted.
 */
data class Refill(
    val id: Long,
    val boxId: Long?,
    val prescriptionId: Long?,
    val date: LocalDate,
    val time: LocalTime,
    val amount: Int,
    val amountRemaining: Int,
    val notes: String = "",
) {
    /** Less than a full week's pills, as when a box runs out or a refill tops the week up. */
    val isPartial: Boolean get() = amount < PILLS_PER_WEEK
}
