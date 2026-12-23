package com.mediclog.medicationlogger.data

import java.time.LocalDate
import java.time.LocalTime

/** A dose that was missed, taken late or lost; a delayed one keeps the [time] it was taken, if known. */
data class MedicationMiss(
    val id: Long,
    val date: LocalDate,
    val kind: Kind,
    val time: LocalTime? = null,
) {
    /** What went wrong with the dose. */
    enum class Kind { MISSED, DELAYED, LOST }

    /** Pills it changes the weekly lot by: a missed dose's pill stays in it, a lost one takes another from it. */
    val lotChange: Int
        get() = when (kind) {
            Kind.MISSED -> 1
            Kind.DELAYED -> 0
            Kind.LOST -> -1
        }
}
