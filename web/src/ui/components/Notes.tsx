import { useStrings } from '../../i18n/i18n'
import { TextField } from './TextField'

/** A record's notes on its card, in a box of the card's accent so they stand apart from its details. */
export function NotesText({ notes }: { notes: string }) {
  return <p className="notes-text body-medium">{notes}</p>
}

/** A record's notes in its edit dialog, on a few lines. */
export function NotesField({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  const strings = useStrings()
  return (
    <TextField
      value={value}
      onChange={onChange}
      label={strings.t('notes_label')}
      minLines={2}
      className="notes"
      autoCapitalize="sentences"
    />
  )
}
