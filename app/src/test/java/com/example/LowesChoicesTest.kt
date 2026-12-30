package com.example

import com.example.data.GroundingSource
import com.example.data.PriceBookItemEntity
import com.example.data.PriceLookupRequest
import com.example.data.parsePriceResults
import com.example.data.pricesTogetherPrompt
import com.example.domain.DoorHand
import com.example.domain.LowesFind
import com.example.domain.PriceBookMatcher
import com.example.domain.ScopePriceSource
import com.example.domain.StagedScopeReviewItem
import com.example.domain.StoreNumbers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The AI Estimate keeps the Lowe's items it isn't sure of, and none goes on a quote without a tap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LowesChoicesTest {
    private val now = 1_800_000_000_000L
    private val lowes = listOf(GroundingSource("lowes.com", "https://x/1"))
    private val door = "36-in x 80-in Hollow Core Prehung Interior Door"
    private val left = "RELIABILT 36-in x 80-in 5-panel Left Hand Prehung Interior Door"
    private val right = "RELIABILT 36-in x 80-in 6-panel Right Hand Prehung Interior Door"

    private fun staged(name: String, cost: Double = 100.0) = StagedScopeReviewItem(draftId = "d", category = "Doors", itemName = name, qty = 1.0, unit = "each", wastePct = 0.0,
        unitMaterialCost = cost, laborHours = 2.0, priceSource = ScopePriceSource.AI_ESTIMATE)

    private fun choice(title: String, number: String, price: Double = 0.0) = """{"title":"$title","item_number":"$number","price":$price,"url":"https://www.lowes.com/pd/x/500$number"}"""

    private fun look(name: String, main: String = "", mainTitle: String = "", cost: Double = 0.0, choices: List<String> = emptyList(), sources: List<GroundingSource> = lowes): StagedScopeReviewItem {
        val answer = """{"items":[{"lowes_item_number":"CUSTOM-1","item_name":"$name","unit_cost":$cost,"standard_spec":"","unit":"each","discovered_lowes_item_number":"$main",
            "store_product_name":"$mainTitle","lowes_choices":[${choices.joinToString(",")}]}]}"""
        val asked = listOf(PriceLookupRequest("CUSTOM-1", name, "Doors", "each"), PriceLookupRequest("CUSTOM-2", "Drywall screws", "Drywall", "box"))
        val found = parsePriceResults(answer, asked, sources = sources, queries = listOf("q"), withChoices = true).singleOrNull() ?: return staged(name)
        return StoreNumbers.apply(staged(name), found)
    }

    private val bothHands = listOf(choice(left, "957426"), choice(right, "17630", 129.0))

    @Test
    fun aDoorWithNoHandIsLeftToHim() {
        val item = look(door, "17630", right, 129.0, bothHands)
        assertNull(item.lowesItemNumber)
        assertEquals(setOf("17630", "957426"), item.lowesChoices.map { it.itemNumber }.toSet())
        assertEquals("nothing but choices still counts", 2, look(door, choices = bothHands).lowesChoices.size)
    }

    @Test
    fun aDoorWithAHandOnlyGetsThatHand() {
        assertEquals(listOf("957426"), look("$door, Left Hand", "957426", left, 0.0, bothHands).lowesChoices.map { it.itemNumber })
        val wrong = look("$door, Left Hand", "17630", right, 129.0, bothHands)
        assertNull(wrong.lowesItemNumber)
        assertEquals(listOf("957426"), wrong.lowesChoices.map { it.itemNumber })
        assertNull("the title doesn't say", look("$door, Left Hand", "555", "36-in Prehung Door").lowesItemNumber)
    }

    @Test
    fun aNumberWithNoLowesProofWaitsForATap() {
        val stud = "2-in x 4-in x 96-in Stud"
        val searched = look("2x4x8 stud", "6005", stud, 4.25)
        assertNull("a search that ran doesn't show the number is real", searched.lowesItemNumber)
        assertEquals(listOf("6005"), searched.lowesChoices.map { it.itemNumber })
        val unproven = look("2x4x8 stud", "6005", stud, 4.25, sources = emptyList())
        assertNull(unproven.lowesItemNumber)
        assertEquals(listOf("6005" to false), unproven.lowesChoices.map { it.itemNumber to it.confirmed })
        assertEquals("6005", StoreNumbers.lineNumber(StoreNumbers.pick(unproven, unproven.lowesChoices[0], emptyList(), now), emptyMap()))
    }

    @Test
    fun pickingPutsTheNumberAndHandOnAndKeepsPricesStraight() {
        val item = look(door, choices = bothHands)
        val (l, r) = item.lowesChoices
        val pickedRight = StoreNumbers.pick(item, r, emptyList(), now)
        assertEquals(Triple("17630", 129.0, right), Triple(pickedRight.lowesItemNumber, pickedRight.unitMaterialCost, pickedRight.itemName))
        assertEquals(listOf(l), pickedRight.otherLowesChoices)
        val noPrice = StoreNumbers.pick(item, l, emptyList(), now)
        assertEquals("no price shown: his stays, flagged", 100.0, noPrice.unitMaterialCost, 0.0)
        assertTrue(noPrice.needsVerification)
        val book = listOf(PriceBookItemEntity("0957426", "Left door", "Doors", "each", 118.0, 1.0, now, "Read off Lowe's by Verax"))
        val fromBook = StoreNumbers.pick(item, l, book, now)
        assertEquals(118.0 to "0957426", fromBook.unitMaterialCost to fromBook.matchedSkuCode)
        assertFalse(fromBook.needsVerification)
    }

    @Test
    fun changingThePickDropsTheLastOnesPriceAndHand() {
        val item = look(door, choices = bothHands)
        val (l, r) = item.lowesChoices
        val again = StoreNumbers.pick(StoreNumbers.pick(item, r, emptyList(), now), l, emptyList(), now)
        assertEquals(Triple("957426", 100.0, left), Triple(again.lowesItemNumber, again.unitMaterialCost, again.itemName))
        assertEquals(ScopePriceSource.AI_ESTIMATE, again.priceSource)
    }

    @Test
    fun hisPickBeatsAnOlderItemWithTheSameName() {
        val picked = StoreNumbers.pick(look(door, choices = bothHands), look(door, choices = bothHands).lowesChoices[1], emptyList(), now)
        assertEquals("17630", StoreNumbers.lineNumber(picked, mapOf("d" to "CUSTOM-0002")))
        assertEquals("0017630", StoreNumbers.lineNumber(picked, mapOf("d" to "0017630")))
        // The unhanded door keeps its own row, since another quote may need the other hand
        val row = PriceBookItemEntity("CUSTOM-0001", door, "Doors", "each", 100.0, 1.0, now, "AI Estimate")
        val changes = StoreNumbers.bookChanges(listOf(picked), listOf(row), now)
        assertTrue(changes.renumbered.isEmpty())
        assertEquals(listOf("17630" to "$door, Right Hand"), changes.save.map { it.lowes_item_number to it.itemName })
    }

    @Test
    fun savedDoorsMatchOnlyTheirOwnHand() {
        val book = listOf(PriceBookItemEntity("17630", "$door, Right Hand", "Doors", "each", 129.0, 1.0, now, "x"))
        fun match(name: String) = PriceBookMatcher.findBestMatch(name, "Doors", priceBook = book)?.lowes_item_number
        assertEquals("17630", match("$door, Right Hand"))
        assertNull(match("$door, Left Hand"))
        assertNull(match(door))
    }

    @Test
    fun theHandIsReadFromTheNameOnly() {
        assertEquals("Left Hand", DoorHand.of("32x80 prehung door, left-hand inswing"))
        assertEquals("Right Hand", DoorHand.of("36 6PNL MLD RH prehung"))
        listOf("Prehung door, left or right hand", "Left/Right Hand door", "Trim on the right-hand side", door).forEach { assertNull(it, DoorHand.of(it)) }
        assertTrue(DoorHand.fits("2x4x8 stud", "2-in x 4-in x 96-in Stud"))
    }

    @Test
    fun findAtLowesAsksAboutTheHandToo() {
        val one = LowesFind.parse("""{"products":[${choice(right, "17630")}],"note":""}""", emptyList(), lowes, emptyList())
        assertEquals("17630", one.sure?.itemNumber)
        assertNull(one.sureFor(door))
        assertTrue("swing" in one.why())
        assertEquals("17630", one.sureFor("$door, Right Hand")?.itemNumber)
    }

    @Test
    fun onlyTheEstimateAsksForChoices() {
        val asked = listOf(PriceLookupRequest("CUSTOM-1", door, "Doors", "each"))
        assertTrue("lowes_choices" in pricesTogetherPrompt(asked, "", withChoices = true))
        assertFalse("lowes_choices" in pricesTogetherPrompt(asked, ""))
    }
}
