import { Fragment, useEffect, useRef, useState } from 'react'
import type { Prescription, PrescriptionStatus } from '../../data/models'
import {
  boxesLeft,
  canBuy,
  canOrder,
  nextBoxCount,
  pillsPerRepetition,
  prescriptionPillsTotal,
  prescriptionStatus,
} from '../../data/models'
import { useStrings } from '../../i18n/i18n'
import { useRepositoryState, useServices } from '../AppServices'
import { CardButton } from '../components/Buttons'
import { FilterSelector } from '../components/FilterSelector'
import { Icon } from '../components/Icon'
import { LinkIconButton } from '../components/LinkIconButton'
import type { ListFilter } from '../components/ListFilter'
import { NotesText } from '../components/Notes'
import { RecordCard } from '../components/RecordCard'
import { StatusBadge, type StatusTone } from '../components/StatusBadge'
import { tutorialTarget } from '../components/TutorialTarget'
import { BuyBoxesDialog } from './BuyBoxesDialog'
import { EditPrescriptionDialog } from './EditPrescriptionDialog'
import { NewPrescriptionDialog } from './NewPrescriptionDialog'
import { type PrescriptionItem, prescriptionsUiState } from './prescriptionsState'

const STATUS_LABELS: Record<PrescriptionStatus, string> = {
  NOT_STARTED: 'prescriptions_status_not_started',
  ORDERED: 'prescriptions_status_ordered',
  IN_PROGRESS: 'prescriptions_status_in_progress',
  FINISHED: 'prescriptions_status_finished',
}

export const PRESCRIPTION_TONES: Record<PrescriptionStatus, StatusTone> = {
  NOT_STARTED: 'not-started',
  ORDERED: 'ordered',
  IN_PROGRESS: 'in-progress',
  FINISHED: 'finished',
}

/** The prescriptions tab: the list of prescriptions, with the button for a new one. */
export function PrescriptionsScreen({
  filter,
  onFilterChange,
  focusedPrescriptionId,
  onOpenBox,
}: {
  filter: ListFilter
  onFilterChange: (filter: ListFilter) => void
  focusedPrescriptionId: number | null
  onOpenBox: (boxId: number) => void
}) {
  const strings = useStrings()
  const { repository } = useServices()
  const state = prescriptionsUiState(useRepositoryState().shownData, filter)
  const [isDialogOpen, setDialogOpen] = useState(false)
  const [editingId, setEditingId] = useState<number | null>(null)
  const [buyingId, setBuyingId] = useState<number | null>(null)
  const [buyingCount, setBuyingCount] = useState(0)
  const focused = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (focusedPrescriptionId !== null) onFilterChange('ALL')
  }, [focusedPrescriptionId, onFilterChange])
  const isFocusedShown = state.items.some(it => it.prescription.id === focusedPrescriptionId)
  useEffect(() => {
    if (isFocusedShown) focused.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }, [focusedPrescriptionId, isFocusedShown])

  const buying = state.items.find(it => it.prescription.id === buyingId)
  const editing = state.items.find(it => it.prescription.id === editingId)
  const newPrescription = strings.t('prescriptions_new')
  return (
    <>
      <div className="tab-scroll">
        <div className="tab-list with-fab">
          <FilterSelector filter={state.filter} options={['ACTIVE', 'ALL']} onFilterChange={onFilterChange} />
          {state.items.length === 0 && (
            <p className="body-large" style={{ margin: 0 }}>
              {strings.t(state.filter === 'ACTIVE' ? 'prescriptions_empty_active' : 'prescriptions_empty_all')}
            </p>
          )}
          {state.items.map((item, index) => (
            <div
              key={item.prescription.id}
              ref={item.prescription.id === focusedPrescriptionId ? focused : undefined}
              style={{ scrollMarginTop: 16 }}
            >
              <PrescriptionCard
                item={item}
                isHighlighted={item.prescription.id === focusedPrescriptionId}
                isFirst={index === 0}
                onOrderBoxes={() => repository.orderBoxes(item.prescription.id)}
                onBuyBoxes={count => {
                  setBuyingId(item.prescription.id)
                  setBuyingCount(count)
                }}
                onEdit={() => setEditingId(item.prescription.id)}
                onOpenBox={onOpenBox}
              />
            </div>
          ))}
        </div>
      </div>
      <button type="button" className="fab" onClick={() => setDialogOpen(true)} {...tutorialTarget('NEW_PRESCRIPTION')}>
        <Icon name="ic_add" />
        <span className="label-large">{newPrescription}</span>
      </button>
      {isDialogOpen && (
        <NewPrescriptionDialog
          previous={state.previousPrescription}
          onSave={draft => {
            repository.addPrescription(draft)
            setDialogOpen(false)
          }}
          onDismiss={() => setDialogOpen(false)}
        />
      )}
      {buying && (
        <BuyBoxesDialog
          boxCount={buyingCount}
          firstBoxNumber={buying.nextBoxNumber}
          onSave={expiryDates => {
            repository.buyBoxes(buying.prescription.id, buyingCount, expiryDates)
            setBuyingId(null)
          }}
          onDismiss={() => setBuyingId(null)}
        />
      )}
      {editing && (
        <EditPrescriptionDialog
          prescription={editing.prescription}
          hasBoxes={editing.boxes.length > 0}
          onSave={updated => {
            repository.editPrescription(updated)
            setEditingId(null)
          }}
          onDelete={keepBoxes => {
            repository.deletePrescription(editing.prescription.id, keepBoxes)
            setEditingId(null)
          }}
          onDismiss={() => setEditingId(null)}
        />
      )}
    </>
  )
}

function PrescriptionCard({
  item,
  isHighlighted,
  isFirst,
  onOrderBoxes,
  onBuyBoxes,
  onEdit,
  onOpenBox,
}: {
  item: PrescriptionItem
  isHighlighted: boolean
  isFirst: boolean
  onOrderBoxes: () => void
  onBuyBoxes: (count: number) => void
  onEdit: () => void
  onOpenBox: (boxId: number) => void
}) {
  const strings = useStrings()
  const p: Prescription = item.prescription
  const repetitionCount = nextBoxCount(p)
  const boxesAndPills = (boxes: number, pills: number) => strings.t(
    'prescriptions_boxes_pills',
    strings.plural('prescriptions_box_count', boxes, boxes),
    strings.plural('prescriptions_pill_count', pills, pills),
  )
  return (
    <RecordCard
      tone={PRESCRIPTION_TONES[prescriptionStatus(p)]}
      isHighlighted={isHighlighted}
      onEdit={onEdit}
      attributes={isFirst ? tutorialTarget('FIRST_PRESCRIPTION') : undefined}
    >
      <div className="row">
        <span className="title-medium grow">{strings.t('prescriptions_prescribed_date', strings.date(p.prescribedDate))}</span>
        <StatusBadge
          status={strings.t(STATUS_LABELS[prescriptionStatus(p)])}
          amount={strings.plural('prescriptions_boxes_left', p.boxesTotal, boxesLeft(p), p.boxesTotal)}
          currentAmount={boxesLeft(p)}
        />
      </div>
      <dl className="detail-table">
        {([
          ['prescriptions_medication', p.medication],
          ['prescriptions_prescribed_by', p.prescribedBy],
          ['pharmacy_label', p.pharmacy],
          ['prescriptions_per_box', String(p.pillsPerBox)],
          ['prescriptions_per_repetition', boxesAndPills(p.boxesPerRepetition, pillsPerRepetition(p))],
          ['prescriptions_total', boxesAndPills(p.boxesTotal, prescriptionPillsTotal(p))],
          ['prescriptions_ordered_date', p.orderedDate && strings.date(p.orderedDate)],
          ['prescriptions_bought_first', p.boughtFirstDate && strings.date(p.boughtFirstDate)],
          ['prescriptions_bought_last', p.boughtLastDate && strings.date(p.boughtLastDate)],
        ] satisfies [string, string | null][]).map(([label, value]) => value !== null && (
          <Fragment key={label}>
            <dt className="label-large">{strings.t(label)}</dt>
            <dd className="body-medium text-wrap">{value}</dd>
          </Fragment>
        ))}
      </dl>
      {p.notes && <NotesText notes={p.notes} />}
      {item.boxes.length > 0 && (
        <>
          <span className="label-large">{strings.t('prescriptions_linked_boxes')}</span>
          <div className="flow tight">
            {item.boxes.map(box => (
              <LinkIconButton
                key={box.id}
                icon="ic_box"
                description="link_open_box"
                onClick={() => onOpenBox(box.id)}
                label={strings.t('link_box_number', box.boxNumber)}
              />
            ))}
          </div>
        </>
      )}
      <div className="flow">
        <CardButton onClick={onOrderBoxes} disabled={!canOrder(p)}>
          {strings.t('prescriptions_order')}
        </CardButton>
        {/* A repetition of one box is the same as Buy 1, so then only that one shows */}
        {repetitionCount > 1 && (
          <CardButton onClick={() => onBuyBoxes(repetitionCount)} isFilled>
            {strings.t('prescriptions_buy_count', repetitionCount)}
          </CardButton>
        )}
        <CardButton onClick={() => onBuyBoxes(1)} disabled={!canBuy(p)} isFilled={repetitionCount <= 1}>
          {strings.t('prescriptions_buy_count', 1)}
        </CardButton>
      </div>
    </RecordCard>
  )
}
