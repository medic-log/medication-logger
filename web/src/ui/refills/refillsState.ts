import { type LotDay, type MedicationData, PILLS_PER_WEEK, isPartial, lotDays, lotPills } from '../../data/MedicationData'
import type { Box, MedicationMiss, Refill } from '../../data/models'
import { type LocalDate, type LocalDateTime, atTime } from '../../data/time'

/** A refill, the box it came from, and the most it could be edited up to. */
export interface RefillEntry {
  type: 'refill'
  key: string
  date: LocalDate
  refill: Refill
  box: Box | null
  maxAmount: number
}

/** A missed or delayed dose. */
export interface MissEntry {
  type: 'miss'
  key: string
  date: LocalDate
  miss: MedicationMiss
}

/**
 * Cards pasted together, each newest first: refills that belong together, either partial ones made one after
 * another on one day that add up to a full week or a single one, and the missed or delayed doses taken from them.
 */
export interface RefillGroupEntry {
  type: 'group'
  key: string
  date: LocalDate
  refills: RefillEntry[]
  doses: MissEntry[]
  members: (RefillEntry | MissEntry)[]
}

/** A debug row: the weekly lot's count at a day's 00:00 and how that day changed it. */
export interface LotDayEntry {
  type: 'lot'
  key: string
  date: LocalDate
  lotDay: LotDay
}

/** One line of the medication log. */
export type RefillLogEntry = RefillEntry | MissEntry | RefillGroupEntry | LotDayEntry

/** The medication log, newest first, and the pills in the weekly lot. */
export interface RefillsUiState {
  entries: RefillLogEntry[]
  lotPills: number
}

const maxDate = (dates: LocalDate[]) => dates.reduce((a, b) => (b > a ? b : a))

export function groupEntry(refills: RefillEntry[], doses: MissEntry[] = []): RefillGroupEntry {
  const members = [...doses, ...refills]
  return {
    type: 'group',
    key: `group-${refills.at(-1)!.refill.id}`,
    date: maxDate(members.map(it => it.date)),
    refills,
    doses,
    members,
  }
}

// When the entry's newest refill was made; before doses are stacked, an entry holds only refills
function madeAt(entry: RefillEntry | RefillGroupEntry): LocalDateTime {
  const refill = entry.type === 'group' ? entry.refills[0].refill : entry.refill
  return atTime(refill.date, refill.time)
}

function missEntry(miss: MedicationMiss): MissEntry {
  return { type: 'miss', key: `miss-${miss.id}`, date: miss.date, miss }
}

/**
 * The state of the refills tab, as RefillsViewModel works it out; isShowingLotDays puts the weekly lot's day-by-day
 * count between the entries, for debugging.
 */
export function refillsUiState(data: MedicationData, now: LocalDateTime, isShowingLotDays = false): RefillsUiState {
  const boxes = new Map(data.boxes.map(it => [it.id, it]))
  // By date, time, then id, as an edited date can put a refill out of id order, and grouping follows the days
  const sorted = [...data.refills].sort((a, b) => a.date.localeCompare(b.date) || a.time.localeCompare(b.time) || a.id - b.id)
  const refills: RefillEntry[] = sorted.map(refill => {
    const box = refill.boxId === null ? undefined : boxes.get(refill.boxId)
    return {
      type: 'refill',
      key: `refill-${refill.id}`,
      date: refill.date,
      refill,
      box: box ?? null,
      maxAmount: refill.amount + (box?.pillsLeft ?? 0),
    }
  })
  const refillEntries = groupingFullWeeks(refills)
  // A dose is its day's pill, so as in lotPills it belongs to the last refill made before that day's pill time;
  // until there's one, it stands alone. By date, then id, as dates can be edited.
  const pillTime = data.reminderSettings.pillTime
  const dosesByRefill = new Map<number, MissEntry[]>()
  const misses = [...data.misses].sort((a, b) => a.date.localeCompare(b.date) || a.id - b.id)
  for (const dose of misses.map(missEntry)) {
    let index = -1
    refillEntries.forEach((entry, i) => {
      if (madeAt(entry) < atTime(dose.date, pillTime)) index = i
    })
    dosesByRefill.set(index, [...(dosesByRefill.get(index) ?? []), dose])
  }
  const stacked = refillEntries.map((entry, index): RefillLogEntry => {
    const doses = [...(dosesByRefill.get(index) ?? [])].reverse()
    if (doses.length === 0) return entry
    return entry.type === 'group' ? groupEntry(entry.refills, doses) : groupEntry([entry], doses)
  })
  const alone = [...(dosesByRefill.get(-1) ?? [])].reverse()
  // A day's row is its 00:00, so it goes below the day's cards
  const lotRows: LotDayEntry[] = isShowingLotDays
    ? lotDays(data, now).map(lotDay => ({ type: 'lot', key: `lot-${lotDay.date}`, date: lotDay.date, lotDay }))
    : []
  return {
    // A stable sort, newest first, as Kotlin's sortedByDescending, so on the first refill's day its doses, whose pill
    // came first, stay below it
    entries: [...stacked.reverse(), ...alone, ...lotRows.reverse()].sort((a, b) => b.date.localeCompare(a.date)),
    lotPills: lotPills(data, now),
  }
}

function groupingFullWeeks(refills: RefillEntry[]): (RefillEntry | RefillGroupEntry)[] {
  const entries: (RefillEntry | RefillGroupEntry)[] = []
  let start = 0
  while (start < refills.length) {
    const week = fullWeekFrom(refills, start)
    if (week === null) {
      entries.push(refills[start])
      start++
    } else {
      entries.push(groupEntry([...week].reverse()))
      start += week.length
    }
  }
  return entries
}

function fullWeekFrom(refills: RefillEntry[], start: number): RefillEntry[] | null {
  let pills = 0
  for (let end = start; end < refills.length; end++) {
    const refill = refills[end].refill
    if (!isPartial(refill) || refill.date !== refills[start].refill.date) return null
    pills += refill.amount
    if (pills === PILLS_PER_WEEK) return end > start ? refills.slice(start, end + 1) : null
    if (pills > PILLS_PER_WEEK) return null
  }
  return null
}
