package com.mediclog.medicationlogger.ui.refills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediclog.medicationlogger.R
import com.mediclog.medicationlogger.data.Box
import com.mediclog.medicationlogger.data.LotDay
import com.mediclog.medicationlogger.data.MedicationMiss
import com.mediclog.medicationlogger.data.Refill
import com.mediclog.medicationlogger.displayName
import com.mediclog.medicationlogger.displayText
import com.mediclog.medicationlogger.shortName
import com.mediclog.medicationlogger.ui.AppViewModelProvider
import com.mediclog.medicationlogger.ui.components.LinkIconButton
import com.mediclog.medicationlogger.ui.components.NotesText
import com.mediclog.medicationlogger.ui.components.RecordCard
import com.mediclog.medicationlogger.ui.components.TimePickerDialog
import com.mediclog.medicationlogger.ui.components.TutorialTarget
import com.mediclog.medicationlogger.ui.components.outlinedBorder
import com.mediclog.medicationlogger.ui.components.outlinedButtonColors
import com.mediclog.medicationlogger.ui.components.tutorialTarget
import com.mediclog.medicationlogger.ui.theme.DebugPink
import com.mediclog.medicationlogger.ui.theme.MedicationLoggerTheme
import java.time.LocalDate
import java.time.LocalTime

private val DOSE_BUTTONS_MAX_WIDTH = 480.dp

/** The refills tab with its ViewModel. */
@Composable
fun RefillsRoute(
    onOpenPrescription: (Long) -> Unit,
    onOpenBox: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: RefillsViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    RefillsScreen(
        state = state,
        onLogMiss = viewModel::logMiss,
        currentTime = viewModel::currentTime,
        onEditRefill = viewModel::editRefill,
        onDeleteRefill = viewModel::deleteRefill,
        onEditMiss = viewModel::editMiss,
        onDeleteMiss = viewModel::deleteMiss,
        onOpenPrescription = onOpenPrescription,
        onOpenBox = onOpenBox,
        modifier = modifier,
    )
}

/** The log of refills, misses and delays. */
@Composable
fun RefillsScreen(
    state: RefillsUiState,
    onLogMiss: (MedicationMiss.Kind, LocalTime?) -> Unit,
    currentTime: () -> LocalTime,
    onEditRefill: (Refill) -> Unit,
    onDeleteRefill: (Long) -> Unit,
    onEditMiss: (MedicationMiss) -> Unit,
    onDeleteMiss: (Long) -> Unit,
    onOpenPrescription: (Long) -> Unit,
    onOpenBox: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var editingKey by rememberSaveable { mutableStateOf<String?>(null) }
    var isPickingDelayTime by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "header") {
            Column(
                modifier = Modifier.fillMaxWidth().tutorialTarget(TutorialTarget.DOSE_LOG),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DoseLogButtons(
                    onLogMissed = { onLogMiss(MedicationMiss.Kind.MISSED, null) },
                    onLogDelayed = { isPickingDelayTime = true },
                    onLogLost = { onLogMiss(MedicationMiss.Kind.LOST, null) },
                )
                val message = pluralStringResource(R.plurals.refills_lot_pills, state.lotPills, state.lotPills)
                Text(
                    text = buildAnnotatedString {
                        append(message)
                        val pills = state.lotPills.toString()
                        val start = message.indexOf(pills)
                        if (start >= 0) addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, start + pills.length)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (state.entries.isEmpty()) {
            item(key = "empty") {
                Text(text = stringResource(R.string.refills_empty), style = MaterialTheme.typography.bodyLarge)
            }
        }
        val firstCard = state.entries.firstOrNull { it !is RefillLogEntry.LotDayEntry }
        items(state.entries, key = { it.key }) { entry ->
            val target = if (entry == firstCard) {
                Modifier.tutorialTarget(TutorialTarget.FIRST_REFILL)
            } else {
                Modifier
            }
            when (entry) {
                is RefillLogEntry.RefillEntry -> RefillCard(
                    entry = entry,
                    onOpenPrescription = onOpenPrescription,
                    onOpenBox = onOpenBox,
                    onEdit = { editingKey = entry.key },
                    modifier = target,
                )
                is RefillLogEntry.RefillGroupEntry -> RefillGroupCard(
                    group = entry,
                    onOpenPrescription = onOpenPrescription,
                    onOpenBox = onOpenBox,
                    onEdit = { editingKey = it },
                    modifier = target,
                )
                is RefillLogEntry.MissEntry -> MissCard(
                    miss = entry.miss,
                    onEdit = { editingKey = entry.key },
                    modifier = target,
                )
                is RefillLogEntry.LotDayEntry -> LotDayRow(entry.lotDay)
            }
        }
    }
    if (isPickingDelayTime) {
        TimePickerDialog(
            time = currentTime(),
            title = stringResource(R.string.refills_delayed_time_dialog_title),
            onConfirm = {
                onLogMiss(MedicationMiss.Kind.DELAYED, it)
                isPickingDelayTime = false
            },
            onDismiss = { isPickingDelayTime = false },
        )
    }
    val allEntries = state.entries.flatMap { if (it is RefillLogEntry.RefillGroupEntry) it.members else listOf(it) }
    when (val entry = allEntries.find { it.key == editingKey }) {
        is RefillLogEntry.RefillEntry -> EditRefillDialog(
            refill = entry.refill,
            maxAmount = entry.maxAmount,
            hasBox = entry.box != null,
            onSave = { updated ->
                onEditRefill(updated)
                editingKey = null
            },
            onDelete = {
                onDeleteRefill(entry.refill.id)
                editingKey = null
            },
            onDismiss = { editingKey = null },
        )
        is RefillLogEntry.MissEntry -> EditMissDialog(
            miss = entry.miss,
            defaultTime = currentTime(),
            onSave = { updated ->
                onEditMiss(updated)
                editingKey = null
            },
            onDelete = {
                onDeleteMiss(entry.miss.id)
                editingKey = null
            },
            onDismiss = { editingKey = null },
        )
        is RefillLogEntry.RefillGroupEntry, is RefillLogEntry.LotDayEntry, null -> Unit
    }
}

// Pasted together, sandwich style: only the outer corners of the stack are round
/** "Log dose:" above its buttons, which share a row evenly so that each label fits on one line. */
@Composable
private fun DoseLogButtons(
    onLogMissed: () -> Unit,
    onLogDelayed: () -> Unit,
    onLogLost: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val buttons = listOf(
        R.string.refills_log_missed to onLogMissed,
        R.string.refills_log_delayed to onLogDelayed,
        R.string.refills_log_lost to onLogLost,
    )
    Column(
        modifier = modifier.widthIn(max = DOSE_BUTTONS_MAX_WIDTH).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.refills_log_dose), style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons.forEach { (label, onClick) ->
                OutlinedButton(
                    onClick = onClick,
                    modifier = Modifier.weight(1f),
                    border = outlinedBorder(),
                    colors = outlinedButtonColors(),
                    contentPadding = ButtonDefaults.TextButtonContentPadding,
                ) {
                    Text(stringResource(label), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun RefillGroupCard(
    group: RefillLogEntry.RefillGroupEntry,
    onOpenPrescription: (Long) -> Unit,
    onOpenBox: (Long) -> Unit,
    onEdit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cornerShape = MaterialTheme.shapes.medium
    Column(modifier = modifier.fillMaxWidth()) {
        val members = group.members
        members.forEachIndexed { index, member ->
            if (index > 0) HorizontalDivider()
            val shape = cornerShape.copy(
                topStart = if (index == 0) cornerShape.topStart else ZeroCornerSize,
                topEnd = if (index == 0) cornerShape.topEnd else ZeroCornerSize,
                bottomStart = if (index == members.lastIndex) cornerShape.bottomStart else ZeroCornerSize,
                bottomEnd = if (index == members.lastIndex) cornerShape.bottomEnd else ZeroCornerSize,
            )
            when (member) {
                is RefillLogEntry.RefillEntry -> RefillCard(
                    entry = member,
                    onOpenPrescription = onOpenPrescription,
                    onOpenBox = onOpenBox,
                    onEdit = { onEdit(member.key) },
                    shape = shape,
                )
                is RefillLogEntry.MissEntry -> MissCard(
                    miss = member.miss,
                    onEdit = { onEdit(member.key) },
                    shape = shape,
                    isCounted = true,
                )
                is RefillLogEntry.RefillGroupEntry, is RefillLogEntry.LotDayEntry -> Unit
            }
        }
    }
}

@Composable
private fun RefillCard(
    entry: RefillLogEntry.RefillEntry,
    onOpenPrescription: (Long) -> Unit,
    onOpenBox: (Long) -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = CardDefaults.shape,
) {
    val refill = entry.refill
    val openPrescription = refill.prescriptionId?.let { id -> { onOpenPrescription(id) } }
    val openBox = refill.boxId?.let { id -> { onOpenBox(id) } }
    RecordCard(modifier = modifier, onEdit = onEdit, shape = shape) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${refill.date.displayText()} ${refill.time} (${refill.date.dayOfWeek.shortName()})",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            if (refill.isPartial) PartialBadge(modifier = Modifier.padding(start = 8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = pluralStringResource(R.plurals.refills_pills, refill.amount, refill.amount),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (openBox != null) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.refills_box,
                            refill.amountRemaining,
                            entry.box?.displayName().orEmpty(),
                            refill.amountRemaining,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            LinkIconButton(
                iconRes = R.drawable.ic_prescription,
                descriptionRes = if (openPrescription != null) {
                    R.string.link_open_prescription
                } else {
                    R.string.link_prescription_deleted
                },
                onClick = openPrescription,
            )
            LinkIconButton(
                iconRes = R.drawable.ic_box,
                descriptionRes = if (openBox != null) R.string.link_open_box else R.string.link_box_deleted,
                onClick = openBox,
                modifier = Modifier.padding(start = 4.dp),
                label = entry.box?.boxNumber?.let { stringResource(R.string.link_box_number, it) },
            )
        }
        if (refill.notes.isNotEmpty()) NotesText(refill.notes)
    }
}

@Composable
private fun PartialBadge(modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = CircleShape,
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.refills_partial),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun MissCard(
    miss: MedicationMiss,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = CardDefaults.shape,
    isCounted: Boolean = false,
) {
    RecordCard(modifier = modifier, isSubdued = true, onEdit = onEdit, shape = shape) {
        Text(text = miss.date.displayText(), style = MaterialTheme.typography.titleMedium)
        Text(
            text = stringResource(
                when (miss.kind) {
                    MedicationMiss.Kind.MISSED -> R.string.refills_missed
                    MedicationMiss.Kind.DELAYED -> R.string.refills_delayed
                    MedicationMiss.Kind.LOST -> R.string.refills_lost
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        miss.time?.let {
            Text(
                text = stringResource(R.string.refills_delayed_time, it.toString()),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        // As the refill's pills: a missed dose needed one less, a lost one one more
        val pillText = when (miss.lotChange) {
            1 -> R.string.refills_missed_pill
            -1 -> R.string.refills_lost_pill
            else -> null
        }
        if (isCounted && pillText != null) {
            Text(
                text = stringResource(pillText),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// A debug row, so in English only. Like the log, it runs from the bottom up: "<date> 00:00 · count=N", then above it
// each change the day made, with the pills after it
@Composable
private fun LotDayRow(lotDay: LotDay, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        lotDay.changes.asReversed().forEach { change ->
            Text(
                text = lotChangeText(change),
                style = MaterialTheme.typography.bodySmall,
                color = DebugPink,
            )
        }
        Text(
            text = "${lotDay.date.displayText()} 00:00 · count=${lotDay.startPills}",
            style = MaterialTheme.typography.labelMedium,
            color = DebugPink,
        )
    }
}

/** For example "21:00 pill −1, missed +1 → 3". */
private fun lotChangeText(change: LotDay.Change): String {
    val parts = listOf("refill" to change.refill, "pill" to change.pill, "missed" to change.missed, "lost" to change.lost)
        .filter { it.second != 0 }
        .joinToString(", ") { (name, pills) -> "$name ${if (pills > 0) "+$pills" else "−${-pills}"}" }
    return listOfNotNull(change.time?.toString(), parts, "→ ${change.pillsAfter}").joinToString(" ")
}

@Composable
private fun RefillsPreviewContent(state: RefillsUiState) {
    MedicationLoggerTheme {
        Surface {
            RefillsScreen(
                state = state,
                onLogMiss = { _, _ -> },
                currentTime = { LocalTime.of(12, 0) },
                onEditRefill = {},
                onDeleteRefill = {},
                onEditMiss = {},
                onDeleteMiss = {},
                onOpenPrescription = {},
                onOpenBox = {},
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun RefillsScreenPreview() {
    val date = LocalDate.of(2026, 11, 2)
    RefillsPreviewContent(
        RefillsUiState(
            listOf(
                RefillLogEntry.MissEntry(MedicationMiss(1, date, MedicationMiss.Kind.DELAYED, LocalTime.of(10, 30))),
                RefillLogEntry.RefillGroupEntry(
                    listOf(
                        RefillLogEntry.RefillEntry(Refill(2, 2, 1, date, LocalTime.of(20, 0), 3, 27), Box(2, 1, 2, date, 27, 30), 3),
                        RefillLogEntry.RefillEntry(Refill(1, 1, 1, date, LocalTime.of(19, 30), 4, 0), Box(1, 1, 1, date, 0, 30), 4),
                    ),
                    listOf(RefillLogEntry.MissEntry(MedicationMiss(2, date, MedicationMiss.Kind.MISSED))),
                ),
                RefillLogEntry.LotDayEntry(
                    LotDay(
                        date,
                        startPills = 1,
                        changes = listOf(
                            LotDay.Change(LocalTime.of(9, 0), pill = -1, missed = 1, pillsAfter = 1),
                            LotDay.Change(LocalTime.of(19, 30), refill = 4, pillsAfter = 5),
                            LotDay.Change(LocalTime.of(20, 0), refill = 3, pillsAfter = 8),
                        ),
                    ),
                ),
            ),
        ),
    )
}

@PreviewLightDark
@Composable
private fun RefillsScreenEmptyPreview() {
    RefillsPreviewContent(RefillsUiState())
}
