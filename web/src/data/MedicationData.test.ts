// Ported from app/src/test/.../data/MedicationDataTest.kt
import { describe, expect, test } from 'vitest'
import { D, draftOf } from './testing'
import { isPartial } from './MedicationData'
import {
  boxStatus,
  isPrescriptionActive,
  nextBoxCount,
  pillsPerRepetition,
  prescriptionPillsTotal,
  prescriptionStatus,
} from './models'
import { atTime, plusDays, plusDaysTime, plusWeeks } from './time'

const day1 = '2026-01-05'
const day2 = '2026-02-05'
// An hour after the default Sunday refill reminder, so a full week of doses is ahead
const sunday = (week: number) => atTime(plusWeeks('2026-01-04', week), '21:00')
const draft = (pillsPerBox = 30, boxesPerRepetition = 3, boxesTotal = 6) =>
  draftOf('Test medication', 'Dr Test', 'Test Pharmacy', pillsPerBox, boxesPerRepetition, boxesTotal)
const prescribed = new D().addPrescription(draft(), day1)
const evening = (date: string) => atTime(date, '21:00')

describe('MedicationData', () => {
  test('new prescription is dated today, not started, with computed totals', () => {
    const [prescription] = prescribed.prescriptions
    expect(prescription.prescribedDate).toBe(day1)
    expect(prescriptionStatus(prescription)).toBe('NOT_STARTED')
    expect(pillsPerRepetition(prescription)).toBe(90)
    expect(prescription.boxesTotal).toBe(6)
    expect(prescriptionPillsTotal(prescription)).toBe(180)
  })

  test('ordering sets the status without buying anything', () => {
    const ordered = prescribed.orderBoxes(1, day1)
    const [prescription] = ordered.prescriptions
    expect(prescriptionStatus(prescription)).toBe('ORDERED')
    expect(prescription.orderedDate).toBe(day1)
    expect(prescription.boxesBought).toBe(0)
    expect(ordered.boxes).toEqual([])
  })

  test('buying numbers boxes across repetitions and links them', () => {
    const first = prescribed.buyRepetition(1, day1)
    expect(first.boxes.map(it => it.boxNumber)).toEqual([1, 2, 3])
    const second = first.buyRepetition(1, day2)
    expect(second.boxes.map(it => it.boxNumber)).toEqual([1, 2, 3, 4, 5, 6])
    expect(second.boxes.every(it => it.prescriptionId === 1)).toBe(true)
    expect(second.boxes.at(-1)!.pillsLeft).toBe(30)
    expect(second.boxes[3].boughtDate).toBe(day2)
  })

  test('buying one box numbers it after the boxes bought', () => {
    const data = prescribed.buyRepetition(1, day1).buyBoxes(1, 1, day2, ['2030-01'])
    expect(data.boxes.map(it => it.boxNumber)).toEqual([1, 2, 3, 4])
    expect(data.boxes.at(-1)!.expiryDate).toBe('2030-01')
    expect(data.prescriptions[0].boxesBought).toBe(4)
  })

  test('a repetition with fewer boxes left buys only those', () => {
    const data = prescribed.buyRepetition(1, day1).buyBoxes(1, 1, day1)
    expect(nextBoxCount(data.prescriptions[0])).toBe(2)
    const finished = data.buyRepetition(1, day2)
    expect(finished.boxes).toHaveLength(6)
    expect(prescriptionStatus(finished.prescriptions[0])).toBe('FINISHED')
  })

  test('buying one box ends the order', () => {
    const [prescription] = prescribed.orderBoxes(1, day1).buyBoxes(1, 1, day2).prescriptions
    expect(prescription.orderedDate).toBeNull()
    expect(prescriptionStatus(prescription)).toBe('IN_PROGRESS')
  })

  test('buying no boxes or more than are left changes nothing', () => {
    expect(prescribed.buyBoxes(1, 0, day1).data).toBe(prescribed.data)
    expect(prescribed.buyBoxes(1, 7, day1).data).toBe(prescribed.data)
  })

  test('buying updates dates, boxes bought and status until finished', () => {
    const first = prescribed.orderBoxes(1, day1).buyRepetition(1, day1)
    expect(first.prescriptions[0]).toMatchObject({
      boxesBought: 3, boughtFirstDate: day1, boughtLastDate: day1, orderedDate: null,
    })
    expect(prescriptionStatus(first.prescriptions[0])).toBe('IN_PROGRESS')
    const second = first.buyRepetition(1, day2)
    expect(second.prescriptions[0]).toMatchObject({ boxesBought: 6, boughtFirstDate: day1, boughtLastDate: day2 })
    expect(prescriptionStatus(second.prescriptions[0])).toBe('FINISHED')
    expect(isPrescriptionActive(second.prescriptions[0])).toBe(false)
  })

  test("a finished prescription can't be ordered or bought again", () => {
    const finished = prescribed.buyRepetition(1, day1).buyRepetition(1, day1)
    expect(finished.buyBoxes(1, 1, day2).data).toEqual(finished.data)
    expect(finished.orderBoxes(1, day2).data).toEqual(finished.data)
  })

  test('refills follow the example in the concept', () => {
    let data = new D()
      .addPrescription(draft(25, 1, 1), day1)
      .addPrescription(draft(30, 1, 1), day1)
      .buyRepetition(1, day1)
      .buyRepetition(2, day1)
    for (let week = 0; week < 4; week++) data = data.refillWeekly(1, sunday(week))
    expect(data.pendingRefillAmount(sunday(3))).toBe(3)
    data = data.refillPartial(2, sunday(3))
    expect(data.pendingRefillAmount(sunday(3))).toBe(0)
    data = data.refillWeekly(2, sunday(4))
    expect(data.refills.map(it => [it.amount, it.amountRemaining, isPartial(it)])).toEqual([
      [7, 18, false], [7, 11, false], [7, 4, false], [4, 0, true], [3, 27, true], [7, 20, false],
    ])
    expect(data.refills.map(it => it.boxId)).toEqual([1, 1, 1, 1, 2, 2])
    expect(data.refills.map(it => it.prescriptionId)).toEqual([1, 1, 1, 1, 2, 2])
    expect(data.refills.at(-1)!.date).toBe(plusWeeks('2026-01-04', 4))
    expect(data.refills.map(it => it.time)).toEqual(Array(6).fill('21:00'))
  })

  test('a partial refill from a nearly empty box leaves the rest pending', () => {
    let data = new D().addPrescription(draft(4, 2, 4), day1).buyRepetition(1, day1).buyRepetition(1, day1)
    data = data.refillWeekly(1, sunday(0)).refillPartial(2, sunday(0))
    expect(data.pendingRefillAmount(sunday(0))).toBe(0)
    // Box 2 has only one pill left, and box 3 four
    data = data.refillWeekly(2, sunday(1)).refillPartial(3, sunday(1))
    expect(data.pendingRefillAmount(sunday(1))).toBe(2)
    data = data.refillPartial(4, sunday(1))
    expect(data.pendingRefillAmount(sunday(1))).toBe(0)
    expect(data.refills.at(-1)!.amount).toBe(2)
  })

  test('an empty lot at refill time needs a weekly refill, not a partial one', () => {
    const data = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))
    expect(data.lotPills(sunday(1))).toBe(0)
    expect(data.pendingRefillAmount(sunday(1))).toBe(0)
    expect(data.refillPartial(1, sunday(1)).data).toBe(data.data)
    // Two days later the week is no longer whole, so a partial refill makes up what's left of it
    expect(data.pendingRefillAmount(plusDaysTime(sunday(1), 2))).toBe(5)
  })

  test('partial refill does nothing when the last refill is complete', () => {
    const data = prescribed.buyRepetition(1, day1).refillWeekly(1, evening(day1))
    expect(data.refillPartial(1, evening(day1)).data).toBe(data.data)
  })

  test("a refill made before its day's pill time gives that pill", () => {
    const early = prescribed.buyRepetition(1, day1).refillWeekly(1, atTime(day1, '01:00'))
    const late = prescribed.buyRepetition(1, day1).refillWeekly(1, atTime(day1, '21:00'))
    expect(early.lotPills(atTime(day1, '21:00'))).toBe(6)
    expect(late.lotPills(atTime(day1, '21:00'))).toBe(7)
  })

  test('the weekly lot loses a pill at each pill time and gets one back for a missed dose', () => {
    const refilled = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))
    const wednesday = plusDaysTime(sunday(0), 3)
    expect(refilled.lotPills(wednesday)).toBe(4)
    expect(refilled.pendingRefillAmount(wednesday)).toBe(0)
    const missed = refilled.logMiss('MISSED', wednesday)
    expect(missed.lotPills(wednesday)).toBe(5)
    expect(missed.lotPills(plusDaysTime(wednesday, 1))).toBe(4)
    expect(missed.lotPills(sunday(2))).toBe(-6)
  })

  test('a lost dose takes another pill from the weekly lot', () => {
    const refilled = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))
    const wednesday = plusDaysTime(sunday(0), 3)
    const lost = refilled.logMiss('LOST', wednesday)
    expect(lost.lotPills(wednesday)).toBe(3)
    expect(lost.pendingRefillAmount(wednesday)).toBe(1)
    expect(lost.lotPills(plusDaysTime(sunday(1), -1))).toBe(0)
  })

  test('a missed dose keeps an empty lot at 0, and the next pill takes it below', () => {
    const refilled = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))
    const monday = plusDaysTime(sunday(1), 1)
    const missed = refilled.logMiss('MISSED', monday)
    expect(missed.lotPills(monday)).toBe(0)
    expect(missed.lotPills(plusDaysTime(monday, 1))).toBe(-1)
  })

  test("a missed dose counts at its day's pill time", () => {
    const refilled = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))
    const wednesdayMorning = atTime(plusDays('2026-01-04', 3), '07:00')
    const missed = refilled.logMiss('MISSED', wednesdayMorning)
    expect(missed.lotPills(wednesdayMorning)).toBe(5)
    expect(missed.lotPills(atTime(plusDays('2026-01-04', 3), '09:00'))).toBe(5)
  })

  test("the lot's days start at 0 on the first refill's day, whose earlier pill time takes nothing", () => {
    const refilled = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))
    const monday = plusDaysTime(sunday(0), 1)
    const days = refilled.logMiss('LOST', monday).lotDays(monday)
    expect(days.map(it => it.startPills)).toEqual([0, 7])
    expect(days[0].changes).toEqual([{ time: '21:00', refill: 7, pill: 0, missed: 0, lost: 0, pillsAfter: 7 }])
    expect(days[1].changes).toEqual([{ time: '08:00', refill: 0, pill: -1, missed: 0, lost: -1, pillsAfter: 5 }])
  })

  test('a lost dose logged before the pill time counts at once', () => {
    const refilled = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0))
    const mondayMorning = atTime(plusDays('2026-01-04', 1), '07:00')
    const days = refilled.logMiss('LOST', mondayMorning).lotDays(mondayMorning)
    expect(days.at(-1)!.changes).toEqual([{ time: null, refill: 0, pill: 0, missed: 0, lost: -1, pillsAfter: 6 }])
  })

  test('a partial refill tops up the lot as counted now, after a missed dose', () => {
    let data = new D()
      .addPrescription(draft(5, 2, 2), day1)
      .buyRepetition(1, day1)
      .refillWeekly(1, sunday(0))
      .logMiss('MISSED', plusDaysTime(sunday(0), 1))
    expect(data.pendingRefillAmount(plusDaysTime(sunday(0), 1))).toBe(1)
    data = data.refillPartial(2, plusDaysTime(sunday(0), 1))
    expect(data.refills.at(-1)!.amount).toBe(1)
  })

  test('editing or deleting a refill or miss changes the lot', () => {
    const data = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0)).refillWeekly(1, sunday(1))
      .logMiss('MISSED', sunday(1))
    expect(data.deleteMiss(1).lotPills(sunday(1))).toBe(7)
    expect(data.deleteRefill(2).lotPills(sunday(1))).toBe(1)
    const delayed = data.editMiss({ ...data.misses[0], kind: 'DELAYED' })
    expect(delayed.lotPills(sunday(1))).toBe(7)
  })

  test('the weekly lot is 0 without refills', () => {
    const bought = prescribed.buyRepetition(1, day1)
    expect(bought.logMiss('MISSED', sunday(0)).lotPills(sunday(0))).toBe(0)
    const emptied = bought.refillWeekly(1, sunday(0)).refillWeekly(1, sunday(1)).deleteRefill(2).deleteRefill(1)
    expect(emptied.lotPills(sunday(1))).toBe(0)
    expect(emptied.refillWeekly(1, sunday(1)).lotPills(sunday(1))).toBe(7)
  })

  test("an older refill's pills are used up by now", () => {
    const data = prescribed.buyRepetition(1, day1).refillWeekly(1, sunday(0)).refillWeekly(1, sunday(1))
    expect(data.deleteRefill(1).lotPills(sunday(1))).toBe(7)
  })

  test("an empty box can't be refilled", () => {
    let data = new D().addPrescription(draft(7, 1, 1), day1).buyRepetition(1, day1).refillWeekly(1, evening(day1))
    expect(boxStatus(data.boxes[0])).toBe('FINISHED')
    data = data.refillWeekly(1, evening(day1))
    expect(data.refills.length).toBe(1)
  })

  test('box status follows pills left', () => {
    const bought = prescribed.buyRepetition(1, day1)
    expect(boxStatus(bought.boxes[0])).toBe('NOT_STARTED')
    const refilled = bought.refillWeekly(1, evening(day1))
    expect(boxStatus(refilled.boxes[0])).toBe('IN_PROGRESS')
    expect(refilled.boxes[0].pillsLeft).toBe(23)
  })

  test('saving as extra disables refills and undoing restores the status', () => {
    const started = prescribed.buyRepetition(1, day1).refillWeekly(1, evening(day1))
    const extra = started.saveAsExtra(1).saveAsExtra(2)
    expect(boxStatus(extra.boxes[0])).toBe('EXTRA')
    expect(extra.refillWeekly(1, evening(day1)).data).toBe(extra.data)
    const restored = extra.backToInventory(1).backToInventory(2)
    expect(boxStatus(restored.boxes[0])).toBe('IN_PROGRESS')
    expect(boxStatus(restored.boxes[1])).toBe('NOT_STARTED')
  })

  test("an empty box can't be saved as extra", () => {
    const data = new D().addPrescription(draft(7, 1, 1), day1).buyRepetition(1, day1).refillWeekly(1, evening(day1))
    expect(data.saveAsExtra(1).data).toBe(data.data)
  })

  test('misses are logged with their date and kind', () => {
    const data = new D().logMiss('MISSED', evening(day1)).logMiss('DELAYED', evening(day2))
    expect(data.misses).toEqual([
      { id: 1, date: day1, kind: 'MISSED', time: null },
      { id: 2, date: day2, kind: 'DELAYED', time: null },
    ])
  })

  const refilled = new D()
    .addPrescription(draft(), day1)
    .buyRepetition(1, day1)
    .refillWeekly(1, evening(day1))
    .refillWeekly(1, evening(day2))

  test('editing a prescription replaces its fields and works out its status', () => {
    const prescription = prescribed.prescriptions[0]
    const [edited] = prescribed.editPrescription({ ...prescription, prescribedBy: 'Dr Other', orderedDate: day2 })
      .prescriptions
    expect(edited.prescribedBy).toBe('Dr Other')
    expect(prescriptionStatus(edited)).toBe('ORDERED')
  })

  test('a prescription edited down to the boxes it has is finished and no longer ordered', () => {
    const data = prescribed.buyBoxes(1, 3, day1)
    const [edited] = data.editPrescription({ ...data.prescriptions[0], boxesTotal: 3, orderedDate: day2 }).prescriptions
    expect(prescriptionStatus(edited)).toBe('FINISHED')
    expect(edited.orderedDate).toBeNull()
  })

  test('an edit with fewer boxes in total than it has changes nothing', () => {
    const data = prescribed.buyBoxes(1, 3, day1)
    expect(data.editPrescription({ ...data.prescriptions[0], boxesTotal: 2 }).data).toBe(data.data)
  })

  test("an edit can't change what follows from the boxes", () => {
    const data = prescribed.buyBoxes(1, 3, day1)
    const prescription = data.prescriptions[0]
    const [edited] = data.editPrescription({
      ...prescription, boxesBought: 5, boughtFirstDate: day2, boughtLastDate: day2, notes: 'Edited',
    }).prescriptions
    expect(edited).toEqual({ ...prescription, notes: 'Edited' })
  })

  test("deleting a box lowers its prescription's boxes bought and dates", () => {
    const data = prescribed.buyBoxes(1, 1, day1).buyBoxes(1, 1, day2)
    const [deleted] = data.deleteBox(2).prescriptions
    expect(deleted.boxesBought).toBe(1)
    expect(deleted.boughtLastDate).toBe(day1)
  })

  test("deleting a prescription's only box starts it again", () => {
    const [deleted] = prescribed.buyBoxes(1, 1, day1).deleteBox(1).prescriptions
    expect(prescriptionStatus(deleted)).toBe('NOT_STARTED')
    expect(deleted.boughtFirstDate).toBeNull()
  })

  test("editing a box's bought date moves its prescription's dates", () => {
    const data = prescribed.buyBoxes(1, 1, day1)
    const [edited] = data.editBox({ ...data.boxes[0], boughtDate: day2 }).prescriptions
    expect(edited.boughtFirstDate).toBe(day2)
    expect(edited.boughtLastDate).toBe(day2)
  })

  test("boxes bought after one is deleted don't repeat a box number", () => {
    const bought = prescribed.buyBoxes(1, 3, day1).deleteBox(1).buyBoxes(1, 1, day2)
    expect(bought.boxes.map(it => it.boxNumber)).toEqual([2, 3, 4])
  })

  test('deleting a prescription deletes its boxes and refills only', () => {
    const data = refilled.addPrescription(draft(), day1).buyRepetition(2, day1)
      .refillWeekly(refilled.boxes.length + 1, evening(day2))
    const deleted = data.deletePrescription(1)
    expect(deleted.prescriptions.map(it => it.id)).toEqual([2])
    expect(deleted.boxes.every(it => it.prescriptionId === 2)).toBe(true)
    expect(deleted.refills.length > 0 && deleted.refills.every(it => it.prescriptionId === 2)).toBe(true)
  })

  test('deleting only a prescription keeps its boxes and refills, without links to it', () => {
    const deleted = refilled.deletePrescription(1, true)
    expect(deleted.prescriptions).toEqual([])
    expect(deleted.boxes.length).toBe(refilled.boxes.length)
    expect(deleted.boxes.every(it => it.prescriptionId === null)).toBe(true)
    expect(deleted.refills.map(it => it.boxId)).toEqual(refilled.refills.map(it => it.boxId))
    expect(deleted.refills.every(it => it.prescriptionId === null)).toBe(true)
  })

  test("a new prescription doesn't take over the boxes of a deleted one with the same id", () => {
    const data = refilled.deletePrescription(1, true).addPrescription(draft(), day2)
    expect(data.prescriptions[0].id).toBe(1)
    expect(data.boxes.some(it => it.prescriptionId === 1)).toBe(false)
  })

  test('deleting a prescription keeps refills whose box was kept when it was deleted', () => {
    const data = refilled.deleteBox(1, true).deletePrescription(1)
    expect(data.refills.length).toBe(refilled.refills.length)
    expect(data.refills.every(it => it.boxId === null && it.prescriptionId === null)).toBe(true)
  })

  test('buying gives each box its expiry date', () => {
    const dates = ['2030-01', '2030-01', '2031-06']
    expect(prescribed.buyRepetition(1, day1, dates).boxes.map(it => it.expiryDate)).toEqual(dates)
  })

  test("a box's first refill sets its open date, and later ones keep it", () => {
    const bought = prescribed.buyRepetition(1, day1)
    expect(bought.boxes[0].openDate).toBeNull()
    const opened = bought.refillWeekly(1, evening(day1)).refillWeekly(1, evening(day2))
    expect(opened.boxes[0].openDate).toBe(day1)
  })

  test('deleting the only refill makes the box not opened again', () => {
    const opened = prescribed.buyRepetition(1, day1).refillWeekly(1, evening(day1))
    expect(opened.deleteRefill(opened.refills[0].id).boxes[0].openDate).toBeNull()
  })

  test("a box already under way without an open date doesn't get one from a later refill", () => {
    const bought = prescribed.buyRepetition(1, day1)
    const underWay = bought.editBox({ ...bought.boxes[0], pillsLeft: 20 })
    expect(underWay.refillWeekly(1, evening(day2)).boxes[0].openDate).toBeNull()
  })

  test('editing a box replaces its fields, and more pills left than in total changes nothing', () => {
    const box = refilled.boxes[0]
    expect(refilled.editBox({ ...box, pillsLeft: 5 }).boxes[0].pillsLeft).toBe(5)
    expect(refilled.editBox({ ...box, pillsLeft: box.pillsTotal + 1 }).data).toBe(refilled.data)
  })

  test('an extra box edited down to empty is no longer extra', () => {
    const data = refilled.saveAsExtra(1)
    expect(boxStatus(data.editBox({ ...data.boxes[0], pillsLeft: 0 }).boxes[0])).toBe('FINISHED')
  })

  test('a box keeps its notes, trimmed, as extra and back in the inventory', () => {
    const noted = refilled.editBox({ ...refilled.boxes[0], notes: ' For travel ' })
    expect(noted.boxes[0].notes).toBe('For travel')
    const extra = noted.saveAsExtra(1)
    expect(extra.boxes[0].notes).toBe('For travel')
    expect(extra.backToInventory(1).boxes[0].notes).toBe('For travel')
  })

  test('prescriptions and refills keep their notes, trimmed', () => {
    const noted = refilled
      .editPrescription({ ...refilled.prescriptions[0], notes: ' Take with food ' })
      .editRefill({ ...refilled.refills[0], notes: ' Short week\n' })
    expect(noted.prescriptions[0].notes).toBe('Take with food')
    expect(noted.refills[0].notes).toBe('Short week')
  })

  test('deleting a box deletes its refills', () => {
    const deleted = refilled.deleteBox(1)
    expect(deleted.boxes.some(it => it.id === 1)).toBe(false)
    expect(deleted.refills).toEqual([])
  })

  test('deleting only a box keeps its refills, without a link to it', () => {
    const deleted = refilled.deleteBox(1, true)
    expect(deleted.boxes.some(it => it.id === 1)).toBe(false)
    expect(deleted.refills.length).toBe(refilled.refills.length)
    expect(deleted.refills.every(it => it.boxId === null && it.prescriptionId === 1)).toBe(true)
  })

  test("refills without a box don't affect each other", () => {
    const data = refilled.refillWeekly(1, evening(day2)).deleteBox(1, true)
    const first = data.refills[0]
    expect(data.deleteRefill(first.id).refills).toEqual(data.refills.slice(1))
  })

  test("changing a refill's amount moves the difference, and its box's refills follow", () => {
    const pillsBefore = refilled.boxes[0].pillsLeft
    const [first, second] = refilled.refills
    const edited = refilled.editRefill({ ...first, amount: first.amount - 2 })
    expect(edited.boxes[0].pillsLeft).toBe(pillsBefore + 2)
    expect(edited.refills[0].amountRemaining).toBe(first.amountRemaining + 2)
    expect(edited.refills.at(-1)!.amountRemaining).toBe(second.amountRemaining + 2)
  })

  test("changing a refill's amount keeps pills its box lost", () => {
    const box = refilled.boxes[0]
    const lost = refilled.editBox({ ...box, pillsLeft: box.pillsLeft - 3 })
    const first = lost.refills[0]
    const edited = lost.editRefill({ ...first, amount: first.amount + 1 })
    expect(edited.boxes[0].pillsLeft).toBe(box.pillsLeft - 4)
    expect(edited.refills.at(-1)!.amountRemaining).toBe(box.pillsLeft - 4)
  })

  test("an edit can't change what's left after a refill", () => {
    const first = refilled.refills[0]
    expect(refilled.editRefill({ ...first, amountRemaining: 0 }).data).toEqual(refilled.data)
  })

  test("an edit changes a refill's time", () => {
    const first = refilled.refills[0]
    expect(refilled.editRefill({ ...first, time: '01:00' }).refills[0].time).toBe('01:00')
  })

  test("a refill is partial when it has less than a week's pills", () => {
    const first = refilled.refills[0]
    expect(isPartial(first)).toBe(false)
    expect(isPartial(refilled.editRefill({ ...first, amount: 6 }).refills[0])).toBe(true)
  })

  test("a refill can't be edited to more pills than its box has", () => {
    const first = refilled.refills[0]
    const edited = refilled.editRefill({ ...first, amount: first.amount + refilled.boxes[0].pillsLeft + 1 })
    expect(edited.data).toBe(refilled.data)
  })

  test('deleting a refill puts its pills back, and later refills follow', () => {
    const pillsBefore = refilled.boxes[0].pillsLeft
    const first = refilled.refills[0]
    const deleted = refilled.deleteRefill(first.id)
    expect(deleted.boxes[0].pillsLeft).toBe(pillsBefore + first.amount)
    expect(deleted.refills).toHaveLength(1)
    expect(deleted.refills[0].amountRemaining).toBe(refilled.refills.at(-1)!.amountRemaining + first.amount)
  })

  test("moving a refill's date counts what's left after each in the new order", () => {
    const [first, second] = refilled.refills
    const moved = refilled.editRefill({ ...second, date: '2026-01-04' })
    expect(moved.refills.map(it => it.amountRemaining)).toEqual([second.amountRemaining, first.amountRemaining])
  })

  test("moving a refill's time counts what's left after each in the new order", () => {
    const [first, second] = refilled.refills
    const moved = refilled.editRefill({ ...second, date: first.date, time: '20:00' })
    expect(moved.refills.map(it => it.amountRemaining)).toEqual([second.amountRemaining, first.amountRemaining])
  })

  test('a miss can be edited and deleted', () => {
    const data = new D().logMiss('MISSED', evening(day1))
    const miss = data.misses[0]
    const edited = data.editMiss({ ...miss, date: day2, kind: 'DELAYED' })
    expect(edited.misses).toEqual([{ ...miss, date: day2, kind: 'DELAYED' }])
    expect(edited.deleteMiss(miss.id).misses).toEqual([])
  })

  test('dates step across months and years', () => {
    expect(plusDays('2026-12-31', 1)).toBe('2027-01-01')
    expect(plusDays('2028-03-01', -1)).toBe('2028-02-29')
  })
})
