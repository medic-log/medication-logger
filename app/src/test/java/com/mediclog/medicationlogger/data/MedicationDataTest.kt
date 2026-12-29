package com.mediclog.medicationlogger.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

class MedicationDataTest {
    private val day1 = LocalDate.of(2026, 1, 5)
    private val day2 = LocalDate.of(2026, 2, 5)

    // An hour after the default Sunday refill reminder, so a full week of doses is ahead
    private fun sunday(week: Int) = LocalDate.of(2026, 1, 4).plusWeeks(week.toLong()).atTime(21, 0)

    private fun draft(pillsPerBox: Int = 30, boxesPerRepetition: Int = 3, boxesTotal: Int = 6) =
        PrescriptionDraft("Test medication", "Dr Test", "Test Pharmacy", pillsPerBox, boxesPerRepetition, boxesTotal)

    private val prescribed = MedicationData().addPrescription(draft(), day1)

    @Test
    fun `new prescription is dated today, not started, with computed totals`() {
        val prescription = prescribed.prescriptions.single()

        assertEquals(day1, prescription.prescribedDate)
        assertEquals(Prescription.Status.NOT_STARTED, prescription.status)
        assertEquals(90, prescription.pillsPerRepetition)
        assertEquals(6, prescription.boxesTotal)
        assertEquals(180, prescription.pillsTotal)
    }

    @Test
    fun `ordering sets the status without buying anything`() {
        val ordered = prescribed.orderBoxes(1, day1)

        val prescription = ordered.prescriptions.single()
        assertEquals(Prescription.Status.ORDERED, prescription.status)
        assertEquals(day1, prescription.orderedDate)
        assertEquals(0, prescription.boxesBought)
        assertTrue(ordered.boxes.isEmpty())
    }

    @Test
    fun `buying numbers boxes across repetitions and links them`() {
        val first = prescribed.buyRepetition(1, day1)
        assertEquals(listOf(1, 2, 3), first.boxes.map { it.boxNumber })

        val second = first.buyRepetition(1, day2)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), second.boxes.map { it.boxNumber })
        assertTrue(second.boxes.all { it.prescriptionId == 1L })
        assertEquals(30, second.boxes.last().pillsLeft)
        assertEquals(day2, second.boxes[3].boughtDate)
    }

    @Test
    fun `buying one box numbers it after the boxes bought`() {
        val data = prescribed.buyRepetition(1, day1).buyBoxes(1, 1, day2, listOf(YearMonth.of(2030, 1)))

        assertEquals(listOf(1, 2, 3, 4), data.boxes.map { it.boxNumber })
        assertEquals(YearMonth.of(2030, 1), data.boxes.last().expiryDate)
        assertEquals(4, data.prescriptions.single().boxesBought)
    }

    @Test
    fun `a repetition with fewer boxes left buys only those`() {
        val data = prescribed.buyRepetition(1, day1).buyBoxes(1, 1, day1)

        assertEquals(2, data.prescriptions.single().nextBoxCount)
        val finished = data.buyRepetition(1, day2)
        assertEquals(6, finished.boxes.size)
        assertEquals(Prescription.Status.FINISHED, finished.prescriptions.single().status)
    }

    @Test
    fun `buying one box ends the order`() {
        val prescription = prescribed.orderBoxes(1, day1).buyBoxes(1, 1, day2).prescriptions.single()

        assertNull(prescription.orderedDate)
        assertEquals(Prescription.Status.IN_PROGRESS, prescription.status)
    }

    @Test
    fun `buying no boxes or more than are left changes nothing`() {
        assertEquals(prescribed, prescribed.buyBoxes(1, 0, day1))
        assertEquals(prescribed, prescribed.buyBoxes(1, 7, day1))
    }

    @Test
    fun `buying updates dates, boxes bought and status until finished`() {
        val first = prescribed.orderBoxes(1, day1).buyRepetition(1, day1)
        with(first.prescriptions.single()) {
            assertEquals(Prescription.Status.IN_PROGRESS, status)
            assertEquals(3, boxesBought)
            assertEquals(day1, boughtFirstDate)
            assertEquals(day1, boughtLastDate)
            assertNull(orderedDate)
        }

        val second = first.buyRepetition(1, day2)
        with(second.prescriptions.single()) {
            assertEquals(Prescription.Status.FINISHED, status)
            assertEquals(6, boxesBought)
            assertEquals(day1, boughtFirstDate)
            assertEquals(day2, boughtLastDate)
            assertFalse(isActive)
        }
    }

    @Test
    fun `a finished prescription can't be ordered or bought again`() {
        val finished = prescribed.buyRepetition(1, day1).buyRepetition(1, day1)

        assertEquals(finished, finished.buyBoxes(1, 1, day2))
        assertEquals(finished, finished.orderBoxes(1, day2))
    }

    @Test
    fun `refills follow the example in the concept`() {
        var data = MedicationData()
            .addPrescription(draft(pillsPerBox = 25, boxesPerRepetition = 1, boxesTotal = 1), day1)
            .addPrescription(draft(pillsPerBox = 30, boxesPerRepetition = 1, boxesTotal = 1), day1)
            .buyRepetition(1, day1)
            .buyRepetition(2, day1)

        repeat(4) { data = data.refillWeekly(1, sunday(it)) }
        assertEquals(3, data.pendingRefillAmount(sunday(3)))
        data = data.refillPartial(2, sunday(3))
        assertEquals(0, data.pendingRefillAmount(sunday(3)))
        data = data.refillWeekly(2, sunday(4))

        assertEquals(
            listOf(
                Triple(7, 18, false),
                Triple(7, 11, false),
                Triple(7, 4, false),
                Triple(4, 0, true),
                Triple(3, 27, true),
                Triple(7, 20, false),
            ),
            data.refills.map { Triple(it.amount, it.amountRemaining, it.isPartial) },
        )
        assertEquals(listOf(1L, 1L, 1L, 1L, 2L, 2L), data.refills.map { it.boxId })
        assertEquals(listOf(1L, 1L, 1L, 1L, 2L, 2L), data.refills.map { it.prescriptionId })
        assertEquals(sunday(4).toLocalDate(), data.refills.last().date)
        assertEquals(List(6) { LocalTime.of(21, 0) }, data.refills.map { it.time })
    }

    @Test
    fun `a partial refill from a nearly empty box leaves the rest pending`() {
        var data = MedicationData()
            .addPrescription(draft(pillsPerBox = 4, boxesPerRepetition = 2, boxesTotal = 4), day1)
            .buyRepetition(1, day1)
            .buyRepetition(1, day1)
        data = data.refillWeekly(1, sunday(0)).refillPartial(2, sunday(0))
        assertEquals(0, data.pendingRefillAmount(sunday(0)))

        // Box 2 has only one pill left, and box 3 four
        data = data.refillWeekly(2, sunday(1)).refillPartial(3, sunday(1))
        assertEquals(2, data.pendingRefillAmount(sunday(1)))
        data = data.refillPartial(4, sunday(1))
        assertEquals(0, data.pendingRefillAmount(sunday(1)))
        assertEquals(2, data.refills.last().amount)
    }

    @Test
    fun `an empty lot at refill time needs a weekly refill, not a partial one`() {
        val data = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))

        assertEquals(0, data.lotPills(sunday(1)))
        assertEquals(0, data.pendingRefillAmount(sunday(1)))
        assertEquals(data, data.refillPartial(1, sunday(1)))
        // Two days later the week is no longer whole, so a partial refill makes up what's left of it
        assertEquals(5, data.pendingRefillAmount(sunday(1).plusDays(2)))
    }

    @Test
    fun `partial refill does nothing when the last refill is complete`() {
        val data = prescribed.buyRepetition(1, day1).refillWeekly(1, day1.atTime(21, 0))

        assertEquals(data, data.refillPartial(1, day1.atTime(21, 0)))
    }

    @Test
    fun `a refill made before its day's pill time gives that pill`() {
        val early = prescribed.buyRepetition(1, day1).refillWeekly(1, day1.atTime(1, 0))
        val late = prescribed.buyRepetition(1, day1).refillWeekly(1, day1.atTime(21, 0))

        assertEquals(6, early.lotPills(day1.atTime(21, 0)))
        assertEquals(7, late.lotPills(day1.atTime(21, 0)))
    }

    @Test
    fun `the weekly lot loses a pill at each pill time and gets one back for a missed dose`() {
        val refilled = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))
        val wednesday = sunday(0).plusDays(3)
        assertEquals(4, refilled.lotPills(wednesday))
        assertEquals(0, refilled.pendingRefillAmount(wednesday))

        val missed = refilled.logMiss(MedicationMiss.Kind.MISSED, wednesday)
        assertEquals(5, missed.lotPills(wednesday))
        assertEquals(4, missed.lotPills(wednesday.plusDays(1)))
        assertEquals(-6, missed.lotPills(sunday(2)))
    }

    @Test
    fun `a lost dose takes another pill from the weekly lot`() {
        val refilled = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))
        val wednesday = sunday(0).plusDays(3)
        val lost = refilled.logMiss(MedicationMiss.Kind.LOST, wednesday)
        assertEquals(3, lost.lotPills(wednesday))
        assertEquals(1, lost.pendingRefillAmount(wednesday))
        assertEquals(0, lost.lotPills(sunday(1).minusDays(1)))
    }

    @Test
    fun `a missed dose keeps an empty lot at 0, and the next pill takes it below`() {
        val refilled = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))
        val monday = sunday(1).plusDays(1)
        val missed = refilled.logMiss(MedicationMiss.Kind.MISSED, monday)

        assertEquals(0, missed.lotPills(monday))
        assertEquals(-1, missed.lotPills(monday.plusDays(1)))
    }

    @Test
    fun `a missed dose counts at its day's pill time`() {
        val refilled = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))
        val wednesdayMorning = sunday(0).plusDays(3).withHour(7)
        val missed = refilled.logMiss(MedicationMiss.Kind.MISSED, wednesdayMorning)

        assertEquals(5, missed.lotPills(wednesdayMorning))
        assertEquals(5, missed.lotPills(wednesdayMorning.withHour(9)))
    }

    @Test
    fun `the lot's days start at 0 on the first refill's day, whose earlier pill time takes nothing`() {
        val refilled = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))
        val monday = sunday(0).plusDays(1)
        val days = refilled.logMiss(MedicationMiss.Kind.LOST, monday).lotDays(monday)

        assertEquals(listOf(0, 7), days.map { it.startPills })
        assertEquals(listOf(LotDay.Change(LocalTime.of(21, 0), refill = 7, pillsAfter = 7)), days[0].changes)
        assertEquals(listOf(LotDay.Change(LocalTime.of(8, 0), pill = -1, lost = -1, pillsAfter = 5)), days[1].changes)
    }

    @Test
    fun `a lost dose logged before the pill time counts at once`() {
        val refilled = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))
        val mondayMorning = sunday(0).plusDays(1).withHour(7)
        val days = refilled.logMiss(MedicationMiss.Kind.LOST, mondayMorning).lotDays(mondayMorning)

        assertEquals(listOf(LotDay.Change(null, lost = -1, pillsAfter = 6)), days.last().changes)
    }

    @Test
    fun `a partial refill tops up the lot as counted now, after a missed dose`() {
        var data = MedicationData()
            .addPrescription(draft(pillsPerBox = 5, boxesPerRepetition = 2, boxesTotal = 2), day1)
            .buyRepetition(1, day1)
            .refillWeekly(1, sunday(0))
            .logMiss(MedicationMiss.Kind.MISSED, sunday(0).plusDays(1))
        assertEquals(1, data.pendingRefillAmount(sunday(0).plusDays(1)))

        data = data.refillPartial(2, sunday(0).plusDays(1))
        assertEquals(1, data.refills.last().amount)
    }

    @Test
    fun `editing or deleting a refill or miss changes the lot`() {
        val data = prescribed.buyRepetition(1, day1)
            .refillWeekly(1, sunday(0))
            .refillWeekly(1, sunday(1))
            .logMiss(MedicationMiss.Kind.MISSED, sunday(1))

        assertEquals(7, data.deleteMiss(1).lotPills(sunday(1)))
        assertEquals(1, data.deleteRefill(2).lotPills(sunday(1)))
        val delayed = data.editMiss(data.misses.single().copy(kind = MedicationMiss.Kind.DELAYED))
        assertEquals(7, delayed.lotPills(sunday(1)))
    }

    @Test
    fun `the weekly lot is 0 without refills`() {
        val bought = prescribed.buyRepetition(1, day1)
        assertEquals(0, bought.logMiss(MedicationMiss.Kind.MISSED, sunday(0)).lotPills(sunday(0)))

        val emptied = bought.refillWeekly(1, sunday(0)).refillWeekly(1, sunday(1)).deleteRefill(2).deleteRefill(1)
        assertEquals(0, emptied.lotPills(sunday(1)))
        assertEquals(7, emptied.refillWeekly(1, sunday(1)).lotPills(sunday(1)))
    }

    @Test
    fun `an older refill's pills are used up by now`() {
        val data = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0)).refillWeekly(1, sunday(1))

        assertEquals(7, data.deleteRefill(1).lotPills(sunday(1)))
    }

    @Test
    fun `an empty box can't be refilled`() {
        var data = MedicationData()
            .addPrescription(draft(pillsPerBox = 7, boxesPerRepetition = 1, boxesTotal = 1), day1)
            .buyRepetition(1, day1)
            .refillWeekly(1, day1.atTime(21, 0))

        assertEquals(Box.Status.FINISHED, data.boxes.single().status)
        data = data.refillWeekly(1, day1.atTime(21, 0))
        assertEquals(1, data.refills.size)
    }

    @Test
    fun `box status follows pills left`() {
        val bought = prescribed.buyRepetition(1, day1)
        assertEquals(Box.Status.NOT_STARTED, bought.boxes.first().status)

        val refilled = bought.refillWeekly(1, day1.atTime(21, 0))
        assertEquals(Box.Status.IN_PROGRESS, refilled.boxes.first().status)
        assertEquals(23, refilled.boxes.first().pillsLeft)
    }

    @Test
    fun `saving as extra disables refills and undoing restores the status`() {
        val started = prescribed.buyRepetition(1, day1).refillWeekly(1, day1.atTime(21, 0))

        val extra = started.saveAsExtra(1).saveAsExtra(2)
        assertEquals(Box.Status.EXTRA, extra.boxes[0].status)
        assertEquals(extra, extra.refillWeekly(1, day1.atTime(21, 0)))

        val restored = extra.backToInventory(1).backToInventory(2)
        assertEquals(Box.Status.IN_PROGRESS, restored.boxes[0].status)
        assertEquals(Box.Status.NOT_STARTED, restored.boxes[1].status)
    }

    @Test
    fun `an empty box can't be saved as extra`() {
        val data = MedicationData()
            .addPrescription(draft(pillsPerBox = 7, boxesPerRepetition = 1, boxesTotal = 1), day1)
            .buyRepetition(1, day1)
            .refillWeekly(1, day1.atTime(21, 0))

        assertEquals(data, data.saveAsExtra(1))
    }

    @Test
    fun `misses are logged with their date and kind`() {
        val data = MedicationData()
            .logMiss(MedicationMiss.Kind.MISSED, day1.atTime(21, 0))
            .logMiss(MedicationMiss.Kind.DELAYED, day2.atTime(21, 0))

        assertEquals(
            listOf(MedicationMiss(1, day1, MedicationMiss.Kind.MISSED), MedicationMiss(2, day2, MedicationMiss.Kind.DELAYED)),
            data.misses,
        )
    }

    private val refilled = MedicationData()
        .addPrescription(draft(), day1)
        .buyRepetition(1, day1)
        .refillWeekly(1, day1.atTime(21, 0))
        .refillWeekly(1, day2.atTime(21, 0))

    @Test
    fun `editing a prescription replaces its fields and works out its status`() {
        val prescription = prescribed.prescriptions.single()

        val edited = prescribed
            .editPrescription(prescription.copy(prescribedBy = "Dr Other", orderedDate = day2))
            .prescriptions
            .single()

        assertEquals("Dr Other", edited.prescribedBy)
        assertEquals(Prescription.Status.ORDERED, edited.status)
    }

    @Test
    fun `a prescription edited down to the boxes it has is finished and no longer ordered`() {
        val data = prescribed.buyBoxes(1, count = 3, today = day1)
        val prescription = data.prescriptions.single()

        val edited = data.editPrescription(prescription.copy(boxesTotal = 3, orderedDate = day2)).prescriptions.single()

        assertEquals(Prescription.Status.FINISHED, edited.status)
        assertEquals(null, edited.orderedDate)
    }

    @Test
    fun `an edit with fewer boxes in total than it has changes nothing`() {
        val data = prescribed.buyBoxes(1, count = 3, today = day1)

        assertEquals(data, data.editPrescription(data.prescriptions.single().copy(boxesTotal = 2)))
    }

    @Test
    fun `an edit can't change what follows from the boxes`() {
        val data = prescribed.buyBoxes(1, count = 3, today = day1)
        val prescription = data.prescriptions.single()

        val edited = data.editPrescription(
            prescription.copy(boxesBought = 5, boughtFirstDate = day2, boughtLastDate = day2, notes = "Edited"),
        ).prescriptions.single()

        assertEquals(prescription.copy(notes = "Edited"), edited)
    }

    @Test
    fun `deleting a box lowers its prescription's boxes bought and dates`() {
        val data = prescribed.buyBoxes(1, count = 1, today = day1).buyBoxes(1, count = 1, today = day2)

        val deleted = data.deleteBox(2).prescriptions.single()

        assertEquals(1, deleted.boxesBought)
        assertEquals(day1, deleted.boughtLastDate)
    }

    @Test
    fun `deleting a prescription's only box starts it again`() {
        val data = prescribed.buyBoxes(1, count = 1, today = day1)

        val deleted = data.deleteBox(1).prescriptions.single()

        assertEquals(Prescription.Status.NOT_STARTED, deleted.status)
        assertNull(deleted.boughtFirstDate)
    }

    @Test
    fun `editing a box's bought date moves its prescription's dates`() {
        val data = prescribed.buyBoxes(1, count = 1, today = day1)

        val edited = data.editBox(data.boxes.single().copy(boughtDate = day2)).prescriptions.single()

        assertEquals(day2, edited.boughtFirstDate)
        assertEquals(day2, edited.boughtLastDate)
    }

    @Test
    fun `boxes bought after one is deleted don't repeat a box number`() {
        val data = prescribed.buyBoxes(1, count = 3, today = day1).deleteBox(1)

        val bought = data.buyBoxes(1, count = 1, today = day2)

        assertEquals(listOf(2, 3, 4), bought.boxes.map { it.boxNumber })
    }

    @Test
    fun `deleting a prescription deletes its boxes and refills only`() {
        val data = refilled
            .addPrescription(draft(), day1)
            .buyRepetition(2, day1)
            .refillWeekly(refilled.boxes.size + 1L, day2.atTime(21, 0))

        val deleted = data.deletePrescription(1)

        assertEquals(listOf(2L), deleted.prescriptions.map { it.id })
        assertTrue(deleted.boxes.all { it.prescriptionId == 2L })
        assertTrue(deleted.refills.all { it.prescriptionId == 2L } && deleted.refills.isNotEmpty())
    }

    @Test
    fun `deleting only a prescription keeps its boxes and refills, without links to it`() {
        val deleted = refilled.deletePrescription(1, keepBoxes = true)

        assertTrue(deleted.prescriptions.isEmpty())
        assertEquals(refilled.boxes.size, deleted.boxes.size)
        assertTrue(deleted.boxes.all { it.prescriptionId == null })
        assertEquals(refilled.refills.map { it.boxId }, deleted.refills.map { it.boxId })
        assertTrue(deleted.refills.all { it.prescriptionId == null })
    }

    @Test
    fun `a new prescription doesn't take over the boxes of a deleted one with the same id`() {
        val data = refilled.deletePrescription(1, keepBoxes = true).addPrescription(draft(), day2)

        assertEquals(1L, data.prescriptions.single().id)
        assertTrue(data.boxes.none { it.prescriptionId == 1L })
    }

    @Test
    fun `deleting a prescription keeps refills whose box was kept when it was deleted`() {
        val data = refilled.deleteBox(1, keepRefills = true).deletePrescription(1)

        assertEquals(refilled.refills.size, data.refills.size)
        assertTrue(data.refills.all { it.boxId == null && it.prescriptionId == null })
    }

    @Test
    fun `buying gives each box its expiry date`() {
        val dates = listOf(YearMonth.of(2030, 1), YearMonth.of(2030, 1), YearMonth.of(2031, 6))

        val boxes = prescribed.buyRepetition(1, day1, dates).boxes

        assertEquals(dates, boxes.map { it.expiryDate })
    }

    @Test
    fun `a box's first refill sets its open date, and later ones keep it`() {
        val bought = prescribed.buyRepetition(1, day1)
        assertEquals(null, bought.boxes.first().openDate)

        val opened = bought.refillWeekly(1, day1.atTime(21, 0)).refillWeekly(1, day2.atTime(21, 0))

        assertEquals(day1, opened.boxes.first().openDate)
    }

    @Test
    fun `deleting the only refill makes the box not opened again`() {
        val opened = prescribed.buyRepetition(1, day1).refillWeekly(1, day1.atTime(21, 0))

        val deleted = opened.deleteRefill(opened.refills.single().id)

        assertEquals(null, deleted.boxes.first().openDate)
    }

    @Test
    fun `a box already under way without an open date doesn't get one from a later refill`() {
        val bought = prescribed.buyRepetition(1, day1)
        val underWay = bought.editBox(bought.boxes.first().copy(pillsLeft = 20))

        assertEquals(null, underWay.refillWeekly(1, day2.atTime(21, 0)).boxes.first().openDate)
    }

    @Test
    fun `editing a box replaces its fields, and more pills left than in total changes nothing`() {
        val box = refilled.boxes.first()

        assertEquals(5, refilled.editBox(box.copy(pillsLeft = 5)).boxes.first().pillsLeft)
        assertEquals(refilled, refilled.editBox(box.copy(pillsLeft = box.pillsTotal + 1)))
    }

    @Test
    fun `an extra box edited down to empty is no longer extra`() {
        val data = refilled.saveAsExtra(1)

        val edited = data.editBox(data.boxes.first().copy(pillsLeft = 0)).boxes.first()

        assertEquals(Box.Status.FINISHED, edited.status)
    }

    @Test
    fun `a box keeps its notes, trimmed, as extra and back in the inventory`() {
        val noted = refilled.editBox(refilled.boxes.first().copy(notes = " For travel "))
        assertEquals("For travel", noted.boxes.first().notes)

        val extra = noted.saveAsExtra(1)
        assertEquals("For travel", extra.boxes.first().notes)
        assertEquals("For travel", extra.backToInventory(1).boxes.first().notes)
    }

    @Test
    fun `prescriptions and refills keep their notes, trimmed`() {
        val prescription = refilled.prescriptions.first()
        val refill = refilled.refills.first()

        val noted = refilled
            .editPrescription(prescription.copy(notes = " Take with food "))
            .editRefill(refill.copy(notes = " Short week\n"))

        assertEquals("Take with food", noted.prescriptions.first().notes)
        assertEquals("Short week", noted.refills.first().notes)
    }

    @Test
    fun `deleting a box deletes its refills`() {
        val deleted = refilled.deleteBox(1)

        assertTrue(deleted.boxes.none { it.id == 1L })
        assertTrue(deleted.refills.isEmpty())
    }

    @Test
    fun `deleting only a box keeps its refills, without a link to it`() {
        val deleted = refilled.deleteBox(1, keepRefills = true)

        assertTrue(deleted.boxes.none { it.id == 1L })
        assertEquals(refilled.refills.size, deleted.refills.size)
        assertTrue(deleted.refills.all { it.boxId == null && it.prescriptionId == 1L })
    }

    @Test
    fun `refills without a box don't affect each other`() {
        val data = refilled.refillWeekly(1, day2.atTime(21, 0)).deleteBox(1, keepRefills = true)
        val first = data.refills.first()

        val deleted = data.deleteRefill(first.id)

        assertEquals(data.refills - first, deleted.refills)
    }

    @Test
    fun `changing a refill's amount moves the difference, and its box's refills follow`() {
        val pillsBefore = refilled.boxes.first().pillsLeft
        val (first, second) = refilled.refills

        val edited = refilled.editRefill(first.copy(amount = first.amount - 2))

        assertEquals(pillsBefore + 2, edited.boxes.first().pillsLeft)
        assertEquals(first.amountRemaining + 2, edited.refills.first().amountRemaining)
        assertEquals(second.amountRemaining + 2, edited.refills.last().amountRemaining)
    }

    @Test
    fun `changing a refill's amount keeps pills its box lost`() {
        val box = refilled.boxes.first()
        val lost = refilled.editBox(box.copy(pillsLeft = box.pillsLeft - 3))
        val first = lost.refills.first()

        val edited = lost.editRefill(first.copy(amount = first.amount + 1))

        assertEquals(box.pillsLeft - 4, edited.boxes.first().pillsLeft)
        assertEquals(box.pillsLeft - 4, edited.refills.last().amountRemaining)
    }

    @Test
    fun `an edit can't change what's left after a refill`() {
        val first = refilled.refills.first()

        assertEquals(refilled, refilled.editRefill(first.copy(amountRemaining = 0)))
    }

    @Test
    fun `an edit changes a refill's time`() {
        val first = refilled.refills.first()

        assertEquals(LocalTime.of(1, 0), refilled.editRefill(first.copy(time = LocalTime.of(1, 0))).refills.first().time)
    }

    @Test
    fun `a refill is partial when it has less than a week's pills`() {
        val first = refilled.refills.first()

        assertFalse(first.isPartial)
        assertTrue(refilled.editRefill(first.copy(amount = 6)).refills.first().isPartial)
    }

    @Test
    fun `a refill can't be edited to more pills than its box has`() {
        val first = refilled.refills.first()

        val edited = refilled.editRefill(first.copy(amount = first.amount + refilled.boxes.first().pillsLeft + 1))

        assertEquals(refilled, edited)
    }

    @Test
    fun `deleting a refill puts its pills back, and later refills follow`() {
        val pillsBefore = refilled.boxes.first().pillsLeft
        val first = refilled.refills.first()

        val deleted = refilled.deleteRefill(first.id)

        assertEquals(pillsBefore + first.amount, deleted.boxes.first().pillsLeft)
        assertEquals(
            refilled.refills.last().amountRemaining + first.amount,
            deleted.refills.single().amountRemaining,
        )
    }

    @Test
    fun `moving a refill's date counts what's left after each in the new order`() {
        val (first, second) = refilled.refills

        val moved = refilled.editRefill(second.copy(date = day1.minusDays(1)))

        assertEquals(listOf(second.amountRemaining, first.amountRemaining), moved.refills.map { it.amountRemaining })
    }

    @Test
    fun `moving a refill's time counts what's left after each in the new order`() {
        val (first, second) = refilled.refills

        val moved = refilled.editRefill(second.copy(date = first.date, time = first.time.minusHours(1)))

        assertEquals(listOf(second.amountRemaining, first.amountRemaining), moved.refills.map { it.amountRemaining })
    }

    @Test
    fun `a miss can be edited and deleted`() {
        val data = MedicationData().logMiss(MedicationMiss.Kind.MISSED, day1.atTime(21, 0))
        val miss = data.misses.single()

        val edited = data.editMiss(miss.copy(date = day2, kind = MedicationMiss.Kind.DELAYED))

        assertEquals(miss.copy(date = day2, kind = MedicationMiss.Kind.DELAYED), edited.misses.single())
        assertTrue(edited.deleteMiss(miss.id).misses.isEmpty())
    }
}
