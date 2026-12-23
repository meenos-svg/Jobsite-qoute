package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ChangeOrderEntity
import com.example.data.ChangeOrderItem
import com.example.data.CloudLineItem
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.GeminiByokRestClient
import com.example.data.JobSiteDatabase
import com.example.data.LaborEntryEntity
import com.example.data.LaborReasonEntity
import com.example.domain.LaborCheck
import com.example.domain.LaborMath
import com.example.domain.LaborReason
import com.example.domain.StagedScopeReviewItem
import com.example.domain.WalkEstimate
import com.example.ui.FinishedLabor
import com.example.ui.laborTaskOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The AI Estimate says how it got each line's hours, and a finished job shows them next to the clock. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h891dp")
class LaborReasonTest {
    @get:Rule val rule = createComposeRule()

    private fun line(name: String, category: String, hours: Double, qty: Double = 1.0, id: Long = 1, note: String = "") = EstimateLineItemEntity(
        id = id, estimateId = 1, category = category, itemName = name, qty = qty, unit = "each", wastePct = 0.0, unitMaterialCost = 1.0, laborHours = hours, verificationNote = note)

    private fun punch(hours: Double, note: String = "") = LaborEntryEntity(estimateId = 1, workerUid = "me", workerName = "Me", startedAt = 0, endedAt = (hours * 3_600_000).toLong(), note = note)

    @Test
    fun addsUpTheSteps() {
        fun min(s: String) = LaborMath.hours(s)?.let { Math.round(it * 60).toInt() }
        assertEquals(190, min("34 studs x 5 min + 20 min layout"))
        assertEquals(170, min("34 2x4 studs x 5 min"))
        assertEquals(180, min("1 beam × 45 minutes x 2 people + 1.5 hrs cribbing"))
        assertEquals(600, min("1,200 sq ft x .5 min"))
        assertNull("nothing to add up", min("about half a day"))
        assertNull("a fraction isn't read as a whole number", min("1/2 hr"))
        assertNull(min("5 min x 3 min"))
    }

    @Test
    fun theReasonOnlyStandsForItsOwnHours() {
        val r = LaborReason.fromAi(" 34 studs x 5 min + 20 min layout = 3.17 hrs. ", 3.17, 34.0)!!
        assertEquals("34 studs x 5 min + 20 min layout = 3.17 hrs", r.explain(3.17, 34.0).text)
        val edited = r.explain(5.0, 34.0)
        assertTrue(edited.text, edited.text.startsWith("Hours were changed to 5. The AI had 3.17"))
        val moreStuds = r.explain(3.17, 40.0)
        assertTrue(moreStuds.check && "the quantity is 40 now" in moreStuds.text)
        assertTrue("scaled to 68" in r.explain(6.34, 68.0).text)
        assertTrue("rounded to 3" in r.copy(hours = 3.0).explain(3.0, 34.0).text)
        val off = r.copy(hours = 6.0).explain(6.0, 34.0)
        assertTrue(off.check && "Check it" in off.text)
        assertNull(LaborReason.fromAi("", 2.0, 1.0))
        assertNull(LaborReason.fromAi("null", 2.0, 1.0))
        assertEquals("10 board x 13.2 min = 2.2 hrs", LaborReason.fromPriceBook(0.22, 10.0, "board")!!.explain(2.2, 10.0).text)
    }

    @Test
    fun theEstimateAsksForItInTheSameCallAndTheCloudCopyLeavesItOut() {
        val schema = GeminiByokRestClient.scopeResponseSchemaJson().getJSONObject("properties")
        listOf("line_items", "add_on_suggestions").forEach {
            val item = schema.getJSONObject(it).getJSONObject("items")
            assertTrue(it, item.getJSONObject("properties").has("labor_hours_math"))
            assertFalse("the estimate still works without it", "labor_hours_math" in item.getJSONArray("required").toString())
        }
        assertFalse(CloudLineItem.createMap("c", "u", line("Stud", "Framing", 3.0)).keys.any { "math" in it || "reason" in it })
    }

    @Test
    fun aWalkThroughLineKeepsTheReasonOnlyWhenItTakesTheHours() {
        val r = LaborReason("10 outlets x 30 min", 5.0, 10.0)
        val ai = StagedScopeReviewItem(draftId = "d", category = "Electrical", itemName = "Outlet", qty = 10.0, unit = "each", wastePct = 0.0, unitMaterialCost = 2.0, laborHours = 5.0, laborReason = r)
        val blank = line("Outlet", "Electrical", 0.0, 12.0, note = "${WalkEstimate.FROM} ${WalkEstimate.NO_HOURS}")
        val filled = WalkEstimate.sort(listOf(ai), listOf(blank)).single()
        assertEquals(6.0, filled.laborHours, 0.001)
        assertTrue("scaled to 12" in filled.laborReason!!.explain(filled.laborHours, filled.qty).text)
        val priceOnly = blank.copy(laborHours = 4.0, unitMaterialCost = 0.0, verificationNote = "${WalkEstimate.FROM} ${WalkEstimate.NO_PRICE}")
        assertNull(WalkEstimate.sort(listOf(ai), listOf(priceOnly)).single().laborReason)
    }

    @Test
    fun itIsSavedWithTheQuoteAndGoesWithIt() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), JobSiteDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.estimateDao()
        dao.insertEstimate(EstimateEntity(id = 1))
        val r = LaborReason("34 studs x 5 min", 2.83, 34.0)
        dao.insertLaborReasons(listOf(LaborReasonEntity.of(line("Stud", "Framing", 2.83), r)))
        assertEquals(r, dao.getLaborReasons(1).single().reason())
        dao.deleteEstimateById(1)
        assertTrue(dao.getLaborReasons(1).isEmpty())
        db.close()
    }

    @Test
    fun aFinishedJobIsComparedByWhatPeopleClockedInto() {
        val lines = listOf(line("Stud", "Framing", 10.0), line("Paint walls", "Painting", 6.0, id = 2))
        val co = ChangeOrderEntity(id = 5, estimateId = 1, coNumber = "CO-1", title = "Outlet", status = "approved",
            itemsJson = ChangeOrderItem.encodeListToJson(listOf(ChangeOrderItem(category = "Electrical", itemName = "Outlet", laborHours = 2.0))))
        val punches = listOf(punch(8.0, "Framing — walls"), punch(5.0, "framing"), punch(5.0, "Paint"), punch(1.0, "Travel"), punch(3.0, "CO-1 · Outlet"), punch(2.0),
            LaborEntryEntity(estimateId = 1, workerUid = "x", workerName = "X", startedAt = 0, note = "Framing"))
        val r = LaborCheck.forJob(lines, listOf(co), punches, 9_000_000, ::laborTaskOf)!!
        val rows = r.rows.associateBy { it.name }
        assertEquals(3.0, rows["Framing"]!!.difference, 0.001)
        assertEquals(-1.0, rows["Painting"]!!.difference, 0.001)
        assertEquals(1.0, rows["CO-1"]!!.difference, 0.001)
        assertEquals(1.0, rows["Travel"]!!.clocked, 0.001)
        assertEquals(2.0, r.notPicked, 0.001)
        assertEquals(18.0 to 24.0, r.estimated to r.clocked)
        // Nobody clocked onto the change order: its work counts with its own trade
        val unsplit = LaborCheck.forJob(lines, listOf(co), listOf(punch(9.0)), 0, ::laborTaskOf)!!
        assertEquals(2.0, unsplit.rows.single { it.name == "Electrical" }.estimated, 0.001)
        assertFalse(unsplit.hasKinds)
        assertNull(LaborCheck.forJob(lines, emptyList(), emptyList(), 0, ::laborTaskOf))
    }

    @Test
    fun theFinishedJobShowsWhereTheHoursCameFrom() {
        val stud = line("2x4 Stud", "Framing", 3.17, 34.0)
        val check = LaborCheck.forJob(listOf(stud), emptyList(), listOf(punch(4.0, "Framing")), 0, ::laborTaskOf)!!
        rule.setContent { FinishedLabor(check, listOf(stud to LaborReason("34 studs x 5 min + 20 min layout", 3.17, 34.0))) }
        rule.onNodeWithText("+0.83 h").assertIsDisplayed()
        rule.onNodeWithTag("labor_reason").assertDoesNotExist()
        rule.onNodeWithTag("labor_how_figured").performClick()
        rule.onNodeWithTag("labor_reason").assertTextContains("34 studs x 5 min + 20 min layout", substring = true)
    }
}
