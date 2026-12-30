package com.example

import com.example.ui.lowestMarginFirst
import com.example.domain.PnlCostBasis
import androidx.compose.ui.test.performTextReplacement
import com.example.data.ClientEntity
import com.example.data.PriceBookItemEntity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ChangeOrderEntity
import com.example.data.ChangeOrderStatus
import com.example.data.CompanyRoles
import com.example.data.DeckPlanStore
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GeminiAiService
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.LaborEntryEntity
import com.example.data.SettingsStore
import com.example.ui.AppTab
import com.example.ui.JobSiteApp
import com.example.ui.JobSiteViewModel
import com.example.ui.theme.JobSiteQuoteTheme
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The whole app with a sample job open on the Estimate tab. Set SCREEN_DIR to save pictures of what it draws. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-night-xxhdpi")
class EstimateScreenTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private lateinit var db: JobSiteDatabase
    private lateinit var repo: JobSiteRepository
    private lateinit var vm: JobSiteViewModel

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        DeckPlanStore.init(context)
        db = Room.inMemoryDatabaseBuilder(context, JobSiteDatabase::class.java).allowMainThreadQueries().build()
        repo = JobSiteRepository(context, db, SettingsStore(context))
    }

    @After
    fun close() {
        // The view model may still be reading, and a read after the database closes fails whichever test runs next
        if (::vm.isInitialized) {
            val work = vm.viewModelScope.coroutineContext[Job]!!
            work.cancel()
            val giveUp = System.currentTimeMillis() + 10_000
            while (!work.isCompleted && System.currentTimeMillis() < giveUp) { idle(); Thread.sleep(5) }
        }
        db.close()
    }

    private fun line(id: Long, cat: String, name: String, qty: Double, unit: String, cost: Double, hours: Double) =
        EstimateLineItemEntity(id = id, estimateId = 1, category = cat, itemName = name, qty = qty, unit = unit, wastePct = 0.0, unitMaterialCost = cost, laborHours = hours, sortOrder = id.toInt())

    private fun start(role: String = CompanyRoles.ADMIN, lines: Boolean = true) {
        runBlocking {
            repo.upsertEstimateFromCloud(EstimateEntity(
                id = 1, projectTitle = "Basement bathroom", clientName = "Sample client", jobAddress = "12 Sample Rd",
                scopeNotes = "Stack sticks out on the left wall. Client wants the light switch by the new door.",
                proposalScopeNarrative = "Tear out the drop ceiling and the damaged drywall. Frame one new wall and hang moisture-resistant drywall. Set a new tub, tile the floor, and move the door to the hall side.",
                lastUpdatedByName = "Sample"
            ))
            if (lines) repo.addLineItems(listOf(
                line(1, "Demo", "Tear out drop ceiling", 253.0, "sq ft", 0.0, 3.5),
                line(2, "Demo", "Tear out drywall", 1.0, "each", 0.0, 7.5).copy(needsVerification = true, verificationNote = "measure the left wall"),
                line(3, "Framing", "2x4x8 stud", 18.0, "each", 3.98, 6.0).copy(matchedSkuCode = "1000221"),
                line(4, "Drywall", "Moisture-resistant drywall 4x8", 22.0, "sheet", 18.5, 11.0),
                line(5, "Drywall", "Tub, 60 inch alcove", 1.0, "each", 0.0, 0.0)
            ))
            repo.setActiveEstimate(1)
        }
        vm = JobSiteViewModel(repo, GeminiAiService(), userRole = role)
        vm.selectTab(AppTab.ESTIMATE)
        rule.setContent { JobSiteQuoteTheme { JobSiteApp(vm) } }
        rule.waitUntil(15_000) { idle(); vm.uiState.value.activeEstimate?.id == 1L && (!lines || vm.uiState.value.lineItems.size == 5) }
        rule.waitForIdle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun picture(name: String) {
        val dir = System.getenv("SCREEN_DIR") ?: return
        rule.waitForIdle()
        rule.runOnUiThread {
            val v = rule.activity.window.decorView
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(b))
            File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun scrollTo(tag: String) = rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTestTag(tag))

    @Test
    fun theQuoteOpensOnTheRoomBoxAndTheItems() {
        start()
        picture("quote")
        rule.onNodeWithText("Basement bathroom").assertIsDisplayed()
        rule.onNodeWithTag("room_box_text").assertIsDisplayed()
        rule.onNodeWithText("On this quote (5)").assertIsDisplayed()
        rule.onNodeWithTag("quote_total").assertIsDisplayed()
        rule.onNodeWithTag("admin_estimate_margin_badge", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("line_needs_2", useUnmergedTree = true).assertTextContains("Check on site: measure the left wall")
        // One clock, at the top, and one bar at the top
        rule.onNodeWithTag("header_clock_button").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithTag("time_clock_bubble").fetchSemanticsNodes().isEmpty())
        scrollTo("line_item_card_5")
        rule.onNodeWithTag("line_needs_5", useUnmergedTree = true).assertTextContains("No price", substring = true)
        rule.onNodeWithText("Tear out drywall").performScrollTo().performClick()
        rule.onNodeWithTag("delete_line_item_button_2").assertExists()
        picture("quote-item-open")
    }

    @Test
    // A text box in a window never settles in this test library on wider screens
    @Config(qualifiers = "w320dp-h891dp-night-xxhdpi")
    fun checkQuoteFindsWhatTheEgressNeedsAndAddsIt() {
        start()
        runBlocking { repo.addLineItems(listOf(line(6, "Windows", "Egress Window Well and Inswing Casement Window", 1.0, "each", 1850.0, 16.0).copy(verificationNote = "excavation, cut concrete, and install"))) }
        vm.runDeckCheck(1)
        rule.waitUntil(10_000) { idle(); vm.deckCheck.value?.kind == com.example.domain.CheckKind.EGRESS }
        rule.onNodeWithTag("egress_gap").assertExists()
        vm.saveEgressPlan(vm.deckCheck.value!!.egressPlan!!.copy(block = true, digPrice = 600.0))
        rule.waitUntil(10_000) { idle(); vm.deckCheck.value?.egressPlan?.block == true }
        rule.onNodeWithText("Apply egress fixes").performClick()
        rule.waitUntil(10_000) { idle(); vm.uiState.value.lineItems.size > 6 }
        val lines = vm.uiState.value.lineItems
        assertEquals(2.0 to 600.0, lines.single { it.itemName.startsWith("Excavator") }.let { it.qty to it.unitMaterialCost })
        assertEquals(18.0, lines.single { it.id == 6L }.laborHours, 0.0)
        // Nothing left, so the next check is for the quote's own trade, and the price is there for the next egress
        vm.runDeckCheck(1)
        rule.waitUntil(10_000) { idle(); vm.deckCheck.value.let { it != null && it.kind != com.example.domain.CheckKind.EGRESS && it.labor?.egress == null } }
        assertEquals(600.0, DeckPlanStore.egressDigPrice(), 0.0)
    }

    @Test
    fun puttingARoomOnSavesItAndKeepsTheWordsIfTheAiCantRun() {
        start()
        rule.onNodeWithTag("room_box_put_on").assertIsNotEnabled()
        rule.onNodeWithTag("room_box_text").performTextInput("Hall, 4 by 12. Patch and paint")
        rule.onNodeWithTag("room_box_goes_in", useUnmergedTree = true).assertTextContains("Goes under Hall.")
        rule.onNodeWithTag("room_box_put_on").performClick()
        rule.waitUntil(10_000) { idle(); vm.uiState.value.activeEstimate!!.scopeNotes.contains("4 by 12. Patch and paint") }
        assertTrue(vm.uiState.value.activeEstimate!!.scopeNotes.startsWith("Stack sticks out"))
        assertEquals(listOf("Hall"), vm.walkSheet(1).rooms.map { it.name })
        rule.waitUntil(15_000) { idle(); rule.onAllNodesWithTag("room_box_try_again").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("room_box_rooms").assertIsDisplayed()
        picture("quote-no-ai")
    }

    @Test
    fun aWholeSheetsPriceIsStoppedOnALinePricedByTheFoot() {
        start()
        runBlocking { repo.updateLineItem(repo.getLineItemsSnapshot(1).first { it.id == 2L }.copy(unit = "sq ft", qty = 976.0, unitMaterialCost = 0.45)) }
        rule.waitUntil(10_000) { idle(); vm.uiState.value.lineItems.any { it.unitMaterialCost == 0.45 } }
        rule.waitForIdle()
        rule.onNodeWithText("Tear out drywall").performScrollTo().performClick()
        val price = rule.onNode(hasSetTextAction() and hasText("Unit $"))
        price.performScrollTo().performTextReplacement("38.98")
        rule.onNodeWithTag("whole_price_2").assertTextContains("Not saved", substring = true)
        rule.waitForIdle()
        assertEquals(0.45, runBlocking { repo.getLineItemsSnapshot(1).first { it.id == 2L }.unitMaterialCost }, 0.0)
        price.performTextReplacement("0.5")
        rule.waitUntil(10_000) { idle(); runBlocking { repo.getLineItemsSnapshot(1).first { it.id == 2L }.unitMaterialCost } == 0.5 }
        rule.onNodeWithTag("whole_price_2").assertDoesNotExist()
    }

    @Test
    fun aBoardsPriceByTheFootTurnsIntoBoardsWithATap() {
        start()
        runBlocking { repo.updateLineItem(repo.getLineItemsSnapshot(1).first { it.id == 2L }.copy(itemName = "MDF Baseboard", unit = "ln ft", qty = 77.0, unitMaterialCost = 8.48)) }
        rule.waitUntil(10_000) { idle(); vm.uiState.value.lineItems.any { it.unitMaterialCost == 8.48 } }
        rule.waitForIdle()
        rule.onNodeWithTag("line_needs_2", useUnmergedTree = true).performScrollTo().assertTextContains("whole board's price", substring = true)
        rule.onNodeWithText("MDF Baseboard").performClick()
        picture("quote-whole-board")
        rule.onNodeWithTag("by_piece_12-ft_2").performScrollTo().performClick()
        rule.waitUntil(10_000) { idle(); vm.uiState.value.lineItems.any { it.unit == "board" && it.qty == 7.0 } }
        rule.waitForIdle()
        rule.onNodeWithTag("whole_piece_2").assertDoesNotExist()
    }

    /** Menus and pages open in their own window, so they get their own picture. */
    private fun popupPicture(name: String) {
        val dir = System.getenv("SCREEN_DIR") ?: return
        rule.waitForIdle()
        rule.runOnUiThread {
            val v = android.view.inspector.WindowInspector.getGlobalWindowViews().last()
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(b))
            File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-notnight-xhdpi")
    fun fitsASmallPhoneInDaylight() {
        start()
        rule.runOnIdle { vm.setCrewCostPerHour(35.0) }
        rule.waitForIdle()
        picture("quote-small-light")
        listOf("room_box_text", "quote_total", "quote_deck_check_button", "view_proposal_quick_button", "header_clock_button", "estimate_more_button", "estimate_section_invoice")
            .forEach { rule.onNodeWithTag(it).assertIsDisplayed() }
    }

    @Test
    fun everythingElseIsUnderAddOrTheDots() {
        start()
        rule.onNodeWithTag("quote_add_button").performClick()
        listOf("estimate_add_item_button", "quote_type_item_button", "quote_walk_through_button", "quote_ai_estimate_button", "quote_inline_scan_barcode_button", "quote_inline_scan_receipt_button", "quote_import_material_pdf_button", "quote_use_template_button")
            .forEach { rule.onNodeWithTag(it).assertExists() }
        popupPicture("add-menu")
        rule.onNodeWithTag("estimate_add_item_button").performClick()
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithTag("quote_use_template_button").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theDotsOpenEachPage() {
        start()
        for ((row, shows) in listOf(
            "more_rates" to "estimate_rates_markups_tax_card", "more_ai" to "quote_refine_ai_button", "more_status" to "estimate_header_scope_status_chip",
            "more_start_job" to "estimate_mark_quote_won_button", "more_close_out" to "close_out_estimate_button", "line_item_field_guide_toggle" to "line_item_field_guide"
        )) {
            rule.onNodeWithTag("estimate_more_button").performClick()
            rule.onNodeWithTag(row).performClick()
            rule.onNodeWithTag(shows).assertExists()
            rule.onNodeWithTag("quote_tool_close").performClick()
            rule.waitForIdle()
        }
        rule.onNodeWithTag("estimate_more_button").performClick()
        popupPicture("dots-menu")
        rule.onNodeWithTag("more_photos").performClick()
        assertTrue(rule.onAllNodesWithText("receipt", substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun scopeOpensOnTheScope() {
        start()
        rule.onNodeWithTag("estimate_section_scope").performClick()
        rule.waitForIdle()
        picture("scope")
        rule.onNodeWithTag("scope_words").assertIsDisplayed()
        rule.onNodeWithTag("scope_site_notes").assertIsDisplayed()
        rule.onNodeWithTag("edit_scope_narrative_button").assertIsDisplayed()
        rule.onNodeWithText("1 thing to check").assertExists()
        assertTrue(rule.onAllNodesWithTag("shopping_list_check_1").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithTag("scope_row_materials").performScrollTo().performClick()
        rule.onNodeWithTag("shopping_list_check_1").assertExists()
        rule.onNodeWithTag("copy_field_pull_list_button").assertExists()
        rule.onNodeWithTag("shopping_list_check_1").performScrollTo()
        picture("scope-materials")
    }

    private fun top(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top

    private fun hour(id: Long, name: String, daysAgo: Int, hours: Int) = (System.currentTimeMillis() - daysAgo * 86_400_000L).let {
        LaborEntryEntity(id = id, estimateId = 1, workerUid = name, workerName = name, startedAt = it - hours * 3_600_000L, endedAt = it)
    }

    @Test
    fun fieldOpensOnTheClockAndTheDailyLog() {
        start()
        runBlocking { (1..5).forEach { repo.upsertLaborEntry(hour(it.toLong(), "Worker $it", it, 2)) } }
        rule.onNodeWithTag("estimate_section_field").performClick()
        rule.waitUntil(10_000) { idle(); rule.onAllNodesWithTag("labor_show_all").fetchSemanticsNodes().isNotEmpty() }
        picture("field")
        rule.onNodeWithTag("labor_start_button").assertIsDisplayed()
        rule.onNodeWithTag("field_daily_log").assertIsDisplayed()
        assertTrue(top("labor_start_button") < top("field_daily_log"))
        assertTrue(rule.onAllNodesWithText("Worker 5").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithTag("labor_show_all").performClick()
        scrollTo("field_daily_log")
        rule.onNodeWithText("Worker 5").assertExists()
        scrollTo("voice_memos_card")
        rule.onNodeWithTag("offline_quick_note_input").assertExists()
        picture("field-notes")
        scrollTo("field_photos")
        rule.onNodeWithTag("field_photos").performClick()
        rule.onNodeWithTag("quote_tool_close").assertExists()
    }

    @Test
    fun invoiceOpensOnWhatsOwedAndFoldsTheSettings() {
        start()
        rule.onNodeWithTag("estimate_section_invoice").performClick()
        rule.waitForIdle()
        picture("invoice-empty")
        rule.onNodeWithTag("tm_invoice_empty").assertExists()
        rule.onNodeWithTag("tm_invoice_generate_pdf").assertIsNotEnabled()
        runBlocking { repo.upsertLaborEntry(hour(1, "Worker 1", 1, 2)) }
        rule.waitUntil(10_000) { idle(); rule.onAllNodesWithTag("tm_invoice_balance").fetchSemanticsNodes().isNotEmpty() }
        picture("invoice")
        rule.onNodeWithTag("tm_invoice_balance").assertIsDisplayed()
        rule.onNodeWithTag("tm_invoice_generate_pdf").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("Terms").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithTag("tm_invoice_options").performScrollTo().performClick()
        rule.onNodeWithText("Terms").assertExists()
        rule.onNodeWithTag("tm_invoice_options").performScrollTo().performClick()
        rule.onNodeWithTag("tm_invoice_lines").performScrollTo().performClick()
        rule.onNodeWithText("Worker 1", substring = true).assertExists()
        scrollTo("invoice_billing_row")
        rule.onNodeWithTag("invoice_billing_row").performClick()
        rule.onNodeWithText("Time & Materials job").assertExists()
        scrollTo("job_receipts_card_1")
        picture("invoice-receipts")
    }

    /** Types a time and material job into the box that's open and adds it. */
    private fun typeTmJob(name: String, client: String = "") {
        rule.onNodeWithTag("new_tm_add").assertIsNotEnabled()
        rule.onNodeWithTag("new_tm_name").performTextInput(name)
        if (client.isNotEmpty()) rule.onNodeWithTag("new_tm_client").performTextInput(client)
        popupPicture("tm-box")
        rule.onNodeWithTag("new_tm_add").performClick()
    }

    private fun tmJob(title: String): EstimateEntity {
        rule.waitUntil(10_000) { idle(); vm.uiState.value.acceptedScheduledJobs.any { it.estimate.projectTitle == title && it.estimate.isTimeAndMaterials } }
        rule.waitForIdle()
        return vm.uiState.value.acceptedScheduledJobs.single { it.estimate.projectTitle == title }.estimate
    }

    @Test
    // A text box in a window never settles in this test library on wider screens
    @Config(qualifiers = "w320dp-h891dp-night-xxhdpi")
    fun aTimeAndMaterialJobCanBeAddedFromHomeWithNoQuote() {
        start()
        runBlocking { db.clientDao().insertClient(ClientEntity(id = 7, name = "Sample Client Two", address = "9 Example St")) }
        goTo("hub")
        rule.onNodeWithTag("hub_photo_button").performClick()
        popupPicture("tm-photo-list")
        rule.onNodeWithTag("hub_photo_new_tm").performClick()
        typeTmJob("Fix a gate", "sample client two")
        val gate = tmJob("T&M – Fix a gate")
        assertEquals(7L to "9 Example St", gate.clientId to gate.jobAddress)
        assertEquals("Sample Client Two", gate.clientName)
        // Goes straight on to the picture for that job
        rule.waitUntil(10_000) { idle(); rule.onAllNodesWithText("T&M – Fix a gate", substring = true).fetchSemanticsNodes().size > 1 }
    }

    @Test
    @Config(qualifiers = "w320dp-h891dp-night-xxhdpi")
    fun aNoteCanGoOnATimeAndMaterialJobTypedInThere() {
        start(role = CompanyRoles.MEMBER)
        goTo("hub")
        rule.onNodeWithTag("hub_note_button").performClick()
        rule.onNodeWithTag("hub_note_job").performClick()
        rule.onNodeWithTag("hub_note_new_tm").performClick()
        typeTmJob("Haul brush")
        val id = tmJob("T&M – Haul brush").id
        rule.onNodeWithTag("hub_quick_note_input").performTextInput("Two loads")
        rule.onNodeWithTag("hub_save_note_button").performClick()
        rule.waitUntil(10_000) { idle(); runBlocking { repo.getPendingQuickNotes(id) }.any { it.noteText == "Two loads" } }
    }

    @Test
    @Config(qualifiers = "w320dp-h891dp-night-xxhdpi")
    fun theClockAndDailyLogTakeATimeAndMaterialJobTypedInThere() {
        start()
        goTo("hub")
        rule.onNodeWithTag("header_clock_button").performClick()
        // It offers the open job first
        rule.onNodeWithText("Change").performClick()
        popupPicture("tm-clock-list")
        rule.onNodeWithTag("clock_new_tm").performClick()
        typeTmJob("Patch a roof")
        rule.onNodeWithTag("bubble_clock_in").performScrollTo().performClick()
        val id = tmJob("T&M – Patch a roof").id
        rule.waitUntil(10_000) { idle(); vm.laborEntries.value.any { it.estimateId == id && it.isRunning } }
        rule.onNodeWithTag("hub_daily_log").performClick()
        rule.waitUntil(10_000) { idle(); rule.onAllNodesWithTag("daily_log_add_job").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("daily_log_add_job").performScrollTo().performClick()
        rule.onNodeWithTag("daily_log_new_tm").performScrollTo().performClick()
        typeTmJob("Clean gutters")
        val gutters = tmJob("T&M – Clean gutters").id
        rule.waitUntil(10_000) { idle(); vm.dailyLogAnswers.value.keys.any { it.jobId == gutters && it.question == null } }
    }

    @Test
    @Config(qualifiers = "w320dp-h891dp-night-xxhdpi")
    fun theCalendarAndJobsListTakeOneToo() {
        start()
        goTo("calendar")
        rule.onNodeWithTag("calendar_add").performClick()
        rule.onNodeWithTag("calendar_add_job").performClick()
        rule.onNodeWithTag("calendar_new_tm").performClick()
        typeTmJob("Hang a door")
        tmJob("T&M – Hang a door")
        rule.waitUntil(10_000) { idle(); rule.onAllNodesWithText("T&M – Hang a door", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Cancel").performClick()
        goTo("hub")
        rule.onNodeWithTag("estimate_switcher_button").performClick()
        popupPicture("tm-jobs-list")
        rule.onNodeWithTag("jobs_new_tm").performClick()
        typeTmJob("Move a shed")
        val shed = tmJob("T&M – Move a shed").id
        rule.waitUntil(10_000) { idle(); vm.uiState.value.let { it.selectedTab == AppTab.ESTIMATE && it.activeEstimate?.id == shed } }
    }

    private fun gone(tag: String) = assertTrue(tag, rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty())

    private fun goTo(tab: String) { rule.onNodeWithTag("nav_tab_$tab").performClick(); rule.waitForIdle() }

    @Test
    fun everyScreenSaysItsNameAndHasTheClock() {
        start()
        for ((tab, title) in listOf("hub" to "Home", "calendar" to "Calendar", "clients" to "Clients", "more" to "More")) {
            goTo(tab)
            rule.onNodeWithTag("header_title").assertTextContains(title)
            rule.onNodeWithTag("header_clock_button").assertIsDisplayed()
            gone("time_clock_bubble")
            gone("header_back")
            picture("tab-$tab")
        }
        listOf("nav_tab_price_book", "nav_tab_profit_loss").forEach(::gone)
    }

    @Test
    fun homeShowsJobsFirstAndOpensAChangeOrderToAnswer() {
        start()
        runBlocking {
            repo.upsertEstimateFromCloud(EstimateEntity(id = 2, projectTitle = "Deck repair", clientName = "Another client", jobAddress = "8 Example St", status = EstimateStatus.WON_IN_PROGRESS.wireValue, updatedAt = System.currentTimeMillis()))
            db.changeOrderDao().insertChangeOrder(ChangeOrderEntity(id = 9, estimateId = 2, coNumber = "CO-1", title = "Replace two joists", status = ChangeOrderStatus.PENDING_APPROVAL.wireValue))
        }
        goTo("hub")
        rule.waitUntil(10_000) { idle(); rule.onAllNodesWithTag("hub_request_9").fetchSemanticsNodes().isNotEmpty() }
        picture("home")
        rule.onNodeWithTag("hub_active_job_card_2").assertIsDisplayed()
        assertTrue(top("hub_active_job_card_2") < top("hub_daily_log"))
        assertTrue(top("hub_daily_log") < top("hub_request_9"))
        rule.onNodeWithTag("hub_photo_button").performClick()
        rule.onNodeWithTag("hub_photo_job_2").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithTag("hub_note_button").performClick()
        rule.onNodeWithTag("hub_save_note_button").assertIsNotEnabled()
        popupPicture("home-note")
        rule.onNodeWithTag("hub_note_job").performClick()
        rule.onNodeWithTag("hub_note_job_2").performClick()
        rule.onNodeWithTag("hub_quick_note_input").performTextInput("Bring the long ladder")
        rule.onNodeWithTag("hub_save_note_button").performClick()
        rule.waitUntil(10_000) { idle(); runBlocking { repo.getPendingQuickNotes(2) }.any { it.noteText == "Bring the long ladder" } }
        rule.onNodeWithTag("hub_request_9").performClick()
        rule.waitUntil(10_000) { idle(); vm.focusedChangeOrderTarget.value == null }
        assertEquals(AppTab.ESTIMATE, vm.uiState.value.selectedTab)
        assertEquals(2L, vm.uiState.value.activeEstimate?.id)
        rule.onNodeWithTag("scope_words").assertExists()
        popupPicture("home-change-order")
    }

    @Test
    fun aJumpToTheScopeFromThePreviewLandsThere() {
        start()
        vm.selectTab(AppTab.PROPOSAL)
        rule.waitForIdle()
        rule.runOnUiThread { vm.jumpToFieldScopeSummary() }
        rule.waitForIdle()
        rule.onNodeWithTag("scope_words").assertIsDisplayed()
    }

    @Test
    fun thePriceBookOpensOnSearchAndTheItems() {
        start()
        runBlocking {
            val old = System.currentTimeMillis() - 40 * 86_400_000L
            listOf(
                PriceBookItemEntity("1000221", "2x4x8 stud", "Framing", "each", 3.98, 0.33, old, "Lowe's"),
                PriceBookItemEntity("1000333", "2x6x10 stud", "Framing", "each", 7.42, 0.4, System.currentTimeMillis(), "AI Find: Lowe's"),
                PriceBookItemEntity("CUSTOM-4F2A", "Dumpster, 15 yard", "Demo", "each", 0.0, 0.0, old, "Manual Entry")
            ).forEach { repo.upsertPriceBookItem(it) }
        }
        vm.selectTab(AppTab.PRICE_BOOK)
        rule.waitUntil(15_000) { idle(); vm.uiState.value.priceBook.any { it.lowes_item_number == "1000333" } }
        rule.waitForIdle()
        picture("price-book")
        rule.onNodeWithTag("pricebook_search_input").assertIsDisplayed()
        rule.onNodeWithTag("add_pricebook_item_button").assertIsDisplayed()
        rule.onNodeWithTag("batch_refresh_prices_button").assertIsDisplayed()
        // Scanning, importing and backups wait behind the three dots
        val rare = listOf("pricebook_scan_barcode_button", "scan_receipt_button", "import_pricebook_pdf_button", "import_pricebook_csv_button",
            "export_pricebook_csv_button", "export_pricebook_json_button", "import_pricebook_json_button", "pricebook_info_button")
        rare.forEach(::gone)
        rule.onNodeWithTag("pricebook_more_button").performClick()
        rare.forEach { rule.onNodeWithTag(it).assertExists() }
        popupPicture("price-book-dots")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        vm.selectTab(AppTab.PRICE_BOOK)
        rule.waitForIdle()

        // Words in any order, and the results are right under the search
        rule.onNodeWithTag("pricebook_search_input").performTextInput("stud 2x6")
        rule.waitForIdle()
        gone("batch_refresh_prices_button")
        rule.onNodeWithTag("pricebook_check_number_1000333", useUnmergedTree = true).assertIsDisplayed()
        picture("price-book-search")
        rule.onNodeWithTag("pricebook_item_1000333").assertIsDisplayed().performClick()
        rule.waitForIdle()
        popupPicture("price-book-item")
        rule.onNodeWithTag("pricebook_price_input").performTextReplacement("8.10")
        rule.onNodeWithTag("pricebook_edit_save_button").performScrollTo().performClick()
        rule.waitUntil(15_000) { idle(); vm.uiState.value.priceBook.any { it.lowes_item_number == "1000333" && it.unitCost == 8.10 } }

        // Deleting asks first
        rule.onNodeWithTag("pricebook_item_1000333").performClick()
        rule.onNodeWithTag("pricebook_delete_button").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(vm.uiState.value.priceBook.any { it.lowes_item_number == "1000333" })
        rule.onNodeWithText("Cancel").performClick()

        // What wasn't found carries over to Add
        rule.onNodeWithTag("pricebook_search_input").performTextReplacement("Copper gutter")
        rule.onNodeWithTag("add_pricebook_item_button").performClick()
        rule.onNodeWithTag("pricebook_name_input").assertTextContains("Copper gutter")
    }

    @Test
    fun anItemCanBeTypedInByHand() {
        start()
        // The Find button already says what needs looking up, so the Price Book note doesn't say it again
        rule.onNodeWithTag("quote_look_up_all_button").assertExists()
        gone("estimate_pricebook_sync_banner")
        rule.onNodeWithTag("quote_add_button").performClick()
        rule.onNodeWithText("Type it in myself").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("type_item_add").assertIsNotEnabled()
        rule.onNodeWithTag("type_item_name").performTextInput("Vinyl plank flooring")
        rule.onNodeWithTag("type_item_category").assertTextContains("Flooring")
        rule.onNodeWithTag("type_item_qty").performTextInput("253")
        rule.onNodeWithTag("type_item_unit").performTextReplacement("sq ft")
        rule.onNodeWithTag("type_item_price").performTextInput("2.89")
        rule.onNodeWithTag("type_item_labor").performTextInput("12")
        rule.onNodeWithTag("type_item_waste").assertTextContains("10")
        rule.onNodeWithTag("type_item_waste").performTextReplacement("12")
        rule.onNodeWithTag("type_item_number").performTextInput("5551234")
        popupPicture("type-item")
        rule.onNodeWithTag("type_item_save").performScrollTo().performClick()
        rule.onNodeWithTag("type_item_add").performScrollTo().performClick()
        rule.waitUntil(15_000) { idle(); vm.uiState.value.lineItems.size == 6 }
        val line = vm.uiState.value.lineItems.first { it.itemName == "Vinyl plank flooring" }
        assertEquals(listOf<Any?>("Flooring", 253.0, "sq ft", 12.0, 2.89, 12.0, "5551234"),
            listOf(line.category, line.qty, line.unit, line.wastePct, line.unitMaterialCost, line.laborHours, line.matchedSkuCode))
        assertEquals(true, vm.numberMarks.value["5551234"])
        rule.waitUntil(15_000) { idle(); vm.uiState.value.priceBook.any { it.lowes_item_number == "5551234" && it.unitCost == 2.89 } }
    }

    @Test
    fun profitAndLossShowsWhatsKeptThenTheWorstJobs() {
        start()
        runBlocking {
            // Six won jobs, each with different labor hours, so each has its own margin
            (2L..7L).forEach { id ->
                repo.upsertEstimateFromCloud(EstimateEntity(
                    id = id, projectTitle = "Job $id", clientName = "Client $id", status = EstimateStatus.WON_IN_PROGRESS.wireValue
                ))
                repo.addLineItems(listOf(line(id * 10, "Framing", "Lumber for job $id", 1.0, "each", 1000.0, (8 - id) * 5.0).copy(estimateId = id)))
            }
        }
        vm.setCrewCostPerHour(40.0)
        vm.selectTab(AppTab.PROFIT_LOSS)
        rule.waitUntil(15_000) { idle(); vm.uiState.value.pnlSummary.jobRows.size == 6 }
        rule.waitForIdle()
        picture("pnl")
        rule.onNodeWithTag("pnl_kept").assertIsDisplayed()
        val sorted = lowestMarginFirst(vm.uiState.value.pnlSummary.jobRows, PnlCostBasis.QUOTED)
        assertEquals(sorted.map { it.marginPct }.sorted(), sorted.map { it.marginPct })
        val list = rule.onNodeWithTag("pnl_dashboard_list")
        list.performScrollToNode(hasTestTag("pnl_job_row_${sorted.first().estimate.id}"))
        // Five jobs, then a button for the rest
        list.performScrollToNode(hasTestTag("pnl_show_all_jobs"))
        gone("pnl_job_row_${sorted.last().estimate.id}")
        list.performScrollToNode(hasTestTag("pnl_row_worker_cost"))
        picture("pnl-rows")
        gone("pnl_worker_cost_card")
        for (row in listOf("pnl_row_labor", "pnl_row_charts", "pnl_row_win_rate", "pnl_row_target", "pnl_row_overhead", "pnl_row_worker_cost")) {
            list.performScrollToNode(hasTestTag(row))
            rule.onNodeWithTag(row).performClick()
            rule.waitForIdle()
            if (row == "pnl_row_worker_cost") rule.onNodeWithTag("pnl_worker_cost_card").assertExists()
            list.performScrollToNode(hasTestTag(row))
            rule.onNodeWithTag(row).performClick()
        }
        list.performScrollToNode(hasTestTag("pnl_show_all_jobs"))
        rule.onNodeWithTag("pnl_show_all_jobs").performClick()
        list.performScrollToNode(hasTestTag("pnl_job_row_${sorted.last().estimate.id}"))
        // Going by what was spent, the words say so
        list.performScrollToNode(hasTestTag("pnl_cost_basis"))
        rule.onNodeWithTag("pnl_cost_basis").performClick()
        rule.onNodeWithText("What was spent").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("pnl_made").assertExists()
        rule.onNodeWithText("Made").assertExists()
        assertEquals(PnlCostBasis.ACTUALS, vm.uiState.value.pnlCostBasis)
    }

    @Test
    fun clientsOpenOnSearchThenNames() {
        start()
        val old = System.currentTimeMillis() - 90 * 86_400_000L
        runBlocking {
            repo.saveClient(ClientEntity(name = "Zoe Sample", phone = "555-010-0199", address = "9 Example Ave"))
            repo.saveClient(ClientEntity(name = "Adam Example", companyName = "Example Rentals", phone = "555-010-0142", email = "adam@example.com", address = "4 Sample St", notes = "Gate code 0000"))
        }
        goTo("clients")
        rule.waitUntil(15_000) { idle(); vm.uiState.value.clientsSummary.totalClients == 2 }
        val adam = vm.uiState.value.clientsSummary.profiles.first { it.client.name == "Adam Example" }.client.id
        val zoe = vm.uiState.value.clientsSummary.profiles.first { it.client.name == "Zoe Sample" }.client.id
        runBlocking {
            (2L..3L).forEach { id ->
                repo.upsertEstimateFromCloud(EstimateEntity(id = id, projectTitle = "Porch $id", clientId = zoe, clientName = "Zoe Sample", status = EstimateStatus.WON_IN_PROGRESS.wireValue, updatedAt = old))
                repo.addLineItems(listOf(line(id * 10, "Framing", "Lumber $id", 1.0, "each", 1000.0, 5.0).copy(estimateId = id)))
            }
        }
        rule.waitUntil(15_000) { idle(); vm.uiState.value.clientsSummary.totalLifetimeValue.signum() > 0 }
        rule.waitForIdle()
        picture("clients")
        assertTrue(top("clients_search_input") < top("client_card_$adam"))
        assertTrue(top("client_card_$adam") < top("client_card_$zoe"))
        // A name on a quote that was never saved is offered once
        rule.onNodeWithTag("import_clients_from_estimates_button").assertExists()
        rule.onNodeWithTag("clients_sort_filter").performClick()
        popupPicture("clients-sort")
        rule.onNodeWithTag("client_sort_lifetime_value").performClick()
        rule.waitForIdle()
        assertTrue(top("client_card_$zoe") < top("client_card_$adam"))
        rule.onNodeWithTag("clients_sort_filter").performClick()
        rule.onNodeWithTag("client_filter_recurring").performClick()
        rule.waitForIdle()
        gone("client_card_$adam")
        rule.onNodeWithTag("clients_sort_filter").performClick()
        rule.onNodeWithTag("client_filter_all").performClick()
        // However the number is typed
        rule.onNodeWithTag("clients_search_input").performTextInput("(555) 010 0142")
        rule.waitForIdle()
        gone("client_card_$zoe")
        rule.onNodeWithTag("client_card_$adam").performClick()
        rule.waitForIdle()
        popupPicture("client-page")
        rule.onNodeWithTag("detail_call_button").assertIsDisplayed()
        rule.onNodeWithTag("new_estimate_for_client_button").assertIsDisplayed()
        rule.onNodeWithTag("edit_client_button").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("client_dialog_address").performTextReplacement("5 Sample St")
        popupPicture("client-edit")
        rule.onNodeWithTag("client_dialog_save_button").performScrollTo().performClick()
        rule.waitUntil(15_000) { idle(); vm.uiState.value.clientsSummary.profiles.any { it.client.id == adam && it.client.address == "5 Sample St" && it.client.notes == "Gate code 0000" } }
        rule.waitForIdle()
        rule.onNodeWithTag("quote_tool_close").performClick()
        rule.onNodeWithTag("clients_search_input").performTextReplacement("Zoe")
        rule.onNodeWithTag("client_card_$zoe").performClick()
        rule.waitForIdle()
        popupPicture("client-jobs")
        rule.onNodeWithTag("client_job_link_2").performScrollTo().performClick()
        rule.waitUntil(15_000) { idle(); vm.uiState.value.activeEstimate?.id == 2L }
        assertEquals(AppTab.ESTIMATE, vm.uiState.value.selectedTab)
    }

    @Test
    fun theCalendarHasOneAddButtonAndTheDayUnderTheMonth() {
        start()
        goTo("calendar")
        rule.waitForIdle()
        listOf("calendar_add_walkthrough", "calendar_add_meeting", "calendar_add_job", "calendar_today").forEach(::gone)
        rule.onNodeWithTag("calendar_add").assertIsDisplayed().performClick()
        popupPicture("calendar-add")
        rule.onNodeWithTag("calendar_add_walkthrough").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("meeting_save").assertIsNotEnabled()
        rule.onNodeWithTag("meeting_title").performTextInput("Zoe Sample")
        rule.onNodeWithTag("meeting_location").performTextInput("9 Example Ave")
        rule.onNodeWithTag("meeting_notes").performTextInput("Back door sticks")
        popupPicture("walkthrough")
        rule.onNodeWithTag("meeting_row_more").performClick()
        rule.onNodeWithText("How long").assertExists()
        rule.onNodeWithTag("meeting_save").performScrollTo().performClick()
        rule.waitUntil(15_000) { idle(); vm.calendarEvents.value.any { it.title == "Zoe Sample" } }
        val saved = vm.calendarEvents.value.single { it.title == "Zoe Sample" }
        assertTrue(saved.isWalkthrough)
        assertEquals(listOf<Any?>("9 Example Ave", "Back door sticks", 60, 30), listOf(saved.location, saved.notes, saved.durationMinutes, saved.reminderMinutes))
        rule.waitForIdle()
        rule.onNodeWithText("Walkthrough: Zoe Sample").assertIsDisplayed()
        picture("calendar")
        // An empty day points at the next thing, and tapping it goes there
        val soon = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_MONTH, 45) }
        vm.saveCalendarEvent(com.example.data.CalendarEventEntity(title = "Lumber yard", startMs = soon.timeInMillis))
        val tomorrow = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_MONTH, 1) }
        rule.waitUntil(15_000) { idle(); vm.calendarEvents.value.size == 2 }
        rule.waitForIdle()
        if (tomorrow.get(java.util.Calendar.MONTH) != java.util.Calendar.getInstance().get(java.util.Calendar.MONTH)) rule.onNodeWithContentDescription("Next month").performClick()
        rule.onNodeWithTag("calendar_day_${tomorrow.get(java.util.Calendar.MONTH) + 1}_${tomorrow.get(java.util.Calendar.DAY_OF_MONTH)}").performClick()
        rule.onNodeWithTag("calendar_next").assertExists()
        picture("calendar-empty-day")
        rule.onNodeWithTag("calendar_next").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Lumber yard").assertExists()
        rule.onNodeWithTag("calendar_today").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Walkthrough: Zoe Sample").assertExists()
    }

    @Test
    fun crewSeeClientsWithoutTheMoney() {
        start(role = CompanyRoles.MEMBER)
        runBlocking { repo.saveClient(ClientEntity(name = "Sample client", phone = "555-010-0100")) }
        goTo("clients")
        rule.waitUntil(15_000) { idle(); vm.uiState.value.clientsSummary.totalClients == 1 }
        rule.waitForIdle()
        rule.onNodeWithTag("client_card_${vm.uiState.value.clientsSummary.profiles.single().client.id}").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("client_job_link_1").assertExists()
        gone("delete_client_button")
        assertTrue(rule.onAllNodesWithText("$", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun moreOpensEachThingAndBackReturns() {
        start()
        goTo("more")
        for ((row, title) in listOf("more_price_book" to "Price Book", "more_profit_loss" to "P&L")) {
            rule.onNodeWithTag(row).performClick()
            rule.onNodeWithTag("header_title").assertTextContains(title)
            rule.onNodeWithTag("nav_tab_more").assertIsSelected()
            picture(row)
            if (row == "more_price_book") rule.onNodeWithTag("header_back").performClick()
            else rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitForIdle()
            rule.onNodeWithTag("more_tab_screen").assertExists()
        }
        rule.onNodeWithTag("more_worker_hours").performClick()
        rule.waitForIdle()
        assertEquals(2, rule.onAllNodesWithText("Worker hours", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun workerHoursOpensOnTodayAndAClockOutBeatsAnOldEdit() {
        start()
        val now = System.currentTimeMillis()
        val open = LaborEntryEntity(id = 21, estimateId = 1, workerUid = "mike", workerName = "Mike Sample", startedAt = now - 3 * 3_600_000L)
        runBlocking {
            repo.upsertLaborEntry(open)
            repo.upsertLaborEntry(open.copy(id = 22, workerUid = "ann", workerName = "Ann Sample", startedAt = now - 4 * 3_600_000L, endedAt = now - 3_600_000L))
            repo.upsertLaborEntry(open.copy(id = 23, workerUid = "joe", workerName = "Joe Sample", startedAt = now - 27 * 3_600_000L))
        }
        goTo("more")
        rule.onNodeWithTag("more_worker_hours").performClick()
        rule.waitUntil(10_000) { idle(); rule.onAllNodesWithText("2 on the clock now").fetchSemanticsNodes().isNotEmpty() }
        popupPicture("worker-hours-day")
        // Mike clocks out while the office has the fix box open. Saving it can't put Mike back on the clock
        val ended = open.copy(endedAt = now, updatedAt = now)
        runBlocking { repo.upsertLaborEntry(ended) }
        vm.editLaborEntry(open, open.startedAt - 600_000L, null, 0, "")
        rule.waitUntil(10_000) { idle(); rule.onAllNodesWithText("1 on the clock now").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(ended, runBlocking { repo.getLaborEntry(21) })
        // Joe forgot yesterday, so the office ends it
        val joe = runBlocking { repo.getLaborEntry(23)!! }
        vm.editLaborEntry(joe, joe.startedAt, joe.startedAt + 8 * 3_600_000L, 0, "")
        rule.waitUntil(10_000) { idle(); runBlocking { repo.getLaborEntry(23)!!.endedAt } == joe.startedAt + 8 * 3_600_000L }
    }

    @Test
    fun sendOpensThePreviewAndBackGoesToTheQuote() {
        start()
        rule.onNodeWithTag("view_proposal_quick_button").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("header_title").assertTextContains("Preview & Send")
        picture("preview")
        // The quote comes first. Company settings, receipts and change orders have their own places
        rule.onNodeWithTag("client_proposal_document_card").assertIsDisplayed()
        rule.onNodeWithTag("share_pdf_button").assertIsDisplayed()
        val rare = listOf("client_clean_preview_button", "print_pdf_button", "download_csv_button", "proposal_hide_items", "edit_proposal_scope_button", "arrange_proposal_scope_ai_button", "proposal_company_info")
        (rare + "proposal_mark_sent").forEach(::gone)
        rule.onNodeWithTag("proposal_more").performClick()
        rare.forEach { rule.onNodeWithTag(it).assertExists() }
        popupPicture("preview-dots")
        rule.onNodeWithTag("proposal_hide_items").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("proposal_visibility_toggle_2").performClick()
        rule.waitUntil(15_000) { idle(); vm.uiState.value.lineItems.first { it.id == 2L }.hiddenInClientProposal }
        rule.waitForIdle()
        popupPicture("preview-hide")
        rule.onNodeWithTag("quote_tool_close").performClick()
        rule.onNodeWithTag("proposal_more").performClick()
        rule.onNodeWithTag("edit_proposal_scope_button").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("edit_proposal_scope_text_field").performTextReplacement("Tear out the ceiling and hang new drywall.")
        popupPicture("preview-scope")
        rule.onNodeWithTag("edit_proposal_scope_save_button").performClick()
        rule.waitUntil(15_000) { idle(); vm.uiState.value.activeEstimate?.proposalScopeNarrative?.startsWith("Tear out the ceiling") == true }
        rule.waitForIdle()
        rule.onNodeWithTag("proposal_more").performClick()
        rule.onNodeWithTag("proposal_company_info").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("business_settings_back_button").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("share_pdf_button").assertIsDisplayed()
        // Each check asks once, then it offers to mark the quote sent. Printing, because the PDF maker behind Send doesn't run in these tests
        rule.onNodeWithTag("proposal_more").performClick()
        rule.onNodeWithTag("print_pdf_button").performClick()
        rule.waitUntil(15_000) {
            idle()
            listOf("old_prices_send_anyway", "labor_check_send").forEach { tag ->
                if (rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithTag(tag).performClick()
            }
            rule.onAllNodesWithTag("proposal_mark_sent").fetchSemanticsNodes().isNotEmpty()
        }
        picture("preview-sent")
        rule.onNodeWithTag("proposal_mark_sent").performClick()
        rule.waitUntil(15_000) { idle(); vm.uiState.value.activeEstimate?.estimateStatus() == EstimateStatus.PROPOSAL_SENT }
        rule.waitForIdle()
        gone("proposal_mark_sent")
        rule.onNodeWithTag("header_back").performClick()
        rule.onNodeWithTag("quote_total").assertExists()
    }

    @Test
    fun crewSeeTheScopeAndNoPrices() {
        start(role = CompanyRoles.MEMBER)
        rule.onNodeWithTag("scope_words").assertIsDisplayed()
        listOf("estimate_section_quote", "edit_scope_narrative_button", "quote_total").forEach { assertTrue(it, rule.onAllNodesWithTag(it).fetchSemanticsNodes().isEmpty()) }
        assertTrue(rule.onAllNodesWithText("$", substring = true).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithTag("estimate_more_button").performClick()
        listOf("more_rates", "more_ai", "more_close_out", "more_start_job", "more_photos").forEach { assertTrue(it, rule.onAllNodesWithTag(it).fetchSemanticsNodes().isEmpty()) }
        rule.onNodeWithTag("more_add_photo").assertExists()
        rule.onNodeWithTag("more_status").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        vm.selectTab(AppTab.MORE)
        rule.waitForIdle()
        gone("more_profit_loss")
        rule.onNodeWithText("My hours").assertExists()
    }

    @Test
    fun anEmptyQuoteSaysWhatToDo() {
        start(lines = false)
        rule.onNodeWithText("Nothing yet. Say a room above, or tap Add.").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithTag("quote_deck_check_button").fetchSemanticsNodes().isEmpty())
        picture("quote-empty")
    }
}
