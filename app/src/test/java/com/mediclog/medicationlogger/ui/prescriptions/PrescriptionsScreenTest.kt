package com.mediclog.medicationlogger.ui.prescriptions

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mediclog.medicationlogger.R
import com.mediclog.medicationlogger.data.Box
import com.mediclog.medicationlogger.data.Prescription
import com.mediclog.medicationlogger.ui.theme.MedicationLoggerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class PrescriptionsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val date = LocalDate.of(2026, 11, 2)

    private fun string(id: Int, number: Int) = RuntimeEnvironment.getApplication().getString(id, number)

    private fun buyLabel(count: Int) = string(R.string.prescriptions_buy_count, count)

    // Three boxes to a repetition, six in all
    private fun showPrescription(boxesBought: Int) {
        val prescription = Prescription(
            id = 1,
            medication = "Test medication",
            prescribedDate = date,
            prescribedBy = "Dr Test",
            pharmacy = "Test Pharmacy",
            pillsPerBox = 30,
            boxesPerRepetition = 3,
            boxesTotal = 6,
            boxesBought = boxesBought,
        )
        composeRule.setContent {
            MedicationLoggerTheme {
                PrescriptionsScreen(
                    state = PrescriptionsUiState(
                        items = listOf(PrescriptionItem(prescription, emptyList(), nextBoxNumber = boxesBought + 1)),
                    ),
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

    @Test
    fun `details read as labels with their values, counting boxes and pills`() {
        showPrescription(boxesBought = 0)

        composeRule.onNode(hasText("Per repetition") and hasText("3 boxes (90 pills)")).assertExists()
        composeRule.onNode(hasText("In total") and hasText("6 boxes (180 pills)")).assertExists()
    }

    @Test
    fun `buy offers a repetition's boxes and a single one`() {
        showPrescription(boxesBought = 0)

        composeRule.onNodeWithText(buyLabel(3)).assertExists()
        composeRule.onNodeWithText(buyLabel(1)).assertExists()
    }

    @Test
    fun `buying a repetition with fewer boxes left asks the expiry of only those`() {
        showPrescription(boxesBought = 4)

        composeRule.onNodeWithText(buyLabel(2)).performClick()

        composeRule.onNodeWithText(string(R.string.prescriptions_expiry_field, 5), substring = true).assertExists()
        composeRule.onNodeWithText(string(R.string.prescriptions_expiry_field, 6), substring = true).assertExists()
        composeRule.onAllNodesWithText(string(R.string.prescriptions_expiry_field, 7), substring = true).assertCountEquals(0)
    }

    @Test
    fun `with one box left only buy 1 shows`() {
        showPrescription(boxesBought = 5)

        composeRule.onNodeWithText(buyLabel(1)).assertExists()
        composeRule.onAllNodesWithText(buyLabel(2)).assertCountEquals(0)
    }

    private fun rowTop(boxNumber: Int) =
        composeRule.onNodeWithText("#$boxNumber").getUnclippedBoundsInRoot().top

    @Test
    @Config(qualifiers = "w412dp-h1280dp")
    fun `six box links fit in a row on a typical phone`() {
        val prescription = Prescription(
            id = 1,
            medication = "Test medication",
            prescribedDate = date,
            prescribedBy = "Dr Test",
            pharmacy = "Test Pharmacy",
            pillsPerBox = 30,
            boxesPerRepetition = 6,
            boxesTotal = 12,
        )
        val boxes = List(12) { index ->
            Box(
                id = index + 1L,
                prescriptionId = 1,
                boxNumber = index + 1,
                boughtDate = date,
                pillsLeft = 30,
                pillsTotal = 30,
            )
        }

        composeRule.setContent {
            MedicationLoggerTheme {
                PrescriptionsScreen(
                    state = PrescriptionsUiState(
                        items = listOf(PrescriptionItem(prescription, boxes, nextBoxNumber = boxes.size + 1)),
                    ),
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

        assertEquals(rowTop(1), rowTop(6))
        assertTrue(rowTop(7) > rowTop(6))
        assertEquals(rowTop(7), rowTop(12))
    }
}
