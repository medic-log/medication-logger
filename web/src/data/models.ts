// The records, as in the Android app's data/ (Prescription, Box, Refill, MedicationMiss, ReminderSettings), with
// their computed properties as functions. Field names and enum values are the ones its JSON uses.
import type { DayOfWeek, LocalDate, LocalTime, UtcOffset, YearMonth } from './time'

/** Where the prescription is in its life, from nothing bought to everything bought. */
export type PrescriptionStatus = 'NOT_STARTED' | 'ORDERED' | 'IN_PROGRESS' | 'FINISHED'

/**
 * A prescription of boxesTotal boxes, bought one at a time or a repetition of boxesPerRepetition at once,
 * with the user's notes. boxesBought and the bought dates follow from its boxes (MedicationData keeps them so).
 */
export interface Prescription {
  id: number
  medication: string
  prescribedDate: LocalDate
  prescribedBy: string
  pharmacy: string
  pillsPerBox: number
  boxesPerRepetition: number
  boxesTotal: number
  orderedDate: LocalDate | null
  boughtFirstDate: LocalDate | null
  boughtLastDate: LocalDate | null
  boxesBought: number
  notes: string
}

export function prescriptionStatus(p: Prescription): PrescriptionStatus {
  if (p.boxesBought === p.boxesTotal) return 'FINISHED'
  if (p.orderedDate !== null) return 'ORDERED'
  if (p.boxesBought > 0) return 'IN_PROGRESS'
  return 'NOT_STARTED'
}

export const pillsPerRepetition = (p: Prescription) => p.pillsPerBox * p.boxesPerRepetition
export const prescriptionPillsTotal = (p: Prescription) => p.pillsPerBox * p.boxesTotal
export const boxesLeft = (p: Prescription) => p.boxesTotal - p.boxesBought
/** Boxes a repetition buys: a full one, or the boxes left when fewer are. */
export const nextBoxCount = (p: Prescription) => Math.min(p.boxesPerRepetition, boxesLeft(p))
export const isPrescriptionActive = (p: Prescription) => prescriptionStatus(p) !== 'FINISHED'
export const canOrder = (p: Prescription) => boxesLeft(p) > 0 && prescriptionStatus(p) !== 'ORDERED'
export const canBuy = (p: Prescription) => boxesLeft(p) > 0

/** What the user enters for a new prescription. */
export interface PrescriptionDraft {
  medication: string
  prescribedBy: string
  pharmacy: string
  pillsPerBox: number
  boxesPerRepetition: number
  boxesTotal: number
}

/** How much of the box is used, or that it's saved as extra. */
export type BoxStatus = 'NOT_STARTED' | 'IN_PROGRESS' | 'FINISHED' | 'EXTRA'

/**
 * A box of pills bought with a prescription; prescriptionId is null once that's deleted.
 * Notes are the user's, such as what an extra box is kept for.
 */
export interface Box {
  id: number
  prescriptionId: number | null
  boxNumber: number
  boughtDate: LocalDate
  pillsLeft: number
  pillsTotal: number
  isExtra: boolean
  openDate: LocalDate | null
  expiryDate: YearMonth | null
  notes: string
}


export function boxStatus(box: Box): BoxStatus {
  if (box.isExtra) return 'EXTRA'
  if (box.pillsLeft === 0) return 'FINISHED'
  if (box.pillsLeft === box.pillsTotal) return 'NOT_STARTED'
  return 'IN_PROGRESS'
}

export const isBoxActive = (box: Box) => ['NOT_STARTED', 'IN_PROGRESS'].includes(boxStatus(box))
export const canRefill = isBoxActive
export const canSaveAsExtra = isBoxActive

/**
 * Pills moved from a box for the week's doses on date at time, with the user's notes;
 * a link is null once what it points to is deleted.
 */
export interface Refill {
  id: number
  boxId: number | null
  prescriptionId: number | null
  date: LocalDate
  time: LocalTime
  amount: number
  amountRemaining: number
  notes: string
}

/** What went wrong with the dose. */
export type MissKind = 'MISSED' | 'DELAYED' | 'LOST'

/** A dose that was missed, taken late or lost; a delayed one keeps the time it was taken, if known. */
export interface MedicationMiss {
  id: number
  date: LocalDate
  kind: MissKind
  time: LocalTime | null
}

/** Pills it changes the weekly lot by: a missed dose's pill stays in it, a lost one takes another from it. */
export const lotChange = (miss: MedicationMiss) => ({ MISSED: 1, DELAYED: 0, LOST: -1 })[miss.kind]

/** The user's reminder configuration. Every reminder starts on. */
export interface ReminderSettings {
  isRefillEnabled: boolean
  refillDay: DayOfWeek
  refillTime: LocalTime
  isPickupEnabled: boolean
  pickupDaysAfterOrder: number
  isRunOutEnabled: boolean
  runOutDaysBefore: number
  isPillEnabled: boolean
  pillTime: LocalTime
  isExpiryEnabled: boolean
  expiryDaysBefore: number
  /**
   * The device's offset from UTC when the times were set, null only in data saved before it was kept; reminders then
   * follow the device's.
   */
  utcOffset: UtcOffset | null
}

export const DEFAULT_REMINDER_SETTINGS: ReminderSettings = {
  isRefillEnabled: true,
  refillDay: 'SUNDAY',
  refillTime: '20:00',
  isPickupEnabled: true,
  pickupDaysAfterOrder: 4,
  isRunOutEnabled: true,
  runOutDaysBefore: 14,
  isPillEnabled: true,
  pillTime: '08:00',
  isExpiryEnabled: true,
  expiryDaysBefore: 60,
  utcOffset: null,
}

export const hasAnyEnabled = (s: ReminderSettings) =>
  s.isRefillEnabled || s.isPickupEnabled || s.isRunOutEnabled || s.isPillEnabled || s.isExpiryEnabled

/** The reminders the app can send, in the Android app's order. */
export const REMINDER_KINDS = ['REFILL', 'PICKUP', 'RUN_OUT', 'PILL', 'EXPIRY'] as const
export type ReminderKind = (typeof REMINDER_KINDS)[number]

/** How dates are shown: in one of the fixed orders, or as the app's language writes them, as DateStyle. */
export const DATE_STYLES = ['YEAR_MONTH_DAY', 'DAY_MONTH_YEAR', 'MONTH_DAY_YEAR', 'LANGUAGE'] as const
export type DateStyle = (typeof DATE_STYLES)[number]
