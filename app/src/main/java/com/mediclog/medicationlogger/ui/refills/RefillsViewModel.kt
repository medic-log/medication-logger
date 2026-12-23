package com.mediclog.medicationlogger.ui.refills

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediclog.medicationlogger.data.Box
import com.mediclog.medicationlogger.data.LotDay
import com.mediclog.medicationlogger.data.MedicationData
import com.mediclog.medicationlogger.data.MedicationMiss
import com.mediclog.medicationlogger.data.MedicationRepository
import com.mediclog.medicationlogger.data.PILLS_PER_WEEK
import com.mediclog.medicationlogger.data.Refill
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** One line of the medication log. */
sealed interface RefillLogEntry {
    val key: String
    val date: LocalDate

    /** A refill, the box it came from, and the most it could be edited up to. */
    data class RefillEntry(
        val refill: Refill,
        val box: Box?,
        val maxAmount: Int,
    ) : RefillLogEntry {
        override val key get() = "refill-${refill.id}"
        override val date get() = refill.date
    }

    /**
     * Cards pasted together, each newest first: [refills] that belong together, either partial ones made one after
     * another on one day that add up to a full week or a single one, and the missed or delayed [doses] taken from them.
     */
    data class RefillGroupEntry(
        val refills: List<RefillEntry>,
        val doses: List<MissEntry> = emptyList(),
    ) : RefillLogEntry {
        val members: List<RefillLogEntry> get() = doses + refills
        override val key get() = "group-${refills.last().refill.id}"
        override val date get() = members.maxOf { it.date }
    }

    /** A missed or delayed dose. */
    data class MissEntry(val miss: MedicationMiss) : RefillLogEntry {
        override val key get() = "miss-${miss.id}"
        override val date get() = miss.date
    }

    /** A debug row: the weekly lot's count at a day's 00:00 and how that day changed it. */
    data class LotDayEntry(val lotDay: LotDay) : RefillLogEntry {
        override val key get() = "lot-${lotDay.date}"
        override val date get() = lotDay.date
    }
}

/** The medication log, newest first, and the pills in the weekly lot. */
data class RefillsUiState(val entries: List<RefillLogEntry> = emptyList(), val lotPills: Int = 0)

/**
 * Lists refills, misses and delays, and registers misses and delays; [isShowingLotDays] puts the weekly lot's
 * day-by-day count between them, for debugging.
 */
class RefillsViewModel(
    private val repository: MedicationRepository,
    private val clock: Clock,
    private val isShowingLotDays: Boolean = false,
) : ViewModel() {
    val uiState: StateFlow<RefillsUiState> = repository.shownData
        .map(::toUiState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, toUiState(repository.shownData.value))

    fun logMiss(kind: MedicationMiss.Kind, time: LocalTime? = null) = repository.logMiss(kind, time)

    /** The time now, to the minute, that new and edited delays start from. */
    fun currentTime(): LocalTime = LocalTime.now(clock).truncatedTo(ChronoUnit.MINUTES)

    fun editRefill(updated: Refill) = repository.editRefill(updated)

    fun deleteRefill(refillId: Long) = repository.deleteRefill(refillId)

    fun editMiss(updated: MedicationMiss) = repository.editMiss(updated)

    fun deleteMiss(missId: Long) = repository.deleteMiss(missId)

    private fun toUiState(data: MedicationData): RefillsUiState {
        val boxes = data.boxes.associateBy { it.id }
        // By date, time, then id, as an edited date can put a refill out of id order, and grouping follows the days
        val refills = data.refills.sortedWith(compareBy({ it.date }, { it.time }, { it.id })).map { refill ->
            val box = boxes[refill.boxId]
            RefillLogEntry.RefillEntry(refill, box, maxAmount = refill.amount + (box?.pillsLeft ?: 0))
        }
        val refillEntries = groupingFullWeeks(refills)
        // A dose is its day's pill, so as in lotPills it belongs to the last refill made before that day's pill time;
        // until there's one, it stands alone. By date, then id, as dates can be edited.
        val pillTime = data.reminderSettings.pillTime
        val dosesByRefill = data.misses.sortedWith(compareBy({ it.date }, { it.id }))
            .map { RefillLogEntry.MissEntry(it) }
            .groupBy { dose -> refillEntries.indexOfLast { it.madeAt() < dose.date.atTime(pillTime) } }
        val stacked = refillEntries.mapIndexed { index, entry ->
            val doses = dosesByRefill[index].orEmpty().asReversed()
            when {
                doses.isEmpty() -> entry
                entry is RefillLogEntry.RefillGroupEntry -> entry.copy(doses = doses)
                entry is RefillLogEntry.RefillEntry -> RefillLogEntry.RefillGroupEntry(listOf(entry), doses)
                else -> entry
            }
        }
        val alone = dosesByRefill[-1].orEmpty().asReversed()
        val now = LocalDateTime.now(clock)
        // A day's row is its 00:00, so it goes below the day's cards
        val lotDays = if (isShowingLotDays) data.lotDays(now).map { RefillLogEntry.LotDayEntry(it) } else emptyList()
        return RefillsUiState(
            // A stable sort, so on the first refill's day its doses, whose pill came first, stay below it
            entries = (stacked.asReversed() + alone + lotDays.asReversed()).sortedByDescending { it.date },
            lotPills = data.lotPills(now),
        )
    }

    // When the entry's newest refill was made; before doses are stacked, an entry holds only refills
    private fun RefillLogEntry.madeAt(): LocalDateTime = when (this) {
        is RefillLogEntry.RefillEntry -> refill.date.atTime(refill.time)
        is RefillLogEntry.RefillGroupEntry -> refills.first().madeAt()
        is RefillLogEntry.MissEntry -> miss.date.atStartOfDay()
        is RefillLogEntry.LotDayEntry -> lotDay.date.atStartOfDay()
    }

    private fun groupingFullWeeks(refills: List<RefillLogEntry.RefillEntry>): List<RefillLogEntry> {
        val entries = mutableListOf<RefillLogEntry>()
        var start = 0
        while (start < refills.size) {
            val week = fullWeekFrom(refills, start)
            if (week == null) {
                entries += refills[start]
                start++
            } else {
                entries += RefillLogEntry.RefillGroupEntry(week.asReversed())
                start += week.size
            }
        }
        return entries
    }

    private fun fullWeekFrom(
        refills: List<RefillLogEntry.RefillEntry>,
        start: Int,
    ): List<RefillLogEntry.RefillEntry>? {
        var pills = 0
        for (end in start until refills.size) {
            val refill = refills[end].refill
            if (!refill.isPartial || refill.date != refills[start].date) return null
            pills += refill.amount
            if (pills == PILLS_PER_WEEK) return refills.subList(start, end + 1).takeIf { it.size > 1 }
            if (pills > PILLS_PER_WEEK) return null
        }
        return null
    }
}
