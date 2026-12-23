package com.mediclog.medicationlogger.ui.prescriptions

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediclog.medicationlogger.R
import com.mediclog.medicationlogger.data.Prescription
import com.mediclog.medicationlogger.data.PrescriptionDraft
import com.mediclog.medicationlogger.displayText
import com.mediclog.medicationlogger.ui.AppViewModelProvider
import com.mediclog.medicationlogger.ui.components.CardButton
import com.mediclog.medicationlogger.ui.components.FilterSelector
import com.mediclog.medicationlogger.ui.components.LinkIconButton
import com.mediclog.medicationlogger.ui.components.ListFilter
import com.mediclog.medicationlogger.ui.components.NotesText
import com.mediclog.medicationlogger.ui.components.RecordCard
import com.mediclog.medicationlogger.ui.components.StatusBadge
import com.mediclog.medicationlogger.ui.components.TutorialTarget
import com.mediclog.medicationlogger.ui.components.tutorialTarget
import com.mediclog.medicationlogger.ui.theme.MedicationLoggerTheme
import com.mediclog.medicationlogger.ui.theme.StatusTone
import java.time.LocalDate
import java.time.YearMonth

/** The prescriptions tab with its ViewModel. */
@Composable
fun PrescriptionsRoute(
    focusedPrescriptionId: Long?,
    onOpenBox: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PrescriptionsViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(focusedPrescriptionId) {
        if (focusedPrescriptionId != null) viewModel.setFilter(ListFilter.ALL)
    }
    PrescriptionsScreen(
        state = state,
        focusedPrescriptionId = focusedPrescriptionId,
        onFilterChange = viewModel::setFilter,
        onAddPrescription = viewModel::addPrescription,
        onOrderBoxes = viewModel::orderBoxes,
        onBuyBoxes = viewModel::buyBoxes,
        onEditPrescription = viewModel::editPrescription,
        onDeletePrescription = viewModel::deletePrescription,
        onOpenBox = onOpenBox,
        modifier = modifier,
    )
}

/** The list of prescriptions, with the button for a new one. */
@Composable
fun PrescriptionsScreen(
    state: PrescriptionsUiState,
    focusedPrescriptionId: Long?,
    onFilterChange: (ListFilter) -> Unit,
    onAddPrescription: (PrescriptionDraft) -> Unit,
    onOrderBoxes: (Long) -> Unit,
    onBuyBoxes: (Long, Int, List<YearMonth>) -> Unit,
    onEditPrescription: (Prescription) -> Unit,
    onDeletePrescription: (Long, Boolean) -> Unit,
    onOpenBox: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var isDialogOpen by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var buyingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var buyingCount by rememberSaveable { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val focusedIndex = state.items.indexOfFirst { it.prescription.id == focusedPrescriptionId }
    LaunchedEffect(focusedPrescriptionId, focusedIndex) {
        // The first list item is the header
        if (focusedIndex >= 0) listState.animateScrollToItem(focusedIndex + 1)
    }
    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // Room at the bottom so the floating button doesn't cover the last card
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "header") {
                FilterSelector(
                    filter = state.filter,
                    options = listOf(ListFilter.ACTIVE, ListFilter.ALL),
                    onFilterChange = onFilterChange,
                )
            }
            if (state.items.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(
                            if (state.filter == ListFilter.ACTIVE) {
                                R.string.prescriptions_empty_active
                            } else {
                                R.string.prescriptions_empty_all
                            },
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            items(state.items, key = { it.prescription.id }) { item ->
                PrescriptionCard(
                    item = item,
                    isHighlighted = item.prescription.id == focusedPrescriptionId,
                    onOrderBoxes = { onOrderBoxes(item.prescription.id) },
                    onBuyBoxes = { count ->
                        buyingId = item.prescription.id
                        buyingCount = count
                    },
                    onEdit = { editingId = item.prescription.id },
                    onOpenBox = onOpenBox,
                    modifier = if (item == state.items.first()) {
                        Modifier.tutorialTarget(TutorialTarget.FIRST_PRESCRIPTION)
                    } else {
                        Modifier
                    },
                )
            }
        }
        val newPrescription = stringResource(R.string.prescriptions_new)
        ExtendedFloatingActionButton(
            text = { Text(newPrescription) },
            icon = { Icon(painter = painterResource(R.drawable.ic_add), contentDescription = null) },
            onClick = { isDialogOpen = true },
            // The button's text doesn't reach its merged semantics, so it's spelled out for accessibility services
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .tutorialTarget(TutorialTarget.NEW_PRESCRIPTION)
                .semantics { contentDescription = newPrescription },
        )
    }
    if (isDialogOpen) {
        NewPrescriptionDialog(
            previous = state.previousPrescription,
            onSave = { draft ->
                onAddPrescription(draft)
                isDialogOpen = false
            },
            onDismiss = { isDialogOpen = false },
        )
    }
    state.items.find { it.prescription.id == buyingId }?.let { item ->
        BuyBoxesDialog(
            boxCount = buyingCount,
            firstBoxNumber = item.nextBoxNumber,
            onSave = { expiryDates ->
                onBuyBoxes(item.prescription.id, buyingCount, expiryDates)
                buyingId = null
            },
            onDismiss = { buyingId = null },
        )
    }
    state.items.find { it.prescription.id == editingId }?.let { item ->
        EditPrescriptionDialog(
            prescription = item.prescription,
            hasBoxes = item.boxes.isNotEmpty(),
            onSave = { updated ->
                onEditPrescription(updated)
                editingId = null
            },
            onDelete = { keepBoxes ->
                onDeletePrescription(item.prescription.id, keepBoxes)
                editingId = null
            },
            onDismiss = { editingId = null },
        )
    }
}

@Composable
private fun PrescriptionCard(
    item: PrescriptionItem,
    isHighlighted: Boolean,
    onOrderBoxes: () -> Unit,
    onBuyBoxes: (Int) -> Unit,
    onEdit: () -> Unit,
    onOpenBox: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val prescription = item.prescription
    val statusColors = prescription.status.tone().colors
    RecordCard(modifier = modifier, isHighlighted = isHighlighted, statusColors = statusColors, onEdit = onEdit) {
        Row {
            Text(
                text = stringResource(R.string.prescriptions_prescribed_date, prescription.prescribedDate.displayText()),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            StatusBadge(
                status = stringResource(prescription.status.labelRes()),
                amount = pluralStringResource(
                    R.plurals.prescriptions_boxes_left,
                    prescription.boxesTotal,
                    prescription.boxesLeft,
                    prescription.boxesTotal,
                ),
                currentAmount = prescription.boxesLeft,
                colors = statusColors,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        DetailTable(
            listOfNotNull(
                stringResource(R.string.prescriptions_medication) to prescription.medication,
                stringResource(R.string.prescriptions_prescribed_by) to prescription.prescribedBy,
                stringResource(R.string.pharmacy_label) to prescription.pharmacy,
                stringResource(R.string.prescriptions_per_box) to prescription.pillsPerBox.toString(),
                stringResource(R.string.prescriptions_per_repetition) to
                    boxesAndPills(prescription.boxesPerRepetition, prescription.pillsPerRepetition),
                stringResource(R.string.prescriptions_total) to
                    boxesAndPills(prescription.boxesTotal, prescription.pillsTotal),
                prescription.orderedDate?.let {
                    stringResource(R.string.prescriptions_ordered_date) to it.displayText()
                },
                prescription.boughtFirstDate?.let {
                    stringResource(R.string.prescriptions_bought_first) to it.displayText()
                },
                prescription.boughtLastDate?.let {
                    stringResource(R.string.prescriptions_bought_last) to it.displayText()
                },
            ),
        )
        if (prescription.notes.isNotEmpty()) NotesText(prescription.notes)
        if (item.boxes.isNotEmpty()) {
            Text(
                text = stringResource(R.string.prescriptions_linked_boxes),
                style = MaterialTheme.typography.labelLarge,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                item.boxes.forEach { box ->
                    LinkIconButton(
                        iconRes = R.drawable.ic_box,
                        descriptionRes = R.string.link_open_box,
                        onClick = { onOpenBox(box.id) },
                        label = stringResource(R.string.link_box_number, box.boxNumber),
                    )
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CardButton(onClick = onOrderBoxes, enabled = prescription.canOrder) {
                Text(stringResource(R.string.prescriptions_order))
            }
            // A repetition of one box is the same as Buy 1, so then only that one shows
            val repetitionCount = prescription.nextBoxCount
            if (repetitionCount > 1) {
                CardButton(onClick = { onBuyBoxes(repetitionCount) }, isFilled = true) {
                    Text(stringResource(R.string.prescriptions_buy_count, repetitionCount))
                }
            }
            CardButton(onClick = { onBuyBoxes(1) }, enabled = prescription.canBuy, isFilled = repetitionCount <= 1) {
                Text(stringResource(R.string.prescriptions_buy_count, 1))
            }
        }
    }
}

@Composable
private fun boxesAndPills(boxes: Int, pills: Int) = stringResource(
    R.string.prescriptions_boxes_pills,
    pluralStringResource(R.plurals.prescriptions_box_count, boxes, boxes),
    pluralStringResource(R.plurals.prescriptions_pill_count, pills, pills),
)

/** Labels and their values in two columns, the labels as wide as the widest one, up to half the width. */
@Composable
private fun DetailTable(rows: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    val labelStyle = MaterialTheme.typography.labelLarge
    val textMeasurer = rememberTextMeasurer()
    val widestLabel = remember(rows, labelStyle) {
        rows.maxOfOrNull { textMeasurer.measure(it.first, labelStyle).size.width } ?: 0
    }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val labelWidth = with(LocalDensity.current) { widestLabel.toDp() }.coerceAtMost(maxWidth / 2)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            rows.forEach { (label, value) ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.semantics(mergeDescendants = true) {},
                ) {
                    Text(text = label, style = labelStyle, modifier = Modifier.width(labelWidth).alignByBaseline())
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f).alignByBaseline(),
                    )
                }
            }
        }
    }
}

@StringRes
private fun Prescription.Status.labelRes() = when (this) {
    Prescription.Status.NOT_STARTED -> R.string.prescriptions_status_not_started
    Prescription.Status.ORDERED -> R.string.prescriptions_status_ordered
    Prescription.Status.IN_PROGRESS -> R.string.prescriptions_status_in_progress
    Prescription.Status.FINISHED -> R.string.prescriptions_status_finished
}

private fun Prescription.Status.tone() = when (this) {
    Prescription.Status.NOT_STARTED -> StatusTone.NOT_STARTED
    Prescription.Status.ORDERED -> StatusTone.ORDERED
    Prescription.Status.IN_PROGRESS -> StatusTone.IN_PROGRESS
    Prescription.Status.FINISHED -> StatusTone.FINISHED
}

@Composable
private fun PrescriptionsPreviewContent(state: PrescriptionsUiState) {
    MedicationLoggerTheme {
        Surface {
            PrescriptionsScreen(
                state = state,
                focusedPrescriptionId = null,
                onFilterChange = {},
                onAddPrescription = {},
                onOrderBoxes = {},
                onBuyBoxes = { _, _, _ -> },
                onEditPrescription = {},
                onDeletePrescription = { _, _ -> },
                onOpenBox = {},
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun PrescriptionsScreenPreview() {
    val prescription = Prescription(
        id = 1,
        medication = "Ibuprofen 600 mg",
        prescribedDate = LocalDate.of(2026, 11, 2),
        prescribedBy = "A doctor",
        pharmacy = "Corner pharmacy",
        pillsPerBox = 30,
        boxesPerRepetition = 3,
        boxesTotal = 6,
    )
    PrescriptionsPreviewContent(PrescriptionsUiState(items = listOf(PrescriptionItem(prescription, emptyList(), nextBoxNumber = 1))))
}

@PreviewLightDark
@Composable
private fun PrescriptionsScreenEmptyPreview() {
    PrescriptionsPreviewContent(PrescriptionsUiState())
}
