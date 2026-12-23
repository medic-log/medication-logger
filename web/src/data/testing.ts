// Helpers for the ported tests: a fluent wrapper over the data actions, so tests read like the Kotlin ones.
import * as a from './MedicationData'
import type { MedicationData } from './MedicationData'
import type { MedicationRepository } from './MedicationRepository'
import type { MedicationMiss, MissKind, Prescription, PrescriptionDraft, Box, Refill, ReminderSettings } from './models'
import { DEFAULT_REMINDER_SETTINGS, nextBoxCount } from './models'
import type { LocalDate, LocalDateTime, LocalTime, YearMonth } from './time'

/** Reminder settings with nothing on, as every reminder starts on. */
export const ALL_REMINDERS_OFF: ReminderSettings = {
  ...DEFAULT_REMINDER_SETTINGS,
  isRefillEnabled: false,
  isPickupEnabled: false,
  isRunOutEnabled: false,
  isPillEnabled: false,
  isExpiryEnabled: false,
}

export function draftOf(
  medication: string,
  prescribedBy: string,
  pharmacy: string,
  pillsPerBox: number,
  boxesPerRepetition: number,
  boxesTotal: number,
): PrescriptionDraft {
  return { medication, prescribedBy, pharmacy, pillsPerBox, boxesPerRepetition, boxesTotal }
}

function nextBoxCountOf(prescriptions: Prescription[], id: number) {
  const prescription = prescriptions.find(it => it.id === id)
  return prescription ? nextBoxCount(prescription) : 0
}

/** Buys the prescription's next repetition of boxes, as its card's Buy N button does. */
export function buyRepetition(repository: MedicationRepository, id: number, dates: YearMonth[] = []) {
  repository.buyBoxes(id, nextBoxCountOf(repository.getState().data.prescriptions, id), dates)
}

export class D {
  constructor(readonly data: MedicationData = a.emptyData()) {}
  static of(overrides: Partial<MedicationData> = {}) {
    return new D(a.emptyData(overrides))
  }
  addPrescription = (draft: PrescriptionDraft, today: LocalDate) => new D(a.addPrescription(this.data, draft, today))
  orderBoxes = (id: number, today: LocalDate) => new D(a.orderBoxes(this.data, id, today))
  buyBoxes = (id: number, count: number, today: LocalDate, dates: YearMonth[] = []) =>
    new D(a.buyBoxes(this.data, id, count, today, dates))
  /** Buys the prescription's next repetition of boxes, as its card's Buy N button does. */
  buyRepetition = (id: number, today: LocalDate, dates: YearMonth[] = []) =>
    this.buyBoxes(id, nextBoxCountOf(this.data.prescriptions, id), today, dates)
  refillWeekly = (boxId: number, now: LocalDateTime) => new D(a.refillWeekly(this.data, boxId, now))
  refillPartial = (boxId: number, now: LocalDateTime) => new D(a.refillPartial(this.data, boxId, now))
  saveAsExtra = (boxId: number) => new D(a.saveAsExtra(this.data, boxId))
  backToInventory = (boxId: number) => new D(a.backToInventory(this.data, boxId))
  logMiss = (kind: MissKind, now: LocalDateTime, time: LocalTime | null = null) =>
    new D(a.logMiss(this.data, kind, now, time))
  editPrescription = (updated: Prescription) => new D(a.editPrescription(this.data, updated))
  deletePrescription = (id: number, keepBoxes = false) => new D(a.deletePrescription(this.data, id, keepBoxes))
  editBox = (updated: Box) => new D(a.editBox(this.data, updated))
  deleteBox = (id: number, keepRefills = false) => new D(a.deleteBox(this.data, id, keepRefills))
  editRefill = (updated: Refill) => new D(a.editRefill(this.data, updated))
  deleteRefill = (id: number) => new D(a.deleteRefill(this.data, id))
  editMiss = (updated: MedicationMiss) => new D(a.editMiss(this.data, updated))
  deleteMiss = (id: number) => new D(a.deleteMiss(this.data, id))
  finishTutorial = () => new D(a.finishTutorial(this.data))
  lotPills = (now: LocalDateTime) => a.lotPills(this.data, now)
  lotDays = (now: LocalDateTime) => a.lotDays(this.data, now)
  pendingRefillAmount = (now: LocalDateTime) => a.pendingRefillAmount(this.data, now)
  get prescriptions() { return this.data.prescriptions }
  get boxes() { return this.data.boxes }
  get refills() { return this.data.refills }
  get misses() { return this.data.misses }
}
