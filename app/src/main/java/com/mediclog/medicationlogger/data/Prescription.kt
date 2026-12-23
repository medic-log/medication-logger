package com.mediclog.medicationlogger.data

import java.time.LocalDate

/**
 * A prescription of [boxesTotal] boxes, bought one at a time or a repetition of [boxesPerRepetition] at once,
 * with the user's [notes]. [boxesBought] and the bought dates follow from its boxes (`MedicationData` keeps them so).
 */
data class Prescription(
    val id: Long,
    val medication: String,
    val prescribedDate: LocalDate,
    val prescribedBy: String,
    val pharmacy: String,
    val pillsPerBox: Int,
    val boxesPerRepetition: Int,
    val boxesTotal: Int,
    val orderedDate: LocalDate? = null,
    val boughtFirstDate: LocalDate? = null,
    val boughtLastDate: LocalDate? = null,
    val boxesBought: Int = 0,
    val notes: String = "",
) {
    /** Where the prescription is in its life, from nothing bought to everything bought. */
    enum class Status { NOT_STARTED, ORDERED, IN_PROGRESS, FINISHED }

    val status: Status
        get() = when {
            boxesBought == boxesTotal -> Status.FINISHED
            orderedDate != null -> Status.ORDERED
            boxesBought > 0 -> Status.IN_PROGRESS
            else -> Status.NOT_STARTED
        }

    val pillsPerRepetition: Int get() = pillsPerBox * boxesPerRepetition
    val pillsTotal: Int get() = pillsPerBox * boxesTotal
    val boxesLeft: Int get() = boxesTotal - boxesBought

    /** Boxes a repetition buys: a full one, or the boxes left when fewer are. */
    val nextBoxCount: Int get() = minOf(boxesPerRepetition, boxesLeft)
    val isActive: Boolean get() = status != Status.FINISHED
    val canOrder: Boolean get() = boxesLeft > 0 && status != Status.ORDERED
    val canBuy: Boolean get() = boxesLeft > 0
}
