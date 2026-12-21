package com.example

import com.example.domain.EstimatingRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EstimatingRulesTest {

    @Test
    fun deckJobGetsDeckRulesAndBiggerCap() {
        val text = "Replace 8x12 two-story deck with switchback stair and landing"
        assertTrue(EstimatingRules.isDeckJob(text))
        assertEquals(EstimatingRules.DECK_MAX_LINE_ITEMS, EstimatingRules.maxLineItemsFor(text))
        val block = EstimatingRules.promptBlock(text)
        assertTrue(block.contains("Ledger"))
        assertTrue(block.contains("Balusters"))
        assertTrue(block.contains("Do not guess"))
        assertTrue(block.contains("Heights FIRST"))
        assertTrue(block.contains("4 posts and 4 footings"))
        assertTrue(block.contains("SDS screws are not hanger fasteners"))
        assertTrue(block.contains("gravel base"))
    }

    @Test
    fun bathroomJobGetsOnlyGeneralRules() {
        val text = "Replace alcove tub and surround, new valve"
        assertFalse(EstimatingRules.isDeckJob(text))
        assertEquals(EstimatingRules.DEFAULT_MAX_LINE_ITEMS, EstimatingRules.maxLineItemsFor(text))
        val block = EstimatingRules.promptBlock(text)
        assertFalse(block.contains("Ledger"))
        assertTrue(block.contains("List EVERY material"))
        assertTrue(block.contains("qty must equal the NET number"))
        assertFalse(block.contains("Heights FIRST"))
        assertTrue(block.contains("Do not guess"))
    }

    @Test
    fun deckWordMustBeWholeWord() {
        assertFalse(EstimatingRules.isDeckJob("Install new double-decker bunk bed"))
        assertTrue(EstimatingRules.isDeckJob("rebuild the stairs"))
    }

    @Test
    fun auditRequestsAreSpotted() {
        assertTrue(EstimatingRules.isAuditRequest("Check this quote for missing items"))
        assertTrue(EstimatingRules.isAuditRequest("fix the baluster count"))
        assertFalse(EstimatingRules.isAuditRequest("Add 4 more 2x8x12"))
    }

    @Test
    fun proposalRulesBlockPromisesWithoutPricing() {
        val block = EstimatingRules.proposalPromptBlock()
        assertTrue(block.contains("Priced Line Items"))
        assertTrue(block.lines().all { it.startsWith("- ") })
    }
}
