import { useState } from 'react'
import { isPartial } from '../../data/MedicationData'
import type { Refill } from '../../data/models'
import { useStrings } from '../../i18n/i18n'
import { dateOrNull, positiveCountOrNull } from '../components/fieldParsing'
import { NotesField } from '../components/Notes'
import { RecordEditDialog } from '../components/RecordEditDialog'
import { TextField } from '../components/TextField'
import { TimeSelector } from '../components/TimeSelector'

/**
 * Edits a [refill] by hand, up to [maxAmount] pills, or deletes it. What's left in its box, shown when [hasBox], and
 * whether it's partial follow from the amount, so they're shown as it's typed rather than edited.
 */
export function EditRefillDialog({
  refill,
  maxAmount,
  hasBox,
  onSave,
  onDelete,
  onDismiss,
}: {
  refill: Refill
  maxAmount: number
  hasBox: boolean
  onSave: (updated: Refill) => void
  onDelete: () => void
  onDismiss: () => void
}) {
  const strings = useStrings()
  const [date, setDate] = useState(refill.date)
  const [amount, setAmount] = useState(String(refill.amount))
  const [time, setTime] = useState(refill.time)
  const [notes, setNotes] = useState(refill.notes)

  const parsedDate = dateOrNull(date)
  const amountCount = positiveCountOrNull(amount)
  const parsedAmount = amountCount !== null && amountCount <= maxAmount ? amountCount : null
  const updated =
    parsedDate !== null && parsedAmount !== null ? { ...refill, date: parsedDate, time, amount: parsedAmount, notes } : null
  // Until the amount is valid, what it was
  const shown = { ...refill, amount: parsedAmount ?? refill.amount }

  return (
    <RecordEditDialog
      title={strings.t('edit_refill_title')}
      canSave={updated !== null}
      deleteMessage={strings.t(hasBox ? 'edit_refill_delete_message' : 'edit_delete_message')}
      onSave={() => updated && onSave(updated)}
      onDelete={onDelete}
      onDismiss={onDismiss}
    >
      <TextField value={date} onChange={setDate} label={strings.t('edit_field_date')} isError={parsedDate === null} />
      <div>
        <TimeSelector time={time} dialogTitle={strings.t('edit_refill_time_dialog_title')} onTimeChange={setTime} />
      </div>
      <TextField
        value={amount}
        onChange={setAmount}
        label={strings.t('edit_field_refill_amount', maxAmount)}
        isNumber
        isError={parsedAmount === null}
      />
      {hasBox && (
        <div className="body-medium">
          {strings.t('edit_refill_pills_left', refill.amountRemaining + refill.amount - shown.amount)}
        </div>
      )}
      <div className="body-medium">
        {strings.t(isPartial(shown) ? 'edit_refill_partial_yes' : 'edit_refill_partial_no')}
      </div>
      <NotesField value={notes} onChange={setNotes} />
    </RecordEditDialog>
  )
}
