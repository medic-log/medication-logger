package com.mediclog.medicationlogger.ui

import com.mediclog.medicationlogger.data.Box
import com.mediclog.medicationlogger.data.FakeMedicationStore
import com.mediclog.medicationlogger.data.LatestRelease
import com.mediclog.medicationlogger.data.MedicationData
import com.mediclog.medicationlogger.data.MedicationMiss
import com.mediclog.medicationlogger.data.MedicationRepository
import com.mediclog.medicationlogger.data.PrescriptionDraft
import com.mediclog.medicationlogger.data.Refill
import com.mediclog.medicationlogger.data.ReminderSettings
import com.mediclog.medicationlogger.data.buyRepetition
import com.mediclog.medicationlogger.ui.boxes.BoxesViewModel
import com.mediclog.medicationlogger.ui.components.ListFilter
import com.mediclog.medicationlogger.ui.main.AppTab
import com.mediclog.medicationlogger.ui.main.MainViewModel
import com.mediclog.medicationlogger.ui.main.TutorialStep
import com.mediclog.medicationlogger.ui.prescriptions.PrescriptionsViewModel
import com.mediclog.medicationlogger.ui.refills.RefillLogEntry
import com.mediclog.medicationlogger.ui.refills.RefillsViewModel
import com.mediclog.medicationlogger.ui.reminders.RemindersViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelsTest {
    private val today = LocalDate.of(2026, 11, 2)
    private val clock = Clock.fixed(today.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC)
    private val store = FakeMedicationStore()
    private val draft = PrescriptionDraft("Test medication", "Dr Test", "Test Pharmacy", 30, 1, 1)
    private lateinit var repository: MedicationRepository

    @Before
    fun setUp() {
        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        repository = MedicationRepository(store, clock, CoroutineScope(dispatcher))
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `a newer version found at startup is offered after the tutorial until dismissed`() {
        val release = LatestRelease(99, "9.9.9", "https://example.org/app.apk", "00")
        val viewModel = MainViewModel(repository, clock, draft) { release }
        assertNull(viewModel.uiState.value.availableUpdate)

        viewModel.finishTutorial()
        assertEquals(release, viewModel.uiState.value.availableUpdate)
        viewModel.dismissUpdate()
        assertNull(viewModel.uiState.value.availableUpdate)
    }

    @Test
    fun `a time zone change that shifts the reminders is shown before the update until dismissed`() {
        val settings = ReminderSettings(utcOffset = ZoneOffset.ofHours(1))
        store.saved = MedicationData(reminderSettings = settings).finishTutorial()
        repository = MedicationRepository(store, clock, CoroutineScope(Dispatchers.Main))
        val release = LatestRelease(99, "9.9.9", "https://example.org/app.apk", "00")
        val viewModel = MainViewModel(repository, clock, draft) { release }

        viewModel.followDeviceTimeZone()

        val change = viewModel.uiState.value.timeZoneChange
        assertEquals(ZoneOffset.ofHours(1), change?.from)
        assertEquals(ZoneOffset.UTC, change?.zone)
        assertEquals(LocalTime.of(7, 0), change?.settings?.pillTime)
        assertNull(viewModel.uiState.value.availableUpdate)
        viewModel.dismissTimeZoneChange()
        assertNull(viewModel.uiState.value.timeZoneChange)
        assertEquals(release, viewModel.uiState.value.availableUpdate)
    }

    @Test
    fun `app opens on boxes, and links open the record's tab`() {
        val viewModel = MainViewModel(repository, clock, draft)
        assertEquals(AppTab.BOXES, viewModel.uiState.value.selectedTab)

        viewModel.openPrescription(4)
        assertEquals(AppTab.PRESCRIPTIONS, viewModel.uiState.value.selectedTab)
        assertEquals(4L, viewModel.uiState.value.focusedPrescriptionId)

        viewModel.openBox(7)
        assertEquals(AppTab.BOXES, viewModel.uiState.value.selectedTab)
        assertEquals(7L, viewModel.uiState.value.focusedBoxId)
        assertNull(viewModel.uiState.value.focusedPrescriptionId)

        viewModel.selectTab(AppTab.REFILLS)
        assertNull(viewModel.uiState.value.focusedBoxId)
    }

    @Test
    fun `the tutorial opens on first launch, leads through the tabs and stays closed once done`() {
        val viewModel = MainViewModel(repository, clock, draft)
        assertEquals(TutorialStep.LANGUAGE, viewModel.uiState.value.tutorialStep)

        viewModel.nextTutorialStep()
        viewModel.nextTutorialStep()
        assertEquals(TutorialStep.TABS, viewModel.uiState.value.tutorialStep)
        viewModel.nextTutorialStep()
        assertEquals(AppTab.PRESCRIPTIONS, viewModel.uiState.value.selectedTab)
        viewModel.previousTutorialStep()
        viewModel.previousTutorialStep()
        assertEquals(TutorialStep.WELCOME, viewModel.uiState.value.tutorialStep)

        repeat(TutorialStep.entries.size) { viewModel.nextTutorialStep() }
        assertNull(viewModel.uiState.value.tutorialStep)
        assertTrue(repository.shownData.value.prescriptions.isEmpty())
        assertNull(MainViewModel(repository, clock, draft).uiState.value.tutorialStep)
    }

    @Test
    fun `the tutorial shows sample records without saving them`() {
        val viewModel = MainViewModel(repository, clock, draft)
        val sample = repository.shownData.value

        assertEquals("Dr Test", sample.prescriptions.single().prescribedBy)
        assertTrue(sample.refills.isNotEmpty())
        assertTrue(sample.misses.isNotEmpty())
        assertTrue(repository.data.value.prescriptions.isEmpty())

        viewModel.updateReminderSettings(ReminderSettings(pillTime = LocalTime.of(9, 30)))
        assertEquals(LocalTime.of(9, 30), repository.shownData.value.reminderSettings.pillTime)

        viewModel.finishTutorial()
        assertEquals(repository.data.value, repository.shownData.value)
    }

    @Test
    fun `skipping closes the tutorial for good, and help opens it again`() {
        val viewModel = MainViewModel(repository, clock, draft)

        viewModel.finishTutorial()
        assertNull(viewModel.uiState.value.tutorialStep)
        assertTrue(repository.data.value.isTutorialDone)

        viewModel.startTutorial()
        assertEquals(TutorialStep.LANGUAGE, viewModel.uiState.value.tutorialStep)
    }

    @Test
    fun `closing the tutorial goes to settings, back where help was tapped`() {
        val viewModel = MainViewModel(repository, clock, draft)

        viewModel.finishTutorial()
        assertEquals(AppTab.SETTINGS, viewModel.uiState.value.selectedTab)
        assertEquals(0, viewModel.uiState.value.settingsScroll)

        viewModel.startTutorial(settingsScroll = 500)
        assertEquals(0, viewModel.uiState.value.settingsScroll)
        viewModel.finishTutorial()
        assertEquals(AppTab.SETTINGS, viewModel.uiState.value.selectedTab)
        assertEquals(500, viewModel.uiState.value.settingsScroll)
    }

    @Test
    fun `the tutorial's settings steps change the reminder settings`() {
        val viewModel = MainViewModel(repository, clock, draft)
        val settings = viewModel.uiState.value.reminderSettings.copy(pillTime = LocalTime.of(9, 30))

        viewModel.updateReminderSettings(settings)

        assertEquals(settings, viewModel.uiState.value.reminderSettings)
    }

    @Test
    fun `save failures reach the main state`() {
        val viewModel = MainViewModel(repository, clock, draft)

        store.isFailing = true
        repository.addPrescription(draft)

        assertTrue(viewModel.uiState.value.isSaveFailed)
    }

    @Test
    fun `prescriptions filter hides finished ones, and the newest comes first`() {
        val viewModel = PrescriptionsViewModel(repository)
        viewModel.addPrescription(draft)
        viewModel.addPrescription(draft.copy(prescribedBy = "Dr Second"))
        viewModel.buyBoxes(1, 1, emptyList())

        assertEquals(listOf(2L), viewModel.uiState.value.items.map { it.prescription.id })

        viewModel.setFilter(ListFilter.ALL)
        assertEquals(listOf(2L, 1L), viewModel.uiState.value.items.map { it.prescription.id })
        assertEquals("Dr Second", viewModel.uiState.value.previousPrescription?.prescribedBy)
        assertEquals(1, viewModel.uiState.value.items.last().boxes.size)
    }

    @Test
    fun `boxes filter shows only those in use, and all lists finished ones last`() {
        val viewModel = BoxesViewModel(repository, clock)
        repository.addPrescription(draft.copy(pillsPerBox = 7, boxesPerRepetition = 3, boxesTotal = 3))
        repository.buyRepetition(1)
        viewModel.refillWeekly(1)
        viewModel.saveAsExtra(2)

        assertEquals(listOf(3L), viewModel.uiState.value.items.map { it.box.id })

        viewModel.setFilter(ListFilter.ALL)
        assertEquals(listOf(2L, 3L, 1L), viewModel.uiState.value.items.map { it.box.id })

        viewModel.backToInventory(2)
        viewModel.setFilter(ListFilter.ACTIVE)
        assertEquals(listOf(2L, 3L), viewModel.uiState.value.items.map { it.box.id })
    }

    @Test
    fun `prescriptions sort by status, then newest first`() {
        val viewModel = PrescriptionsViewModel(repository)
        viewModel.addPrescription(draft)
        viewModel.addPrescription(draft.copy(boxesTotal = 2))
        viewModel.addPrescription(draft)
        viewModel.addPrescription(draft)
        viewModel.addPrescription(draft)
        viewModel.buyBoxes(1, 1, emptyList())
        viewModel.buyBoxes(2, 1, emptyList())
        viewModel.orderBoxes(3)

        viewModel.setFilter(ListFilter.ALL)

        assertEquals(listOf(3L, 2L, 5L, 4L, 1L), viewModel.uiState.value.items.map { it.prescription.id })
    }

    @Test
    fun `boxes sort by status, then oldest date, then number`() {
        val twoBoxes = draft.copy(boxesPerRepetition = 2, boxesTotal = 2)
        val data = MedicationData()
            .addPrescription(twoBoxes, today)
            .addPrescription(twoBoxes.copy(pillsPerBox = 7), today)
            .addPrescription(twoBoxes, today)
            .buyRepetition(1, today)
            .buyRepetition(2, today)
            .buyRepetition(3, today.minusDays(1))
            .refillWeekly(1, today.atTime(21, 0))
            .saveAsExtra(2)
            .refillWeekly(3, today.atTime(21, 0))
        val dispatcher = UnconfinedTestDispatcher()
        val viewModel = BoxesViewModel(
            MedicationRepository(FakeMedicationStore(data), clock, CoroutineScope(dispatcher)),
            clock,
        )

        viewModel.setFilter(ListFilter.ALL)

        val boxes = viewModel.uiState.value.items.map { it.box }
        assertEquals(
            listOf(
                Box.Status.IN_PROGRESS,
                Box.Status.EXTRA,
                Box.Status.NOT_STARTED,
                Box.Status.NOT_STARTED,
                Box.Status.NOT_STARTED,
                Box.Status.FINISHED,
            ),
            boxes.map { it.status },
        )
        assertEquals(listOf(5L, 6L, 4L), boxes.subList(2, 5).map { it.id })
    }

    @Test
    fun `boxes extra filter shows only extra boxes`() {
        val viewModel = BoxesViewModel(repository, clock)
        repository.addPrescription(draft.copy(pillsPerBox = 7, boxesPerRepetition = 3, boxesTotal = 3))
        repository.buyRepetition(1)
        viewModel.saveAsExtra(2)

        viewModel.setFilter(ListFilter.EXTRA)

        assertEquals(listOf(2L), viewModel.uiState.value.items.map { it.box.id })
    }

    @Test
    fun `box items hold their refills, and the pending amount lasts the lot until the next refill`() {
        val viewModel = BoxesViewModel(repository, clock)
        repository.addPrescription(draft.copy(pillsPerBox = 4, boxesPerRepetition = 2, boxesTotal = 2))
        repository.buyRepetition(1)

        // Monday noon, so six doses are left before Sunday's refill
        viewModel.refillWeekly(1)
        assertEquals(2, viewModel.uiState.value.pendingRefillAmount)

        viewModel.refillPartial(2)
        val state = viewModel.uiState.value
        assertEquals(0, state.pendingRefillAmount)
        assertEquals(listOf(2), state.items.single().refills.map { it.amountRemaining })
    }

    @Test
    fun `refills log lists entries newest first, with box names, misses and the weekly lot`() {
        val viewModel = RefillsViewModel(repository, clock)
        repository.addPrescription(draft)
        repository.buyRepetition(1)
        repository.refillWeekly(1)
        repository.refillWeekly(1)
        viewModel.logMiss(MedicationMiss.Kind.DELAYED)

        val entries = viewModel.uiState.value.entries
        // Today's dose came before today's refills
        assertTrue(entries.last() is RefillLogEntry.MissEntry)
        val refills = entries.filterIsInstance<RefillLogEntry.RefillEntry>()
        assertEquals(listOf(16, 23), refills.map { it.refill.amountRemaining })
        assertEquals(1, refills.first().box?.boxNumber)
        assertEquals(14, viewModel.uiState.value.lotPills)
    }

    @Test
    fun `refills log takes the time for delays from the app's clock`() {
        assertEquals(LocalTime.of(12, 0), RefillsViewModel(repository, clock).currentTime())
    }

    private fun partial(id: Long, amount: Int, date: LocalDate = today) =
        Refill(id, 1, 1, date, LocalTime.of(20, 0), amount, 0)

    private fun logOf(
        vararg refills: Refill,
        misses: List<MedicationMiss> = emptyList(),
        isShowingLotDays: Boolean = false,
    ): List<RefillLogEntry> {
        val data = MedicationData(refills = refills.toList(), misses = misses)
        val repository = MedicationRepository(FakeMedicationStore(data), clock, CoroutineScope(UnconfinedTestDispatcher()))
        return RefillsViewModel(repository, clock, isShowingLotDays).uiState.value.entries
    }

    @Test
    fun `refills log shows the lot's count at each day's start below its cards, when asked`() {
        val yesterday = today.minusDays(1)
        val log = logOf(partial(1, 3, yesterday), isShowingLotDays = true)
        assertEquals(listOf("lot-$today", "refill-1", "lot-$yesterday"), log.map { it.key })
        assertEquals(listOf("refill-1"), logOf(partial(1, 3, yesterday)).map { it.key })
    }

    private fun List<RefillLogEntry>.ids() = map { entry ->
        when (entry) {
            is RefillLogEntry.RefillEntry -> listOf(entry.refill.id)
            is RefillLogEntry.RefillGroupEntry -> entry.refills.map { it.refill.id }
            is RefillLogEntry.MissEntry, is RefillLogEntry.LotDayEntry -> emptyList()
        }
    }

    @Test
    fun `refills on one day are in time order`() {
        val log = logOf(partial(1, 3).copy(time = LocalTime.of(21, 0)), partial(2, 3).copy(time = LocalTime.of(9, 0)))
        assertEquals(listOf(listOf(1L), listOf(2L)), log.ids())
    }

    @Test
    fun `partial refills on one day that add up to a week are grouped, newest first`() {
        assertEquals(listOf(listOf(3L, 2L, 1L)), logOf(partial(1, 2), partial(2, 2), partial(3, 3)).ids())
    }

    @Test
    fun `partial refills that don't add up to a week aren't grouped`() {
        assertEquals(listOf(listOf(2L), listOf(1L)), logOf(partial(1, 3), partial(2, 3)).ids())
    }

    @Test
    fun `partial refills on different days aren't grouped`() {
        val log = logOf(partial(1, 4, today.minusDays(1)), partial(2, 3))

        assertEquals(listOf(listOf(2L), listOf(1L)), log.ids())
    }

    @Test
    fun `a full refill between partial ones keeps them apart`() {
        val full = Refill(2, 1, 1, today, LocalTime.of(20, 0), 7, 0)

        assertEquals(listOf(listOf(3L), listOf(2L), listOf(1L)), logOf(partial(1, 4), full, partial(3, 3)).ids())
    }

    @Test
    fun `a week is found after a partial refill that doesn't fit in it`() {
        assertEquals(listOf(listOf(3L, 2L), listOf(1L)), logOf(partial(1, 5), partial(2, 3), partial(3, 4)).ids())
    }

    @Test
    fun `partial refills are grouped by date once a date is edited`() {
        val log = logOf(partial(1, 4), partial(2, 3, today.minusDays(1)), partial(3, 3))

        assertEquals(listOf(listOf(3L, 1L), listOf(2L)), log.ids())
    }

    private fun missed(id: Long, date: LocalDate = today) = MedicationMiss(id, date, MedicationMiss.Kind.MISSED)

    private fun List<RefillLogEntry>.keys() = map { entry ->
        if (entry is RefillLogEntry.RefillGroupEntry) entry.members.map { it.key } else listOf(entry.key)
    }

    @Test
    fun `a missed dose joins the refill before it, on top`() {
        val log = logOf(partial(1, 7), misses = listOf(missed(1, today.plusDays(2))))

        assertEquals(listOf(listOf("miss-1", "refill-1")), log.keys())
    }

    @Test
    fun `a dose joins a refill made earlier on its day, before the pill time`() {
        val log = logOf(partial(1, 7).copy(time = LocalTime.of(1, 0)), misses = listOf(missed(1)))

        assertEquals(listOf(listOf("miss-1", "refill-1")), log.keys())
    }

    @Test
    fun `a missed dose joins a group of refills`() {
        val log = logOf(partial(1, 4), partial(2, 3), misses = listOf(missed(1, today.plusDays(1))))

        assertEquals(listOf(listOf("miss-1", "refill-2", "refill-1")), log.keys())
    }

    @Test
    fun `a dose joins the last refill made before its day, not one made that day or later`() {
        val log = logOf(
            partial(1, 7, today.minusDays(7)),
            partial(2, 7),
            misses = listOf(missed(1, today.minusDays(3)), missed(2)),
        )

        assertEquals(listOf(listOf("refill-2"), listOf("miss-2", "miss-1", "refill-1")), log.keys())
    }

    @Test
    fun `a dose joins the last refill by date once a date is edited`() {
        val log = logOf(partial(1, 7), partial(2, 7, today.minusDays(7)), misses = listOf(missed(1, today.plusDays(1))))

        assertEquals(listOf(listOf("miss-1", "refill-1"), listOf("refill-2")), log.keys())
    }

    @Test
    fun `a delayed dose joins the refill before it too`() {
        val delayed = MedicationMiss(1, today.plusDays(1), MedicationMiss.Kind.DELAYED)

        assertEquals(listOf(listOf("miss-1", "refill-1")), logOf(partial(1, 7), misses = listOf(delayed)).keys())
    }

    @Test
    fun `a dose until the first refill's day stands alone, below that refill`() {
        val log = logOf(partial(1, 7), misses = listOf(missed(1, today.minusDays(1)), missed(2)))

        assertEquals(listOf(listOf("refill-1"), listOf("miss-2"), listOf("miss-1")), log.keys())
    }

    @Test
    fun `doses in a stack are newest first by date once a date is edited`() {
        val log = logOf(partial(1, 7), misses = listOf(missed(1, today.plusDays(3)), missed(2, today.plusDays(1))))

        assertEquals(listOf(listOf("miss-1", "miss-2", "refill-1")), log.keys())
    }

    @Test
    fun `reminders state follows settings and data`() {
        val viewModel = RemindersViewModel(repository, clock)
        assertNull(viewModel.uiState.value.runOutDate)

        repository.addPrescription(draft)
        viewModel.updateSettings(ReminderSettings(isPickupEnabled = true, pickupDaysAfterOrder = 2))
        repository.orderBoxes(1)

        val state = viewModel.uiState.value
        assertTrue(state.settings.isPickupEnabled)
        assertEquals(today.plusDays(2), state.pickupDate)
        // Noon is after today's pill time, so the pills start tomorrow
        assertEquals(today.plusDays(31), state.runOutDate)
        assertEquals(30, state.pillsRemaining)
    }
}
