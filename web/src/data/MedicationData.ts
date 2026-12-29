// Everything the app stores, with the actions that change it: a port of the Android app's MedicationData.kt.
// Lists are in creation order. An action that isn't allowed in the current state returns the data unchanged
// (the same object).
import {
  type Box,
  type DateStyle,
  type MedicationMiss,
  type MissKind,
  type Prescription,
  type PrescriptionDraft,
  type Refill,
  type ReminderSettings,
  DEFAULT_REMINDER_SETTINGS,
  boxesLeft,
  canOrder,
  canRefill,
  canSaveAsExtra,
} from './models'
import { nextRefill } from './ReminderCalculator'
import {
  type LocalDate,
  type LocalDateTime,
  type LocalTime,
  type YearMonth,
  atTime,
  daysBetween,
  plusDays,
  plusDaysTime,
  toLocalDate,
  toLocalTime,
} from './time'

/** Pills in a full weekly refill. */
export const PILLS_PER_WEEK = 7

/** Less than a full week's pills, as when a box runs out or a refill tops the week up. */
export const isPartial = (refill: Refill) => refill.amount < PILLS_PER_WEEK

export interface MedicationData {
  prescriptions: Prescription[]
  boxes: Box[]
  refills: Refill[]
  misses: MedicationMiss[]
  reminderSettings: ReminderSettings
  isTutorialDone: boolean
  dateStyle: DateStyle
}

export function emptyData(overrides: Partial<MedicationData> = {}): MedicationData {
  return {
    prescriptions: [],
    boxes: [],
    refills: [],
    misses: [],
    reminderSettings: DEFAULT_REMINDER_SETTINGS,
    isTutorialDone: false,
    dateStyle: 'YEAR_MONTH_DAY',
    ...overrides,
  }
}

const nextId = (records: { id: number }[]) => Math.max(0, ...records.map(it => it.id)) + 1
const clamp = (value: number, min: number, max: number) => Math.min(Math.max(value, min), max)

/**
 * A change to the weekly lot at time (null for a lost dose counted before its day's pill time): a refill's pills, or
 * the day's pill (-1) with its missed (+1 each) and lost (-1 each) doses, and the pills after it, which can be below 0.
 */
export interface LotChange {
  time: LocalTime | null
  refill: number
  pill: number
  missed: number
  lost: number
  pillsAfter: number
}

/** One day of the weekly lot's count: its pills at 00:00 and each change after, in order. */
export interface LotDay {
  date: LocalDate
  startPills: number
  changes: LotChange[]
}

/** Pills at the end of the day, or now for today. */
export const endPills = (day: LotDay) => day.changes.at(-1)?.pillsAfter ?? day.startPills

/** Pills in the weekly lot at [now], as [lotDays] counts them. */
export function lotPills(data: MedicationData, now: LocalDateTime): number {
  const days = lotDays(data, now)
  return days.length === 0 ? 0 : endPills(days[days.length - 1])
}

/**
 * Pill times the weekly lot covers from [now]: its pills, none when it's below 0, and a missed dose logged for a
 * pill time still to come, which won't take one. 0 before the first refill.
 */
export function lotDoses(data: MedicationData, now: LocalDateTime): number {
  if (data.refills.length === 0) return 0
  const pillTime = data.reminderSettings.pillTime
  const missedAhead = data.misses.filter(it => it.kind === 'MISSED' && atTime(it.date, pillTime) > now).length
  return Math.max(lotPills(data, now), 0) + missedAhead
}

/**
 * The weekly lot's count day by day, from the first refill's day, which starts at 0, to [now]'s. Refills add their
 * pills when made; each day's pill time takes one, a missed dose gives it back and a lost one takes another, while
 * a delayed one changes nothing. Doses have no time, so they count at their day's pill time, except a lost one
 * logged before it has come, which counts at once. The count starts at the first refill, so a pill time before it
 * takes nothing, and it can go below 0, as when pills come from outside the lot.
 */
export function lotDays(data: MedicationData, now: LocalDateTime): LotDay[] {
  if (data.refills.length === 0) return []
  const firstRefill = Math.min(...data.refills.map(it => atTime(it.date, it.time)))
  const pillTime = data.reminderSettings.pillTime
  const days: LotDay[] = []
  let pills = 0
  for (let day = toLocalDate(firstRefill); day <= toLocalDate(now); day = plusDays(day, 1)) {
    const startPills = pills
    const changes: LotChange[] = []
    const change = (time: LocalTime | null, { refill = 0, pill = 0, missed = 0, lost = 0 }) => {
      pills += refill + pill + missed + lost
      changes.push({ time, refill, pill, missed, lost, pillsAfter: pills })
    }
    const dayRefills = data.refills
      .filter(it => it.date === day && !(atTime(it.date, it.time) > now))
      .sort((a, b) => a.time.localeCompare(b.time))
    const doses = data.misses.filter(it => it.date === day)
    const missed = doses.filter(it => it.kind === 'MISSED').length
    const lost = 0 - doses.filter(it => it.kind === 'LOST').length
    dayRefills.filter(it => it.time < pillTime).forEach(it => change(it.time, { refill: it.amount }))
    const pillAt = atTime(day, pillTime)
    if (pillAt > firstRefill && !(pillAt > now)) change(pillTime, { pill: -1, missed, lost })
    else if (lost !== 0) change(null, { lost })
    dayRefills.filter(it => it.time >= pillTime).forEach(it => change(it.time, { refill: it.amount }))
    days.push({ date: day, startPills, changes })
  }
  return days
}

/**
 * Pills the weekly lot is short of lasting until the next weekly refill; 0 when it lasts,
 * before the first refill, as there's nothing to make up yet, or when it's short of a whole week,
 * as that takes a weekly refill, not a partial one.
 */
export function pendingRefillAmount(data: MedicationData, now: LocalDateTime): number {
  if (data.refills.length === 0) return 0
  const doses = pillTimesBetween(now, nextRefill(data.reminderSettings, now), data.reminderSettings.pillTime)
  const missing = Math.max(doses - lotDoses(data, now), 0)
  return missing < PILLS_PER_WEEK ? missing : 0
}

/** How many times [pillTime] comes after [from] and by [to]. */
function pillTimesBetween(from: LocalDateTime, to: LocalDateTime, pillTime: LocalTime): number {
  const todayPill = atTime(toLocalDate(from), pillTime)
  const first = todayPill > from ? todayPill : plusDaysTime(todayPill, 1)
  const lastPill = atTime(toLocalDate(to), pillTime)
  const last = lastPill > to ? plusDaysTime(lastPill, -1) : lastPill
  return last < first ? 0 : daysBetween(toLocalDate(first), toLocalDate(last)) + 1
}

/** The number the next box bought with a prescription gets: one after its highest, so none repeats. */
export function nextBoxNumber(data: MedicationData, prescriptionId: number): number {
  return Math.max(0, ...data.boxes.filter(it => it.prescriptionId === prescriptionId).map(it => it.boxNumber)) + 1
}

export function addPrescription(data: MedicationData, draft: PrescriptionDraft, today: LocalDate): MedicationData {
  return {
    ...data,
    prescriptions: [
      ...data.prescriptions,
      {
        id: nextId(data.prescriptions),
        medication: draft.medication,
        prescribedDate: today,
        prescribedBy: draft.prescribedBy,
        pharmacy: draft.pharmacy,
        pillsPerBox: draft.pillsPerBox,
        boxesPerRepetition: draft.boxesPerRepetition,
        boxesTotal: draft.boxesTotal,
        orderedDate: null,
        boughtFirstDate: null,
        boughtLastDate: null,
        boxesBought: 0,
        notes: '',
      },
    ],
  }
}

export function orderBoxes(data: MedicationData, prescriptionId: number, today: LocalDate): MedicationData {
  const prescription = data.prescriptions.find(it => it.id === prescriptionId)
  if (!prescription || !canOrder(prescription)) return data
  return withPrescription(data, { ...prescription, orderedDate: today })
}

/** Buys [count] of the boxes left, each with its date from [expiryDates], which ends any order. */
export function buyBoxes(
  data: MedicationData,
  prescriptionId: number,
  count: number,
  today: LocalDate,
  expiryDates: YearMonth[] = [],
): MedicationData {
  const prescription = data.prescriptions.find(it => it.id === prescriptionId)
  if (!prescription || count < 1 || count > boxesLeft(prescription)) return data
  const firstBoxId = nextId(data.boxes)
  const firstBoxNumber = nextBoxNumber(data, prescription.id)
  const newBoxes: Box[] = Array.from({ length: count }, (_, index) => ({
    id: firstBoxId + index,
    prescriptionId: prescription.id,
    boxNumber: firstBoxNumber + index,
    boughtDate: today,
    pillsLeft: prescription.pillsPerBox,
    pillsTotal: prescription.pillsPerBox,
    isExtra: false,
    openDate: null,
    expiryDate: expiryDates[index] ?? null,
    notes: '',
  }))
  return withPrescriptionTotals(
    withPrescription({ ...data, boxes: [...data.boxes, ...newBoxes] }, { ...prescription, orderedDate: null }),
  )
}

export function refillWeekly(data: MedicationData, boxId: number, now: LocalDateTime): MedicationData {
  const box = data.boxes.find(it => it.id === boxId)
  if (!box) return data
  return refill(data, box, PILLS_PER_WEEK, now)
}

export function refillPartial(data: MedicationData, boxId: number, now: LocalDateTime): MedicationData {
  const box = data.boxes.find(it => it.id === boxId)
  if (!box) return data
  return refill(data, box, pendingRefillAmount(data, now), now)
}

export function saveAsExtra(data: MedicationData, boxId: number): MedicationData {
  const box = data.boxes.find(it => it.id === boxId)
  if (!box || !canSaveAsExtra(box)) return data
  return withBox(data, { ...box, isExtra: true })
}

export function backToInventory(data: MedicationData, boxId: number): MedicationData {
  const box = data.boxes.find(it => it.id === boxId)
  if (!box) return data
  return withBox(data, { ...box, isExtra: false })
}

/**
 * Logs a dose dated today, a delayed one taken at [time]. A missed one leaves its pill in the weekly lot, once
 * there's been a refill, and a lost one takes another from it.
 */
export function logMiss(
  data: MedicationData,
  kind: MissKind,
  now: LocalDateTime,
  time: LocalTime | null = null,
): MedicationData {
  return {
    ...data,
    misses: [
      ...data.misses,
      { id: nextId(data.misses), date: toLocalDate(now), kind, time: kind === 'DELAYED' ? time : null },
    ],
  }
}

const isBlank = (text: string) => text.trim() === ''

/**
 * Replaces a prescription's fields, except what follows from its boxes, which stay as they are.
 * It needs at least as many boxes in total as it has.
 */
export function editPrescription(data: MedicationData, updated: Prescription): MedicationData {
  const isValid =
    data.prescriptions.some(it => it.id === updated.id) &&
    !isBlank(updated.medication) &&
    !isBlank(updated.prescribedBy) &&
    !isBlank(updated.pharmacy) &&
    updated.pillsPerBox > 0 &&
    updated.boxesPerRepetition > 0 &&
    updated.boxesTotal >= Math.max(1, data.boxes.filter(it => it.prescriptionId === updated.id).length)
  if (!isValid) return data
  return withPrescriptionTotals(withPrescription(data, { ...updated, notes: updated.notes.trim() }))
}

/**
 * Deletes a prescription with its boxes and their refills, or with [keepBoxes] only the prescription.
 * Whatever stays loses its link, as ids get reused and it would otherwise link to a later record.
 */
export function deletePrescription(data: MedicationData, prescriptionId: number, keepBoxes = false): MedicationData {
  const deletedBoxIds = new Set(
    keepBoxes ? [] : data.boxes.filter(it => it.prescriptionId === prescriptionId).map(it => it.id),
  )
  return {
    ...data,
    prescriptions: data.prescriptions.filter(it => it.id !== prescriptionId),
    boxes: data.boxes
      .filter(it => !deletedBoxIds.has(it.id))
      .map(it => (it.prescriptionId === prescriptionId ? { ...it, prescriptionId: null } : it)),
    refills: data.refills
      .filter(it => it.boxId === null || !deletedBoxIds.has(it.boxId))
      .map(it => (it.prescriptionId === prescriptionId ? { ...it, prescriptionId: null } : it)),
  }
}

/** Replaces a box's fields. An empty box can't stay saved as extra. */
export function editBox(data: MedicationData, updated: Box): MedicationData {
  const isValid =
    data.boxes.some(it => it.id === updated.id) &&
    updated.boxNumber > 0 &&
    updated.pillsTotal > 0 &&
    updated.pillsLeft >= 0 &&
    updated.pillsLeft <= updated.pillsTotal
  if (!isValid) return data
  return withPrescriptionTotals(
    withBox(data, { ...updated, isExtra: updated.isExtra && updated.pillsLeft > 0, notes: updated.notes.trim() }),
  )
}

/** Deletes a box with its refills, or with [keepRefills] only the box, and the refills lose their link to it. */
export function deleteBox(data: MedicationData, boxId: number, keepRefills = false): MedicationData {
  return withPrescriptionTotals({
    ...data,
    boxes: data.boxes.filter(it => it.id !== boxId),
    refills: keepRefills
      ? data.refills.map(it => (it.boxId === boxId ? { ...it, boxId: null } : it))
      : data.refills.filter(it => it.boxId !== boxId),
  })
}

/**
 * Replaces a refill's date, amount and notes; what's left after it follows from them.
 * A change in amount moves pills to or from its box, which can't give more than it has.
 */
export function editRefill(data: MedicationData, updated: Refill): MedicationData {
  const refill = data.refills.find(it => it.id === updated.id)
  if (!refill) return data
  const extraPills = updated.amount - refill.amount
  const box = data.boxes.find(it => it.id === refill.boxId)
  const isValid = updated.amount >= 1 && (box === undefined || extraPills <= box.pillsLeft)
  if (!isValid) return data
  const edited: Refill = { ...refill, date: updated.date, time: updated.time, amount: updated.amount, notes: updated.notes.trim() }
  return takingPills(
    { ...data, refills: data.refills.map(it => (it.id === refill.id ? edited : it)) },
    refill.boxId,
    extraPills,
  )
}

/** Deletes a refill, and its pills go back to its box. */
export function deleteRefill(data: MedicationData, refillId: number): MedicationData {
  const refill = data.refills.find(it => it.id === refillId)
  if (!refill) return data
  return takingPills({ ...data, refills: data.refills.filter(it => it !== refill) }, refill.boxId, -refill.amount)
}

export function editMiss(data: MedicationData, updated: MedicationMiss): MedicationData {
  return { ...data, misses: data.misses.map(it => (it.id === updated.id ? updated : it)) }
}

export function deleteMiss(data: MedicationData, missId: number): MedicationData {
  return { ...data, misses: data.misses.filter(it => it.id !== missId) }
}

/** Marks the tutorial as seen, so it no longer opens on its own. */
export function finishTutorial(data: MedicationData): MedicationData {
  return { ...data, isTutorialDone: true }
}

/**
 * Takes [pills] more from a box (gives them back when negative), keeping any hand correction of its pills left.
 * Its refills' pills left are then counted back from the box: the last one's are the box's, and each earlier
 * one's are the next one's plus that one's amount. By date, time, then id, as an edit can reorder them.
 */
function takingPills(data: MedicationData, boxId: number | null, pills: number): MedicationData {
  const box = data.boxes.find(it => it.id === boxId)
  if (!box) return data
  const pillsLeft = clamp(box.pillsLeft - pills, 0, box.pillsTotal)
  let remaining = pillsLeft
  const remainingById = new Map<number, number>()
  data.refills
    .filter(it => it.boxId === box.id)
    .sort((a, b) => b.date.localeCompare(a.date) || b.time.localeCompare(a.time) || b.id - a.id)
    .forEach(refill => {
      remainingById.set(refill.id, remaining)
      remaining += refill.amount
    })
  // Full again means not started again, so its next first refill opens it anew
  const openDate = pillsLeft < box.pillsTotal ? box.openDate : null
  return withBox(
    {
      ...data,
      refills: data.refills.map(refill => {
        const amountRemaining = remainingById.get(refill.id)
        return amountRemaining === undefined ? refill : { ...refill, amountRemaining }
      }),
    },
    { ...box, pillsLeft, openDate },
  )
}

/**
 * Sets what follows from each prescription's boxes: how many it has and their first and last bought dates.
 * A prescription with every box bought has nothing left on order.
 */
export function withPrescriptionTotals(data: MedicationData): MedicationData {
  return {
    ...data,
    prescriptions: data.prescriptions.map(prescription => {
      const dates = data.boxes.filter(it => it.prescriptionId === prescription.id).map(it => it.boughtDate).sort()
      const totals: Prescription = {
        ...prescription,
        boxesBought: dates.length,
        boughtFirstDate: dates[0] ?? null,
        boughtLastDate: dates[dates.length - 1] ?? null,
      }
      return boxesLeft(totals) <= 0 ? { ...totals, orderedDate: null } : totals
    }),
  }
}

function refill(data: MedicationData, box: Box, wanted: number, now: LocalDateTime) {
  const today = toLocalDate(now)
  const amount = Math.min(wanted, box.pillsLeft)
  if (!canRefill(box) || amount === 0) return data
  const pillsLeft = box.pillsLeft - amount
  const newRefill: Refill = {
    id: nextId(data.refills),
    boxId: box.id,
    prescriptionId: box.prescriptionId,
    date: today,
    time: toLocalTime(now),
    amount,
    amountRemaining: pillsLeft,
    notes: '',
  }
  const openDate = box.openDate ?? (box.pillsLeft === box.pillsTotal ? today : null)
  return withBox({ ...data, refills: [...data.refills, newRefill] }, { ...box, pillsLeft, openDate })
}

function withPrescription(data: MedicationData, updated: Prescription): MedicationData {
  return { ...data, prescriptions: data.prescriptions.map(it => (it.id === updated.id ? updated : it)) }
}

function withBox(data: MedicationData, updated: Box): MedicationData {
  return { ...data, boxes: data.boxes.map(it => (it.id === updated.id ? updated : it)) }
}
