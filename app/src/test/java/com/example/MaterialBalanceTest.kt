package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.example.data.ChangeOrderEntity
import com.example.data.ChangeOrderItem
import com.example.data.ChangeOrderStatus
import com.example.data.CloudCompanyFinancialRecord
import com.example.data.CloudSyncUiState
import com.example.data.CompanyRoles
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.data.JobReceiptEntity
import com.example.data.ReceiptScanOutcome
import com.example.data.ScannedReceiptItem
import com.example.domain.ChangeOrderCalculator
import com.example.domain.EstimateCalculator
import com.example.domain.MaterialBalance
import com.example.domain.OverheadReceipts
import com.example.ui.EstimateListSummary
import com.example.ui.JobReceiptsCard
import com.example.ui.ReceiptScanReviewDialog
import com.example.ui.ReceiptSyncStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h891dp")
class MaterialBalanceTest {
    @get:Rule val rule = createComposeRule()

    private fun receipt(id: Long, total: Double) =
        JobReceiptEntity(id = id, estimateId = 1, vendorName = "Lowe's", totalAmount = total, createdAt = id)

    private fun balance(vararg totals: Double, tm: Boolean = false) = MaterialBalance.of(
        BigDecimal("1200"), BigDecimal("120"), totals.mapIndexed { i, t -> receipt(i + 1L, t) }, tm
    )

    @Test
    fun startsFromCostWithApprovedChangeOrdersAndRunsDown() {
        val rates = GlobalSettings(materialMarkupPct = 10.0)
        val calc = EstimateCalculator.calculate(
            listOf(EstimateLineItemEntity(id = 1, estimateId = 1, category = "Framing", itemName = "Lumber", qty = 1.0, unit = "each", wastePct = 0.0, unitMaterialCost = 1000.0, laborHours = 0.0)),
            rates
        )
        fun co(n: Long, cost: Double, status: ChangeOrderStatus) = ChangeOrderEntity(
            id = n, estimateId = 1, coNumber = "CO-$n", title = "Extra", status = status.wireValue,
            itemsJson = ChangeOrderItem.encodeListToJson(listOf(ChangeOrderItem(itemName = "Lumber", qty = 1.0, unitMaterialCost = cost, laborHours = 0.0, wastePct = 0.0)))
        )
        val cos = ChangeOrderCalculator.summarizeJob(calc, listOf(co(1, 200.0, ChangeOrderStatus.APPROVED), co(2, 900.0, ChangeOrderStatus.PENDING_APPROVAL)), rates)
        // Newest first, the way the database hands them over
        val b = MaterialBalance.of(calc, cos, listOf(receipt(2, 700.0), receipt(1, 600.5)), isTimeAndMaterials = false)
        assertEquals(BigDecimal("1200.00"), b.budget)
        assertEquals(BigDecimal("120.00"), b.markup)
        assertEquals(BigDecimal("599.50"), b.leftAfter[1L])
        assertEquals(BigDecimal("-100.50"), b.leftAfter[2L])
        assertTrue(b.isOver)
        assertEquals("Materials are over by $100.50.", b.shortStatus())
        assertEquals("This is coming out of your $120.00 material markup.", b.overNote())
    }

    @Test
    fun warnsBeforeAndAfterZero() {
        assertFalse(balance(1000.0).isLow)
        assertTrue(balance(1020.0).isLow)
        assertFalse(balance(1200.0).isOver)
        assertEquals("$0.00 left for materials.", balance(1200.0).shortStatus())
        assertTrue(balance(1400.0).overNote()!!.contains("whole"))
    }

    @Test
    fun timeAndMaterialsOnlyAddsUp() {
        val b = balance(500.0, 900.0, tm = true)
        assertEquals(BigDecimal("1400.00"), b.used)
        assertFalse(b.isOver)
        assertNull(b.shortStatus())
        assertTrue(b.leftAfter.isEmpty())
    }

    @Test
    fun overheadReceiptsKeepTheirDayAndStayApartFromTheMonthlyFigure() {
        val now = 1798568772265L
        assertEquals("2026-12-09", OverheadReceipts.isoDay("12/9/26", now))
        assertEquals("2026-12-09", OverheadReceipts.isoDay("12/09/2026 14:22", now))
        assertEquals("2026-12-09", OverheadReceipts.isoDay("2026-12-09", now))
        assertEquals("2026-12-29", OverheadReceipts.isoDay("smudged", now))
        val r = OverheadReceipts.record("Lowe's", "12/09/2026", 84.5, "Saw blades", now)
        assertTrue(Regex("^[a-zA-Z0-9_\\-]+$").matches(r.id))
        assertNull(r.toSavedMonthlyOverheadSnapshot())
        val snapshot = CloudCompanyFinancialRecord(id = "monthly_2026-12", recordType = "overhead", monthlyOverheadCost = 5000.0)
        val list = OverheadReceipts.list(listOf(snapshot, r))
        assertEquals(1, list.size)
        assertEquals("2026-12", list[0].yearMonth)
        assertEquals(BigDecimal("84.50"), list[0].amount)
    }

    private fun showCard(b: MaterialBalance, receipts: List<JobReceiptEntity>, admin: Boolean) = rule.setContent {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            JobReceiptsCard(1, receipts, b, isAdmin = admin, isOnline = true, onScanReceipt = {}, onAddManualReceipt = { _, _, _, _ -> }, onDeleteReceipt = {})
        }
    }

    @Test
    fun cardShowsWhatsLeftAndTheWarning() {
        showCard(balance(700.0, 600.0), listOf(receipt(2, 600.0), receipt(1, 700.0)), admin = true)
        rule.onNodeWithTag("material_balance_left").assertTextContains("-$100.00")
        rule.onNodeWithTag("material_balance_over").assertExists()
        rule.onNodeWithTag("job_receipt_left_after_1", useUnmergedTree = true).assertTextContains("$500.00 left")
        rule.onNodeWithTag("job_receipt_left_after_2", useUnmergedTree = true).assertTextContains("$100.00 over")
    }

    @Test
    fun crewDontSeeTheBudget() {
        showCard(balance(700.0), listOf(receipt(1, 700.0)), admin = false)
        rule.onAllNodesWithTag("material_balance_left").assertCountEquals(0)
        rule.onAllNodesWithTag("job_receipt_left_after_1", useUnmergedTree = true).assertCountEquals(0)
    }

    private fun item(name: String, cost: Double) = ScannedReceiptItem("", name, "General", 1.0, "each", cost)
    private val scan = ReceiptScanOutcome("Lowe's", "2026-12-29", listOf(item("Plywood", 150.0), item("Blade", 50.0)), paidTotal = 180.0)

    @Test
    fun discountIsSpreadOverTheTickedItems() {
        assertEquals(180.0, scan.selectedPaidAmount, 0.0)
        assertEquals(135.0, scan.copy(items = listOf(scan.items[0], scan.items[1].copy(selected = false))).selectedPaidAmount, 0.0)
        assertEquals(200.0, scan.copy(paidTotal = 0.0).selectedPaidAmount, 0.0)
    }

    private fun showReview(admin: Boolean, onJob: (Long?, Double) -> Unit = { _, _ -> }, onOverhead: (Double) -> Unit = {}) = rule.setContent {
        ReceiptScanReviewDialog(
            outcome = scan,
            availableEstimates = listOf(EstimateListSummary(EstimateEntity(id = 7, clientName = "Pat", projectTitle = "Deck"), 1, BigDecimal.TEN)),
            activeEstimateId = 7, syncStatus = ReceiptSyncStatus.Ready,
            cloudSyncState = CloudSyncUiState(currentUserRole = if (admin) CompanyRoles.ADMIN else CompanyRoles.MEMBER),
            isOnline = true, onToggleItem = {}, onLogAsJobExpense = { id, _, paid -> onJob(id, paid) }, onLogAsOverhead = { _, paid -> onOverhead(paid) },
            onApplyPriceBookOnly = {}, onApplyToEstimateAndPriceBook = {}, onRetryCloudSync = {}, onDismiss = {}
        )
    }

    @Test
    fun jobGetsWhatWasPaidAndItCanBeCorrected() {
        var got: Pair<Long?, Double>? = null
        showReview(admin = true, onJob = { id, paid -> got = id to paid })
        rule.onNodeWithTag("receipt_paid_input").performScrollTo().performTextReplacement("171.25")
        rule.onNodeWithTag("receipt_log_job_expense_button").performClick()
        assertEquals(7L to 171.25, got)
    }

    @Test
    fun theScansSentenceIsSavedUnlessAnItemIsUnticked() {
        var notes = ""
        var outcome by mutableStateOf(scan.copy(summary = "Plywood and a saw blade."))
        rule.setContent {
            ReceiptScanReviewDialog(
                outcome = outcome,
                availableEstimates = listOf(EstimateListSummary(EstimateEntity(id = 7, clientName = "Pat", projectTitle = "Deck"), 1, BigDecimal.TEN)),
                activeEstimateId = 7, syncStatus = ReceiptSyncStatus.Ready, cloudSyncState = CloudSyncUiState(currentUserRole = CompanyRoles.ADMIN),
                isOnline = true, onToggleItem = {}, onLogAsJobExpense = { _, said, _ -> notes = said }, onLogAsOverhead = { _, _ -> },
                onApplyPriceBookOnly = {}, onApplyToEstimateAndPriceBook = {}, onRetryCloudSync = {}, onDismiss = {}
            )
        }
        rule.onNodeWithTag("receipt_log_job_expense_button").performClick()
        assertEquals("Plywood and a saw blade.", notes)
        rule.runOnIdle { outcome = outcome.copy(items = listOf(outcome.items[0], outcome.items[1].copy(selected = false))) }
        rule.onNodeWithTag("receipt_log_job_expense_button").performClick()
        assertEquals("", notes)
        rule.onNodeWithTag("receipt_expense_notes_input").performScrollTo().performTextReplacement("Plywood for the porch")
        rule.onNodeWithTag("receipt_log_job_expense_button").performClick()
        assertEquals("Plywood for the porch", notes)
    }

    @Test
    fun receiptCanGoToOverheadInstead() {
        var got = 0.0
        showReview(admin = true, onOverhead = { got = it })
        rule.onNodeWithTag("receipt_job_picker_field").performScrollTo().performClick()
        rule.onNodeWithTag("receipt_overhead_choice").performClick()
        rule.onAllNodesWithTag("receipt_log_job_expense_button").assertCountEquals(0)
        rule.onNodeWithTag("receipt_log_overhead_button").performClick()
        assertEquals(180.0, got, 0.0)
    }

    @Test
    fun crewCantPickOverhead() {
        showReview(admin = false)
        rule.onNodeWithTag("receipt_job_picker_field").performScrollTo().performClick()
        rule.onAllNodesWithTag("receipt_overhead_choice").assertCountEquals(0)
    }
}
