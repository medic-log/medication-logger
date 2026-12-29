package com.mediclog.medicationlogger.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Pills in a full weekly refill. */
const val PILLS_PER_WEEK = 7

/**
 * Everything the app stores, with the actions that change it. Lists are in creation order.
 * An action that isn't allowed in the current state returns the data unchanged.
 */
data class MedicationData(
    val prescriptions: List<Prescription> = emptyList(),
    val boxes: List<Box> = emptyList(),
    val refills: List<Refill> = emptyList(),
    val misses: List<MedicationMiss> = emptyList(),
    val reminderSettings: ReminderSettings = ReminderSettings(),
    val isTutorialDone: Boolean = false,
    val dateStyle: DateStyle = DateStyle.YEAR_MONTH_DAY,
) {
    /** Pills in the weekly lot at [now], as [lotDays] counts them. */
    fun lotPills(now: LocalDateTime): Int = lotDays(now).lastOrNull()?.endPills ?: 0

    /**
     * Pill times the weekly lot covers from [now]: its pills, none when it's below 0, and a missed dose logged for a
     * pill time still to come, which won't take one. 0 before the first refill.
     */
    fun lotDoses(now: LocalDateTime): Int {
        if (refills.isEmpty()) return 0
        val pillTime = reminderSettings.pillTime
        val missedAhead = misses.count {
            it.kind == MedicationMiss.Kind.MISSED && it.date.atTime(pillTime).isAfter(now)
        }
        return lotPills(now).coerceAtLeast(0) + missedAhead
    }

    /**
     * The weekly lot's count day by day, from the first refill's day, which starts at 0, to [now]'s. Refills add their
     * pills when made; each day's pill time takes one, a missed dose gives it back and a lost one takes another, while
     * a delayed one changes nothing. Doses have no time, so they count at their day's pill time, except a lost one
     * logged before it has come, which counts at once. The count starts at the first refill, so a pill time before it
     * takes nothing, and it can go below 0, as when pills come from outside the lot.
     */
    fun lotDays(now: LocalDateTime): List<LotDay> {
        val firstRefill = refills.minOfOrNull { it.date.atTime(it.time) } ?: return emptyList()
        val pillTime = reminderSettings.pillTime
        val refillsByDay = refills.filterNot { it.date.atTime(it.time).isAfter(now) }.groupBy { it.date }
        val missesByDay = misses.groupBy { it.date }
        val days = mutableListOf<LotDay>()
        var pills = 0
        var day = firstRefill.toLocalDate()
        while (day <= now.toLocalDate()) {
            val startPills = pills
            val changes = mutableListOf<LotDay.Change>()
            fun change(time: LocalTime?, refill: Int = 0, pill: Int = 0, missed: Int = 0, lost: Int = 0) {
                pills += refill + pill + missed + lost
                changes += LotDay.Change(time, refill, pill, missed, lost, pills)
            }
            val (beforePill, afterPill) = refillsByDay[day].orEmpty()
                .sortedBy { it.time }
                .partition { it.time < pillTime }
            val doses = missesByDay[day].orEmpty()
            val missed = doses.count { it.kind == MedicationMiss.Kind.MISSED }
            val lost = -doses.count { it.kind == MedicationMiss.Kind.LOST }
            beforePill.forEach { change(it.time, refill = it.amount) }
            val pillAt = day.atTime(pillTime)
            if (pillAt.isAfter(firstRefill) && !pillAt.isAfter(now)) {
                change(pillTime, pill = -1, missed = missed, lost = lost)
            } else if (lost != 0) {
                change(null, lost = lost)
            }
            afterPill.forEach { change(it.time, refill = it.amount) }
            days += LotDay(day, startPills, changes)
            day = day.plusDays(1)
        }
        return days
    }

    /**
     * Pills the weekly lot is short of lasting until the next weekly refill; 0 when it lasts,
     * before the first refill, as there's nothing to make up yet, or when it's short of a whole week,
     * as that takes a weekly refill, not a partial one.
     */
    fun pendingRefillAmount(now: LocalDateTime): Int {
        if (refills.isEmpty()) return 0
        val nextRefill = ReminderCalculator.nextRefill(reminderSettings, now)
        val doses = pillTimesBetween(now, nextRefill, reminderSettings.pillTime)
        val missing = (doses - lotDoses(now)).coerceAtLeast(0)
        return if (missing < PILLS_PER_WEEK) missing else 0
    }

    /** The number the next box bought with a prescription gets: one after its highest, so none repeats. */
    fun nextBoxNumber(prescriptionId: Long): Int =
        (boxes.filter { it.prescriptionId == prescriptionId }.maxOfOrNull { it.boxNumber } ?: 0) + 1

    fun addPrescription(draft: PrescriptionDraft, today: LocalDate): MedicationData = copy(
        prescriptions = prescriptions + Prescription(
            id = (prescriptions.maxOfOrNull { it.id } ?: 0) + 1,
            medication = draft.medication,
            prescribedDate = today,
            prescribedBy = draft.prescribedBy,
            pharmacy = draft.pharmacy,
            pillsPerBox = draft.pillsPerBox,
            boxesPerRepetition = draft.boxesPerRepetition,
            boxesTotal = draft.boxesTotal,
        ),
    )

    fun orderBoxes(prescriptionId: Long, today: LocalDate): MedicationData {
        val prescription = prescriptions.find { it.id == prescriptionId } ?: return this
        if (!prescription.canOrder) return this
        return withPrescription(prescription.copy(orderedDate = today))
    }

    /** Buys [count] of the boxes left, each with its date from [expiryDates], which ends any order. */
    fun buyBoxes(
        prescriptionId: Long,
        count: Int,
        today: LocalDate,
        expiryDates: List<YearMonth> = emptyList(),
    ): MedicationData {
        val prescription = prescriptions.find { it.id == prescriptionId } ?: return this
        if (count !in 1..prescription.boxesLeft) return this
        val firstBoxId = (boxes.maxOfOrNull { it.id } ?: 0) + 1
        val firstBoxNumber = nextBoxNumber(prescription.id)
        val newBoxes = List(count) { index ->
            Box(
                id = firstBoxId + index,
                prescriptionId = prescription.id,
                boxNumber = firstBoxNumber + index,
                boughtDate = today,
                pillsLeft = prescription.pillsPerBox,
                pillsTotal = prescription.pillsPerBox,
                expiryDate = expiryDates.getOrNull(index),
            )
        }
        return copy(boxes = boxes + newBoxes).withPrescription(prescription.copy(orderedDate = null))
            .withPrescriptionTotals()
    }

    fun refillWeekly(boxId: Long, now: LocalDateTime): MedicationData {
        val box = boxes.find { it.id == boxId } ?: return this
        return refill(box, wanted = PILLS_PER_WEEK, now = now)
    }

    fun refillPartial(boxId: Long, now: LocalDateTime): MedicationData {
        val box = boxes.find { it.id == boxId } ?: return this
        return refill(box, wanted = pendingRefillAmount(now), now = now)
    }

    fun saveAsExtra(boxId: Long): MedicationData {
        val box = boxes.find { it.id == boxId } ?: return this
        return if (box.canSaveAsExtra) withBox(box.copy(isExtra = true)) else this
    }

    fun backToInventory(boxId: Long): MedicationData {
        val box = boxes.find { it.id == boxId } ?: return this
        return withBox(box.copy(isExtra = false))
    }

    /**
     * Logs a dose dated today, a delayed one taken at [time]. A missed one leaves its pill in the weekly lot, once
     * there's been a refill, and a lost one takes another from it.
     */
    fun logMiss(kind: MedicationMiss.Kind, now: LocalDateTime, time: LocalTime? = null): MedicationData = copy(
        misses = misses + MedicationMiss(
            id = (misses.maxOfOrNull { it.id } ?: 0) + 1,
            date = now.toLocalDate(),
            kind = kind,
            time = time.takeIf { kind == MedicationMiss.Kind.DELAYED },
        ),
    )

    /**
     * Replaces a prescription's fields, except what follows from its boxes, which stay as they are.
     * It needs at least as many boxes in total as it has.
     */
    fun editPrescription(updated: Prescription): MedicationData {
        val isValid = prescriptions.any { it.id == updated.id } &&
            updated.medication.isNotBlank() &&
            updated.prescribedBy.isNotBlank() &&
            updated.pharmacy.isNotBlank() &&
            updated.pillsPerBox > 0 &&
            updated.boxesPerRepetition > 0 &&
            updated.boxesTotal >= maxOf(1, boxes.count { it.prescriptionId == updated.id })
        if (!isValid) return this
        return withPrescription(updated.copy(notes = updated.notes.trim())).withPrescriptionTotals()
    }

    /**
     * Deletes a prescription with its boxes and their refills, or with [keepBoxes] only the prescription.
     * Whatever stays loses its link, as ids get reused and it would otherwise link to a later record.
     */
    fun deletePrescription(prescriptionId: Long, keepBoxes: Boolean = false): MedicationData {
        val deletedBoxIds = if (keepBoxes) {
            emptySet()
        } else {
            boxes.filter { it.prescriptionId == prescriptionId }.map { it.id }.toSet()
        }
        return copy(
            prescriptions = prescriptions.filterNot { it.id == prescriptionId },
            boxes = boxes
                .filterNot { it.id in deletedBoxIds }
                .map { if (it.prescriptionId == prescriptionId) it.copy(prescriptionId = null) else it },
            refills = refills
                .filterNot { it.boxId in deletedBoxIds }
                .map { if (it.prescriptionId == prescriptionId) it.copy(prescriptionId = null) else it },
        )
    }

    /** Replaces a box's fields. An empty box can't stay saved as extra. */
    fun editBox(updated: Box): MedicationData {
        val isValid = boxes.any { it.id == updated.id } &&
            updated.boxNumber > 0 &&
            updated.pillsTotal > 0 &&
            updated.pillsLeft in 0..updated.pillsTotal
        if (!isValid) return this
        return withBox(updated.copy(isExtra = updated.isExtra && updated.pillsLeft > 0, notes = updated.notes.trim()))
            .withPrescriptionTotals()
    }

    /** Deletes a box with its refills, or with [keepRefills] only the box, and the refills lose their link to it. */
    fun deleteBox(boxId: Long, keepRefills: Boolean = false): MedicationData = copy(
        boxes = boxes.filterNot { it.id == boxId },
        refills = if (keepRefills) {
            refills.map { if (it.boxId == boxId) it.copy(boxId = null) else it }
        } else {
            refills.filterNot { it.boxId == boxId }
        },
    ).withPrescriptionTotals()

    /**
     * Replaces a refill's date, amount and notes; what's left after it follows from them.
     * A change in amount moves pills to or from its box, which can't give more than it has.
     */
    fun editRefill(updated: Refill): MedicationData {
        val refill = refills.find { it.id == updated.id } ?: return this
        val extraPills = updated.amount - refill.amount
        val box = boxes.find { it.id == refill.boxId }
        val isValid = updated.amount >= 1 && (box == null || extraPills <= box.pillsLeft)
        if (!isValid) return this
        val edited = refill.copy(date = updated.date, time = updated.time, amount = updated.amount, notes = updated.notes.trim())
        return copy(refills = refills.map { if (it.id == refill.id) edited else it })
            .takingPills(refill.boxId, extraPills)
    }

    /** Deletes a refill, and its pills go back to its box. */
    fun deleteRefill(refillId: Long): MedicationData {
        val refill = refills.find { it.id == refillId } ?: return this
        return copy(refills = refills - refill).takingPills(refill.boxId, -refill.amount)
    }

    fun editMiss(updated: MedicationMiss): MedicationData =
        copy(misses = misses.map { if (it.id == updated.id) updated else it })

    fun deleteMiss(missId: Long): MedicationData = copy(misses = misses.filterNot { it.id == missId })

    /** Marks the tutorial as seen, so it no longer opens on its own. */
    fun finishTutorial(): MedicationData = copy(isTutorialDone = true)

    /**
     * Takes [pills] more from a box (gives them back when negative), keeping any hand correction of its pills left.
     * Its refills' pills left are then counted back from the box: the last one's are the box's, and each earlier
     * one's are the next one's plus that one's amount. By date, time, then id, as an edit can reorder them.
     */
    private fun takingPills(boxId: Long?, pills: Int): MedicationData {
        val box = boxes.find { it.id == boxId } ?: return this
        val pillsLeft = (box.pillsLeft - pills).coerceIn(0, box.pillsTotal)
        var remaining = pillsLeft
        val remainingById = refills.filter { it.boxId == box.id }
            .sortedWith(compareByDescending<Refill> { it.date }.thenByDescending { it.time }.thenByDescending { it.id })
            .associate { refill -> refill.id to remaining.also { remaining += refill.amount } }
        // Full again means not started again, so its next first refill opens it anew
        val openDate = box.openDate.takeIf { pillsLeft < box.pillsTotal }
        return copy(
            refills = refills.map { refill ->
                remainingById[refill.id]?.let { refill.copy(amountRemaining = it) } ?: refill
            },
        ).withBox(box.copy(pillsLeft = pillsLeft, openDate = openDate))
    }

    /**
     * Sets what follows from each prescription's boxes: how many it has and their first and last bought dates.
     * A prescription with every box bought has nothing left on order.
     */
    fun withPrescriptionTotals(): MedicationData {
        val boxesByPrescription = boxes.groupBy { it.prescriptionId }
        return copy(
            prescriptions = prescriptions.map { prescription ->
                val bought = boxesByPrescription[prescription.id].orEmpty()
                val totals = prescription.copy(
                    boxesBought = bought.size,
                    boughtFirstDate = bought.minOfOrNull { it.boughtDate },
                    boughtLastDate = bought.maxOfOrNull { it.boughtDate },
                )
                totals.copy(orderedDate = totals.orderedDate.takeUnless { totals.boxesLeft <= 0 })
            },
        )
    }

    private fun refill(box: Box, wanted: Int, now: LocalDateTime): MedicationData {
        val today = now.toLocalDate()
        val amount = minOf(wanted, box.pillsLeft)
        if (!box.canRefill || amount == 0) return this
        val pillsLeft = box.pillsLeft - amount
        val refill = Refill(
            id = (refills.maxOfOrNull { it.id } ?: 0) + 1,
            boxId = box.id,
            prescriptionId = box.prescriptionId,
            date = today,
            time = now.toLocalTime().truncatedTo(ChronoUnit.MINUTES),
            amount = amount,
            amountRemaining = pillsLeft,
        )
        val openDate = box.openDate ?: today.takeIf { box.pillsLeft == box.pillsTotal }
        return copy(refills = refills + refill).withBox(box.copy(pillsLeft = pillsLeft, openDate = openDate))
    }

    private fun withPrescription(updated: Prescription) =
        copy(prescriptions = prescriptions.map { if (it.id == updated.id) updated else it })

    private fun withBox(updated: Box) = copy(boxes = boxes.map { if (it.id == updated.id) updated else it })
}

/** How many times [pillTime] comes after [from] and by [to]. */
private fun pillTimesBetween(from: LocalDateTime, to: LocalDateTime, pillTime: LocalTime): Int {
    val first = from.toLocalDate().atTime(pillTime).let { if (it.isAfter(from)) it else it.plusDays(1) }
    val last = to.toLocalDate().atTime(pillTime).let { if (it.isAfter(to)) it.minusDays(1) else it }
    return if (last.isBefore(first)) 0 else ChronoUnit.DAYS.between(first, last).toInt() + 1
}
