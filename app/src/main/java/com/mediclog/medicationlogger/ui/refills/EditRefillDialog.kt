package com.mediclog.medicationlogger.ui.refills

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.mediclog.medicationlogger.R
import com.mediclog.medicationlogger.data.Refill
import com.mediclog.medicationlogger.ui.components.DialogField
import com.mediclog.medicationlogger.ui.components.DialogNotesField
import com.mediclog.medicationlogger.ui.components.RecordEditDialog
import com.mediclog.medicationlogger.ui.components.TimeSelector
import com.mediclog.medicationlogger.ui.components.dateOrNull
import com.mediclog.medicationlogger.ui.components.positiveCountOrNull
import com.mediclog.medicationlogger.ui.theme.MedicationLoggerTheme
import java.time.LocalDate
import java.time.LocalTime

/**
 * Edits a [refill] by hand, up to [maxAmount] pills, or deletes it. What's left in its box, shown when [hasBox], and
 * whether it's partial follow from the amount, so they're shown as it's typed rather than edited.
 */
@Composable
fun EditRefillDialog(
    refill: Refill,
    maxAmount: Int,
    hasBox: Boolean,
    onSave: (Refill) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var date by rememberSaveable { mutableStateOf(refill.date.toString()) }
    var amount by rememberSaveable { mutableStateOf(refill.amount.toString()) }
    var time by rememberSaveable { mutableStateOf(refill.time) }
    var notes by rememberSaveable { mutableStateOf(refill.notes) }

    val parsedDate = date.dateOrNull()
    val parsedAmount = amount.positiveCountOrNull()?.takeIf { it <= maxAmount }
    val updated = if (parsedDate != null && parsedAmount != null) {
        refill.copy(date = parsedDate, time = time, amount = parsedAmount, notes = notes)
    } else {
        null
    }
    // Until the amount is valid, what it was
    val shown = refill.copy(amount = parsedAmount ?: refill.amount)

    RecordEditDialog(
        title = stringResource(R.string.edit_refill_title),
        canSave = updated != null,
        deleteMessage = stringResource(
            if (hasBox) R.string.edit_refill_delete_message else R.string.edit_delete_message,
        ),
        onSave = { updated?.let(onSave) },
        onDelete = onDelete,
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        DialogField(date, { date = it }, R.string.edit_field_date, isError = parsedDate == null)
        TimeSelector(
            time = time,
            dialogTitle = stringResource(R.string.edit_refill_time_dialog_title),
            onTimeChange = { time = it },
        )
        DialogField(
            amount,
            { amount = it },
            stringResource(R.string.edit_field_refill_amount, maxAmount),
            isNumber = true,
            isError = parsedAmount == null,
        )
        if (hasBox) {
            Text(
                text = stringResource(
                    R.string.edit_refill_pills_left,
                    refill.amountRemaining + refill.amount - shown.amount,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            text = stringResource(
                if (shown.isPartial) R.string.edit_refill_partial_yes else R.string.edit_refill_partial_no,
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        DialogNotesField(notes, { notes = it })
    }
}

@PreviewLightDark
@Composable
private fun EditRefillDialogPreview() {
    MedicationLoggerTheme {
        EditRefillDialog(
            refill = Refill(1, 1, 1, LocalDate.of(2026, 11, 2), LocalTime.of(20, 0), 7, 23),
            maxAmount = 30,
            hasBox = true,
            onSave = {},
            onDelete = {},
            onDismiss = {},
        )
    }
}
