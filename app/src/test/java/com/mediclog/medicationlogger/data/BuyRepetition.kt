package com.mediclog.medicationlogger.data

import java.time.LocalDate
import java.time.YearMonth

/** Buys the prescription's next repetition of boxes, as its card's Buy N button does. */
fun MedicationData.buyRepetition(
    prescriptionId: Long,
    today: LocalDate,
    expiryDates: List<YearMonth> = emptyList(),
): MedicationData = buyBoxes(prescriptionId, nextBoxCount(prescriptions, prescriptionId), today, expiryDates)

/** Buys the prescription's next repetition of boxes, as its card's Buy N button does. */
fun MedicationRepository.buyRepetition(prescriptionId: Long, expiryDates: List<YearMonth> = emptyList()) =
    buyBoxes(prescriptionId, nextBoxCount(data.value.prescriptions, prescriptionId), expiryDates)

private fun nextBoxCount(prescriptions: List<Prescription>, prescriptionId: Long): Int =
    prescriptions.find { it.id == prescriptionId }?.nextBoxCount ?: 0
