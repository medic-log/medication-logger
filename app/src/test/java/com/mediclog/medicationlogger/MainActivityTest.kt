package com.mediclog.medicationlogger

import android.Manifest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.mediclog.medicationlogger.data.DateStyle
import com.mediclog.medicationlogger.data.MedicationData
import com.mediclog.medicationlogger.data.MedicationMiss
import com.mediclog.medicationlogger.data.ReminderCalculator
import com.mediclog.medicationlogger.data.ReminderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

// Tablet-sized, so whole lists are composed without scrolling. Not phone-sized: under Robolectric, a Material
// text field in a dialog never goes idle at some window sizes, including 412x915
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w800dp-h1280dp")
class MainActivityTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val today get() = LocalDate.now().toString()

    // The tutorial opens on first launch, which every test is
    @Before
    fun skipTutorial() {
        tap(string(R.string.tutorial_skip))
    }

    private fun string(id: Int, vararg args: Any) = composeRule.activity.getString(id, *args)

    private fun plural(id: Int, count: Int, vararg args: Any) =
        composeRule.activity.resources.getQuantityString(id, count, *args)

    private val data: MedicationData
        get() = (composeRule.activity.application as MedicationLoggerApplication).repository.data.value

    private fun tap(text: String) = composeRule.onNodeWithText(text).performClick()

    private fun tab(id: Int) =
        composeRule.onNode(hasText(string(id)) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    private fun openTab(id: Int) = tab(id).performClick()

    private fun addPrescription(pillsPerBox: Int, boxesPerRepetition: Int, boxesTotal: Int) {
        composeRule.onNodeWithContentDescription(string(R.string.prescriptions_new)).performClick()
        fillField(R.string.prescriptions_field_medication, "Test medication")
        fillField(R.string.prescriptions_field_doctor, "Dr Test")
        fillField(R.string.prescriptions_field_pharmacy, "Test Pharmacy")
        fillField(R.string.prescriptions_field_pills_per_box, pillsPerBox.toString())
        fillField(R.string.prescriptions_field_boxes_per_repetition, boxesPerRepetition.toString())
        fillField(R.string.prescriptions_field_boxes_total, boxesTotal.toString())
        tap(string(R.string.prescriptions_save))
    }

    private fun buyBoxes(count: Int = 1) {
        tap(string(R.string.prescriptions_buy_count, count))
        // The first date chosen fills in the rest
        composeRule.onAllNodes(hasText(string(R.string.month_selector_empty, ""), substring = true))
            .onFirst()
            .performClick()
        tap(monthName(Month.JANUARY))
        tap(string(R.string.prescriptions_save))
    }

    // Cards show some field labels too, so it's the one that takes text
    private fun fillField(labelId: Int, value: String) =
        composeRule.onNode(hasText(string(labelId)) and hasSetTextAction()).performTextReplacement(value)

    private fun assertFieldValue(value: String) =
        composeRule.onNode(hasText(value) and hasSetTextAction()).assertExists()

    private fun boxesAndPills(boxes: Int, pills: Int) = string(
        R.string.prescriptions_boxes_pills,
        plural(R.plurals.prescriptions_box_count, boxes, boxes),
        plural(R.plurals.prescriptions_pill_count, pills, pills),
    )

    // A card's label and its value, in one row
    private fun assertDetail(labelId: Int, value: String) =
        composeRule.onNode(hasText(string(labelId)) and hasText(value)).assertIsDisplayed()

    private fun monthName(month: Month) = month.getDisplayName(TextStyle.SHORT, Locale.getDefault())

    private fun assertShown(text: String) {
        composeRule.onNodeWithText(text).assertIsDisplayed()
    }

    private fun assertNotShown(text: String) {
        composeRule.onNodeWithText(text).assertDoesNotExist()
    }

    private fun refillBox(left: Int) = plural(R.plurals.refills_box, left, "$today #1", left)

    @Test
    fun `skipping the tutorial at launch goes to the top of settings`() {
        tab(R.string.main_tab_settings).assertIsSelected()
        assertShown(string(R.string.settings_section_reminders))
    }

    @Test
    fun `tabs are in the order settings, prescriptions, boxes, refills`() {
        val tabs = composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .fetchSemanticsNodes()
            .map { it.config.getOrNull(SemanticsProperties.Text)?.joinToString() }
        val expected = listOf(
            R.string.main_tab_settings,
            R.string.main_tab_prescriptions,
            R.string.main_tab_boxes,
            R.string.main_tab_refills,
        ).map { string(it) }
        assertEquals(expected, tabs)
    }

    @Test
    fun `the date format chosen in settings is used for the dates shown`() {
        addBox()
        assertShown("$today #1")

        openTab(R.string.main_tab_settings)
        composeRule.onNodeWithText(string(R.string.settings_date_format_title)).performScrollTo().performClick()
        tap(string(R.string.settings_date_format_day_month_year))
        tap(string(R.string.settings_language_confirm))
        openTab(R.string.main_tab_boxes)

        assertShown("${LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))} #1")
        assertEquals(DateStyle.DAY_MONTH_YEAR, data.dateStyle)
    }

    @Test
    fun `a new prescription is dated today, shows its totals and buys boxes`() {
        openTab(R.string.main_tab_prescriptions)
        assertShown(string(R.string.prescriptions_empty_active))

        addPrescription(pillsPerBox = 30, boxesPerRepetition = 3, boxesTotal = 6)

        assertShown(string(R.string.prescriptions_prescribed_date, today))
        assertDetail(R.string.prescriptions_prescribed_by, "Dr Test")
        assertDetail(R.string.pharmacy_label, "Test Pharmacy")
        assertDetail(R.string.prescriptions_per_repetition, boxesAndPills(3, 90))
        assertDetail(R.string.prescriptions_total, boxesAndPills(6, 180))
        val notStarted = string(R.string.prescriptions_status_not_started)
        assertShown(notStarted)

        tap(string(R.string.prescriptions_order))
        // The order date's label can read the same as the status
        composeRule.onAllNodesWithText(string(R.string.prescriptions_status_ordered)).onFirst().assertIsDisplayed()
        assertDetail(R.string.prescriptions_ordered_date, today)
        assertShown(plural(R.plurals.prescriptions_boxes_left, 6, 6, 6))
        composeRule.onNodeWithText(string(R.string.prescriptions_order)).assertIsNotEnabled()

        buyBoxes(3)
        assertShown(string(R.string.prescriptions_status_in_progress))
        assertShown(plural(R.plurals.prescriptions_boxes_left, 6, 3, 6))
        assertDetail(R.string.prescriptions_bought_first, today)
        assertDetail(R.string.prescriptions_bought_last, today)
        assertShown(string(R.string.link_box_number, 1))
        assertShown(string(R.string.link_box_number, 3))

        openTab(R.string.main_tab_boxes)
        assertShown("$today #1")
        assertShown("$today #2")
        assertShown("$today #3")
        composeRule.onAllNodesWithText(plural(R.plurals.boxes_pills_left, 30, 30, 30)).onFirst().assertIsDisplayed()

        openTab(R.string.main_tab_prescriptions)
        buyBoxes(1)
        assertShown(plural(R.plurals.prescriptions_boxes_left, 6, 2, 6))
        // Only two are left, so the repetition button buys those
        buyBoxes(2)
        // Now finished, so only under "All"
        tap(string(R.string.filter_all))
        assertShown(string(R.string.link_box_number, 4))
        assertShown(string(R.string.link_box_number, 6))
        composeRule.onNodeWithText(string(R.string.prescriptions_buy_count, 1)).assertIsNotEnabled()
        composeRule.onAllNodesWithText(string(R.string.prescriptions_buy_count, 2)).assertCountEquals(0)
    }

    @Test
    fun `buying asks each box's expiry date, starting them all from the first one entered`() {
        openTab(R.string.main_tab_prescriptions)
        addPrescription(pillsPerBox = 30, boxesPerRepetition = 3, boxesTotal = 3)

        tap(string(R.string.prescriptions_buy_count, 3))
        composeRule.onNodeWithText(string(R.string.prescriptions_save)).assertIsNotEnabled()
        assertEquals(0, data.boxes.size)

        val january = YearMonth.now().withMonth(1)
        val nextJune = YearMonth.now().plusYears(1).withMonth(6)
        fun field(box: Int) = string(R.string.prescriptions_expiry_field, box)
        tap(string(R.string.month_selector_empty, field(1)))
        tap(monthName(Month.JANUARY))
        (1..3).forEach { assertShown(string(R.string.month_selector_value, field(it), january.toString())) }

        tap(string(R.string.month_selector_value, field(3), january.toString()))
        composeRule.onNodeWithContentDescription(string(R.string.month_selector_next_year)).performClick()
        tap(monthName(Month.JUNE))
        assertShown(string(R.string.month_selector_value, field(1), january.toString()))
        assertShown(string(R.string.month_selector_value, field(3), nextJune.toString()))
        tap(string(R.string.prescriptions_save))

        assertEquals(listOf(january, january, nextJune), data.boxes.map { it.expiryDate })
        openTab(R.string.main_tab_boxes)
        composeRule.onAllNodesWithText(string(R.string.boxes_expires, nextJune.toString())).assertCountEquals(1)
    }

    @Test
    fun `cancelling the expiry dates doesn't buy`() {
        openTab(R.string.main_tab_prescriptions)
        addPrescription(pillsPerBox = 30, boxesPerRepetition = 1, boxesTotal = 1)

        tap(string(R.string.prescriptions_buy_count, 1))
        tap(string(R.string.prescriptions_cancel))

        assertTrue(data.boxes.isEmpty())
    }

    @Test
    fun `the first refill shows when the box was opened`() {
        addBox()
        assertNotShown(string(R.string.boxes_opened, today))

        composeRule.onAllNodesWithText(string(R.string.boxes_refill_weekly)).onFirst().performClick()

        assertShown(string(R.string.boxes_opened, today))
    }

    @Test
    fun `a new prescription starts from the previous values`() {
        openTab(R.string.main_tab_prescriptions)
        addPrescription(pillsPerBox = 28, boxesPerRepetition = 2, boxesTotal = 10)

        composeRule.onNodeWithContentDescription(string(R.string.prescriptions_new)).performClick()

        assertFieldValue("Dr Test")
        assertFieldValue("Test Pharmacy")
        assertFieldValue("28")
        assertFieldValue("2")
        assertFieldValue("10")
        composeRule.onNodeWithText(string(R.string.prescriptions_save)).assertIsEnabled()
    }

    @Test
    fun `save stays disabled until the prescription is complete`() {
        openTab(R.string.main_tab_prescriptions)
        composeRule.onNodeWithContentDescription(string(R.string.prescriptions_new)).performClick()
        fillField(R.string.prescriptions_field_medication, "Test medication")
        fillField(R.string.prescriptions_field_doctor, "Dr Test")

        composeRule.onNodeWithText(string(R.string.prescriptions_save)).assertIsNotEnabled()
    }

    @Test
    fun `partial refill is highlighted while the weekly lot won't last until the next refill`() {
        // Seven pill times until the next refill, unless the test runs in the day's last minute
        val now = LocalDateTime.now()
        (composeRule.activity.application as MedicationLoggerApplication).repository.updateReminderSettings(
            ReminderSettings(
                refillDay = now.plusDays(6).dayOfWeek,
                refillTime = LocalTime.MAX,
                pillTime = LocalTime.of(23, 59),
            ),
        )
        openTab(R.string.main_tab_prescriptions)
        addPrescription(pillsPerBox = 4, boxesPerRepetition = 1, boxesTotal = 1)
        buyBoxes()
        // The filter hides the finished prescription
        composeRule.onNodeWithContentDescription(string(R.string.prescriptions_new)).performClick()
        composeRule.onNodeWithText("4").performTextReplacement("30")
        tap(string(R.string.prescriptions_save))
        buyBoxes()
        openTab(R.string.main_tab_boxes)

        val pending = plural(R.plurals.boxes_refill_partial_pending, 3, 3)
        assertNotShown(pending)

        composeRule.onAllNodesWithText(string(R.string.boxes_refill_weekly)).onFirst().performClick()

        assertShown(plural(R.plurals.boxes_pending_notice, 3, 3))
        tap(pending)
        assertNotShown(pending)
        assertNotShown(plural(R.plurals.boxes_pending_notice, 3, 3))
        assertShown(plural(R.plurals.boxes_pills_left, 30, 27, 30))

        openTab(R.string.main_tab_refills)
        listOf(0, 27).forEach { assertShown(refillBox(it)) }
        assertShown(plural(R.plurals.refills_lot_pills, 7, 7))
        composeRule.onAllNodesWithText(string(R.string.refills_partial)).assertCountEquals(2)
        hold(refillBox(0))
        assertShown(string(R.string.edit_refill_title))
    }

    @Test
    fun `links open the linked prescription and box, highlighted`() {
        openTab(R.string.main_tab_prescriptions)
        addPrescription(pillsPerBox = 30, boxesPerRepetition = 1, boxesTotal = 1)
        buyBoxes()
        openTab(R.string.main_tab_boxes)
        composeRule.onAllNodesWithText(string(R.string.boxes_refill_weekly)).onFirst().performClick()

        openTab(R.string.main_tab_refills)
        composeRule.onNodeWithContentDescription(string(R.string.link_open_box)).performClick()
        composeRule.onNodeWithText(string(R.string.main_tab_boxes)).assertIsSelected()
        composeRule.onNode(isSelected() and hasAnyDescendant(hasText("$today #1"))).assertIsDisplayed()

        openTab(R.string.main_tab_refills)
        composeRule.onNodeWithContentDescription(string(R.string.link_open_prescription)).performClick()
        composeRule.onNodeWithText(string(R.string.main_tab_prescriptions)).assertIsSelected()
        // The prescription is finished, so the link has to reach past the active filter
        composeRule.onNode(
            isSelected() and hasAnyDescendant(hasText(string(R.string.prescriptions_prescribed_date, today))),
        ).assertIsDisplayed()

        composeRule.onNodeWithText(string(R.string.link_box_number, 1)).performClick()
        composeRule.onNodeWithText(string(R.string.main_tab_boxes)).assertIsSelected()

        composeRule.onNodeWithContentDescription(string(R.string.link_open_prescription)).performClick()
        composeRule.onNodeWithText(string(R.string.main_tab_prescriptions)).assertIsSelected()
    }

    @Test
    fun `a box saved as extra leaves the active list, can't be refilled and can go back`() {
        openTab(R.string.main_tab_prescriptions)
        addPrescription(pillsPerBox = 30, boxesPerRepetition = 1, boxesTotal = 1)
        buyBoxes()
        openTab(R.string.main_tab_boxes)

        tap(string(R.string.boxes_save_as_extra))
        assertNotShown("$today #1")
        assertShown(string(R.string.boxes_empty_active))

        tap(string(R.string.filter_all))
        // The filter and the status
        composeRule.onAllNodesWithText(string(R.string.boxes_status_extra)).assertCountEquals(2)
        assertNotShown(string(R.string.boxes_refill_weekly))

        tap(string(R.string.boxes_back_to_inventory))
        assertShown(string(R.string.boxes_status_not_started))
        composeRule.onNodeWithText(string(R.string.boxes_refill_weekly)).assertIsEnabled()
    }

    @Test
    fun `the filter hides finished prescriptions until all is selected`() {
        openTab(R.string.main_tab_prescriptions)
        addPrescription(pillsPerBox = 30, boxesPerRepetition = 1, boxesTotal = 1)
        buyBoxes()
        val prescribedOn = string(R.string.prescriptions_prescribed_date, today)
        assertNotShown(prescribedOn)

        tap(string(R.string.filter_all))
        assertShown(prescribedOn)
        assertShown(string(R.string.prescriptions_status_finished))

        tap(string(R.string.filter_active))
        assertNotShown(prescribedOn)
    }

    @Test
    fun `missed, delayed and lost doses are registered in the refills tab`() {
        openTab(R.string.main_tab_refills)
        assertShown(string(R.string.refills_empty))

        tap(string(R.string.refills_log_missed))
        tap(string(R.string.refills_log_delayed))
        tap(string(R.string.reminders_time_confirm))
        tap(string(R.string.refills_log_lost))

        assertShown(string(R.string.refills_missed))
        assertShown(string(R.string.refills_delayed))
        assertShown(string(R.string.refills_lost))
        composeRule.onAllNodesWithText(today).onFirst().assertIsDisplayed()
        assertEquals(3, data.misses.size)
        assertNotNull(data.misses.single { it.kind == MedicationMiss.Kind.DELAYED }.time)
    }

    private fun hold(text: String) {
        composeRule.onNodeWithText(text).performTouchInput { longClick(durationMillis = 1000) }
        tap(string(R.string.edit_action))
    }

    private fun addBox() {
        openTab(R.string.main_tab_prescriptions)
        addPrescription(pillsPerBox = 30, boxesPerRepetition = 1, boxesTotal = 1)
        buyBoxes()
        openTab(R.string.main_tab_boxes)
    }

    @Test
    fun `a short press on a card doesn't open it for editing`() {
        addBox()

        // Longer than the system's long press, shorter than the hold that opens a card
        composeRule.onNodeWithText("$today #1").performTouchInput {
            down(center)
            advanceEventTime(700)
            up()
        }

        assertNotShown(string(R.string.edit_confirm_title))
    }

    @Test
    fun `holding a card asks first, and cancelling doesn't open it for editing`() {
        addBox()

        composeRule.onNodeWithText("$today #1").performTouchInput { longClick(durationMillis = 1200) }
        assertShown(string(R.string.edit_confirm_title))
        assertNotShown(string(R.string.edit_box_title))
        tap(string(R.string.edit_cancel))

        assertNotShown(string(R.string.edit_confirm_title))
        assertNotShown(string(R.string.edit_box_title))
    }

    @Test
    fun `holding a box card edits its fields`() {
        addBox()

        hold("$today #1")
        assertShown(string(R.string.edit_box_title))
        fillField(R.string.edit_field_pills_left, "12")
        tap(string(R.string.edit_save))

        assertEquals(12, data.boxes.single().pillsLeft)
        assertNotShown(string(R.string.edit_box_title))
        assertShown(plural(R.plurals.boxes_pills_left, 30, 12, 30))
    }

    @Test
    fun `a box's expiry date can be cleared when editing`() {
        addBox()
        val label = string(R.string.edit_field_expiry_date)

        hold("$today #1")
        // The card shows the same text, so this asks for the button
        val expiry = string(R.string.month_selector_value, label, YearMonth.now().withMonth(1).toString())
        composeRule.onNode(hasText(expiry) and hasClickAction()).performClick()
        tap(string(R.string.month_selector_clear))
        assertShown(string(R.string.month_selector_empty, label))
        tap(string(R.string.edit_save))

        assertEquals(null, data.boxes.single().expiryDate)
    }

    @Test
    fun `an edit that isn't valid can't be saved`() {
        addBox()

        hold("$today #1")
        fillField(R.string.edit_field_pills_left, "31")

        composeRule.onNodeWithText(string(R.string.edit_save)).assertIsNotEnabled()
    }

    @Test
    fun `deleting from the edit dialog asks first`() {
        addBox()

        hold("$today #1")
        tap(string(R.string.edit_delete))
        assertShown(string(R.string.edit_delete_message))
        tap(string(R.string.edit_cancel))
        assertEquals(1, data.boxes.size)
        assertShown(string(R.string.edit_box_title))

        tap(string(R.string.edit_delete))
        tap(string(R.string.edit_delete))
        assertTrue(data.boxes.isEmpty())
        assertNotShown("$today #1")
    }

    @Test
    fun `deleting a box can keep its refills`() {
        addBox()
        composeRule.onAllNodesWithText(string(R.string.boxes_refill_weekly)).onFirst().performClick()

        hold("$today #1")
        tap(string(R.string.edit_delete))
        assertShown(string(R.string.edit_box_delete_message))
        tap(string(R.string.edit_delete_keep_refills))

        assertTrue(data.boxes.isEmpty())
        assertEquals(null, data.refills.single().boxId)
        openTab(R.string.main_tab_refills)
        assertShown(plural(R.plurals.refills_pills, 7, 7))
        assertNotShown(refillBox(23))
        composeRule.onNodeWithContentDescription(string(R.string.link_box_deleted)).assertIsNotEnabled()
        composeRule.onNodeWithContentDescription(string(R.string.link_open_prescription)).assertIsEnabled()
    }

    @Test
    fun `deleting a box can delete its refills too`() {
        addBox()
        composeRule.onAllNodesWithText(string(R.string.boxes_refill_weekly)).onFirst().performClick()

        hold("$today #1")
        tap(string(R.string.edit_delete))
        tap(string(R.string.edit_delete_all))

        assertTrue(data.boxes.isEmpty())
        assertTrue(data.refills.isEmpty())
    }

    @Test
    fun `deleting a prescription can keep its boxes`() {
        addBox()
        openTab(R.string.main_tab_prescriptions)
        tap(string(R.string.filter_all))

        hold(string(R.string.prescriptions_prescribed_date, today))
        tap(string(R.string.edit_delete))
        assertShown(string(R.string.edit_prescription_delete_message))
        tap(string(R.string.edit_delete_keep_boxes))

        assertTrue(data.prescriptions.isEmpty())
        assertEquals(null, data.boxes.single().prescriptionId)
        openTab(R.string.main_tab_boxes)
        assertShown("$today #1")
        composeRule.onNodeWithContentDescription(string(R.string.link_prescription_deleted)).assertIsNotEnabled()
    }

    @Test
    fun `holding a prescription card edits it`() {
        openTab(R.string.main_tab_prescriptions)
        addPrescription(pillsPerBox = 30, boxesPerRepetition = 1, boxesTotal = 2)

        hold(string(R.string.prescriptions_prescribed_date, today))
        fillField(R.string.prescriptions_field_pharmacy, "Other Pharmacy")
        tap(string(R.string.edit_save))

        assertEquals("Other Pharmacy", data.prescriptions.single().pharmacy)
    }

    @Test
    fun `changing a refill's amount shows and saves its pills left and partial flag`() {
        addBox()
        composeRule.onAllNodesWithText(string(R.string.boxes_refill_weekly)).onFirst().performClick()
        openTab(R.string.main_tab_refills)

        hold(refillBox(23))
        composeRule.onNodeWithText(string(R.string.edit_refill_partial_no)).assertExists()
        composeRule.onNodeWithText(string(R.string.edit_field_refill_amount, 30)).performTextReplacement("5")
        composeRule.onNodeWithText(string(R.string.edit_refill_pills_left, 25)).assertExists()
        composeRule.onNodeWithText(string(R.string.edit_refill_partial_yes)).assertExists()
        tap(string(R.string.edit_save))

        assertEquals(5, data.refills.single().amount)
        assertEquals(25, data.refills.single().amountRemaining)
        assertEquals(25, data.boxes.single().pillsLeft)
    }

    @Test
    fun `holding a refill card deletes it, returning its pills`() {
        addBox()
        composeRule.onAllNodesWithText(string(R.string.boxes_refill_weekly)).onFirst().performClick()
        openTab(R.string.main_tab_refills)

        hold(refillBox(23))
        tap(string(R.string.edit_delete))
        tap(string(R.string.edit_delete))

        assertTrue(data.refills.isEmpty())
        assertEquals(30, data.boxes.single().pillsLeft)
    }

    @Test
    fun `a missed dose the day after a refill joins it as one pill less, and is still edited on its own`() {
        // The pill at midnight, so today's comes before the refill whenever the test runs
        (composeRule.activity.application as MedicationLoggerApplication).repository.updateReminderSettings(
            ReminderSettings(pillTime = LocalTime.MIDNIGHT),
        )
        addBox()
        composeRule.onAllNodesWithText(string(R.string.boxes_refill_weekly)).onFirst().performClick()
        openTab(R.string.main_tab_refills)
        tap(string(R.string.refills_log_missed))
        // Logged on the refill's day, it's that day's pill, taken from before the refill
        assertNotShown(string(R.string.refills_missed_pill))

        hold(string(R.string.refills_missed))
        fillField(R.string.edit_field_date, LocalDate.now().plusDays(1).toString())
        tap(string(R.string.edit_save))

        assertShown(string(R.string.refills_missed_pill))
        assertShown(refillBox(23))
        assertEquals(7, data.refills.single().amount)
    }

    @Test
    fun `holding a missed dose card edits it`() {
        openTab(R.string.main_tab_refills)
        tap(string(R.string.refills_log_missed))

        hold(string(R.string.refills_missed))
        composeRule.onNode(
            hasText(string(R.string.refills_log_delayed)) and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton),
        ).performClick()
        tap(string(R.string.edit_save))

        assertEquals(MedicationMiss.Kind.DELAYED, data.misses.single().kind)
    }

    @Test
    fun `every reminder starts on and can be turned off`() {
        openTab(R.string.main_tab_settings)
        assertEquals(ReminderSettings(), data.reminderSettings.copy(utcOffset = null))

        repeat(5) { composeRule.onAllNodes(isToggleable())[it].performClick() }

        assertFalse(data.reminderSettings.hasAnyEnabled)
    }

    @Test
    fun `notifications are asked for on launch, as reminders start on`() {
        assertEquals(
            Manifest.permission.POST_NOTIFICATIONS,
            shadowOf(composeRule.activity).lastRequestedPermission?.requestedPermissions?.single(),
        )
    }

    @Test
    fun `refill reminder is configured with a weekday and time`() {
        openTab(R.string.main_tab_settings)
        tap(DayOfWeek.SUNDAY.getDisplayName(TextStyle.FULL, Locale.getDefault()))
        tap(DayOfWeek.MONDAY.getDisplayName(TextStyle.FULL, Locale.getDefault()))
        assertEquals(DayOfWeek.MONDAY, data.reminderSettings.refillDay)

        tap(string(R.string.reminders_choose_time, "20:00"))
        // 24-hour, like the times shown, so there's no AM or PM left over from the time before
        composeRule.onAllNodes(hasSetTextAction())[0].performTextReplacement("07")
        tap(string(R.string.reminders_time_confirm))
        assertEquals(LocalTime.of(7, 0), data.reminderSettings.refillTime)
        assertShown(string(R.string.reminders_choose_time, "07:00"))
    }

    @Test
    fun `daily pill reminder is configured with a time`() {
        openTab(R.string.main_tab_settings)
        tap(string(R.string.reminders_choose_time, "08:00"))
        assertShown(string(R.string.reminders_pill_time_dialog_title))
        composeRule.onAllNodes(hasSetTextAction())[0].performTextReplacement("07")
        tap(string(R.string.reminders_time_confirm))

        assertEquals(LocalTime.of(7, 0), data.reminderSettings.pillTime)
        assertShown(string(R.string.reminders_choose_time, "07:00"))
    }

    @Test
    fun `the expiry reminder starts on at 60 days, and is configured in days`() {
        openTab(R.string.main_tab_settings)
        val expiry = string(R.string.reminders_expiry_title)
        assertTrue(data.reminderSettings.isExpiryEnabled)
        assertEquals(60, data.reminderSettings.expiryDaysBefore)

        composeRule.onNodeWithContentDescription(string(R.string.reminders_more_days, expiry)).performClick()

        assertEquals(61, data.reminderSettings.expiryDaysBefore)
    }

    @Test
    fun `pickup and run-out reminders are configured in days`() {
        openTab(R.string.main_tab_settings)
        val pickup = string(R.string.reminders_pickup_title)
        val runOut = string(R.string.reminders_run_out_title)
        composeRule.onNodeWithContentDescription(string(R.string.reminders_more_days, pickup)).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.reminders_fewer_days, runOut)).performClick()

        assertShown(plural(R.plurals.reminders_days, 5, 5))
        assertShown(plural(R.plurals.reminders_days, 13, 13))
        val settings = data.reminderSettings
        assertTrue(settings.isPickupEnabled && settings.isRunOutEnabled)
        assertEquals(5, settings.pickupDaysAfterOrder)
        assertEquals(13, settings.runOutDaysBefore)
    }

    @Test
    fun `help opens the tutorial, which moves through the tabs and asks for the pill time`() {
        openTab(R.string.main_tab_settings)
        composeRule.onNodeWithText(string(R.string.settings_help)).performScrollTo().performClick()

        assertShown(string(R.string.tutorial_language_title))
        // Marking a language previews it on the card only, until Next
        tap("Español")
        composeRule.onNodeWithText(string(R.string.tutorial_language_title)).assertDoesNotExist()
        composeRule.onNode(hasText(string(R.string.main_tab_boxes)) and isSelected()).assertExists()
        tap("English")
        // The app behind the tutorial ignores taps
        openTab(R.string.main_tab_refills)
        composeRule.onNode(hasText(string(R.string.main_tab_boxes)) and isSelected()).assertExists()
        repeat(3) { tap(string(R.string.tutorial_next)) }
        assertShown(string(R.string.tutorial_prescription_text))
        composeRule.onNode(hasText(string(R.string.main_tab_prescriptions)) and isSelected()).assertExists()
        // Sample records fill the tabs during the tour
        composeRule.onNode(hasText(string(R.string.tutorial_sample_doctor), substring = true)).assertIsDisplayed()

        repeat(6) { tap(string(R.string.tutorial_next)) }
        assertShown(string(R.string.tutorial_pill_time_text))
        // One on the tutorial card, one on the Settings tab behind it
        composeRule.onAllNodesWithText(string(R.string.reminders_choose_time, ReminderSettings().pillTime.toString()))
            .assertCountEquals(2)

        tap(string(R.string.tutorial_skip))
        assertNotShown(string(R.string.tutorial_pill_time_text))
        // Back where Help was tapped
        tab(R.string.main_tab_settings).assertIsSelected()
        assertShown(string(R.string.settings_help))
        openTab(R.string.main_tab_prescriptions)
        composeRule.onNode(hasText(string(R.string.tutorial_sample_doctor), substring = true)).assertDoesNotExist()
    }

    @Test
    fun `reminders tab shows when medication runs out`() {
        openTab(R.string.main_tab_prescriptions)
        addPrescription(pillsPerBox = 30, boxesPerRepetition = 1, boxesTotal = 1)

        openTab(R.string.main_tab_settings)

        // Today's pill counts only if its time is still to come
        val firstDose = ReminderCalculator.nextPill(ReminderSettings(), LocalDateTime.now()).toLocalDate()
        val runOutDate = firstDose.plusDays(30).toString()
        assertShown(string(R.string.reminders_run_out_date, runOutDate))
    }
}
