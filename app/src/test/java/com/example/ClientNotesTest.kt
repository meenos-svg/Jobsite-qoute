package com.example

import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.domain.ClientNotes
import com.example.domain.EgressChecker
import com.example.domain.EstimateCalculator
import com.example.domain.HouseCleaning
import com.example.domain.JobGaps
import com.example.domain.JobSupplies
import com.example.domain.ProposalExporter
import com.example.domain.StartingHours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientNotesTest {
    private fun line(name: String, note: String, verify: Boolean = true, id: Long = 1) = EstimateLineItemEntity(id = id, estimateId = 1, category = "General", itemName = name, qty = 1.0, unit = "each",
        wastePct = 0.0, unitMaterialCost = 10.0, laborHours = 1.0, needsVerification = verify, verificationNote = note)
    private fun client(note: String) = ClientNotes.forClient(note, "")

    /** Every reminder the app writes into a note. */
    private val REMINDERS = listOf(
        "Starting numbers, not from your Price Book. Check them.", "Starting price, not from your Price Book. Check it.", "Check that this item number is for the way this door swings.",
        "Hours from your Price Book.", StartingHours.NOTE, "Typical retail price; confirm with your supplier.", "Found at Lowe's, but not its price. Check the price.",
        "Store price $30.00 is far from the $12.50 expected. Check the pack size.", "From the walk-through. NO PRICE YET. NO HOURS YET.", "From the walk-through. AI price, check it. AI hours.",
        "Looks like \"Toilet\", already on the quote. Tick it only if you need both.", "Already on the quote. This fills in its price and labor hours.", "Confirm unit price for scanned item 12.",
        "Hired out, block foundation wall. A rough number until you have the cutter's price.".substringAfter(". "), "Dump fees go on their own line."
    )

    @Test fun remindersForTheContractorNeverReachTheClient() {
        REMINDERS.forEach {
            assertEquals(it, "", client(it))
            assertFalse(it, ClientNotes.shows(line("Thing", it)))
        }
        // Whatever the checks put on by themselves today
        val job = listOf(line("Toilet", "", false), line("2x4 studs", "", false), line("Prehung Interior Door", "", false))
        val added = JobGaps.check(job, "Basement", emptyList(), 1).mapNotNull { it.line } + JobSupplies.check(job, "", emptyList(), 1).missing.map { it.line } +
            HouseCleaning.line(1, HouseCleaning.Job(900.0), 6.0, false, HouseCleaning.Supply.entries) + HouseCleaning.line(1, HouseCleaning.Job(), 4.0, false, emptyList())
        assertTrue(added.size > 10)
        added.forEach { assertFalse("${it.itemName}: ${it.verificationNote}", ClientNotes.shows(it)) }
    }

    @Test fun whatTheClientShouldKnowStays() {
        listOf("Verify footing depth with the inspector.", "Confirm client-supplied vanity, faucet, and toilet selections.", "Door with split jamb specified in notes; confirm swing hand",
            "Verify hidden subfloor or wet-wall framing condition after demo.", "Confirm exact field measurements and site conditions.").forEach { assertEquals(it, client(it)) }
        assertEquals("Door with split jamb specified in notes; confirm swing hand.", client("Door with split jamb specified in notes; confirm swing hand. Check that this item number is for the way this door swings."))
        assertEquals("Verify paint color/sheen selection", client("640 sq ft walls + 336 sq ft ceiling = 976 sq ft; verify paint color/sheen selection"))
        assertEquals("", client("Ceiling hard cap: 12 ft x 28 ft = 336 sq ft / 32 sq ft = 10.5 rounded to 11 sheets"))
        // He marked it and left the note empty
        assertTrue(ClientNotes.shows(line("Subfloor", "")))
        assertFalse(ClientNotes.shows(line("Subfloor", "", verify = false)))
    }

    @Test fun theSpreadsheetLeavesThemOutOnAQuoteAlreadySaved() {
        val lines = listOf(line("Prep for paint", REMINDERS[0], id = 1), line("Interior door", "Confirm swing hand. " + REMINDERS[2], id = 2))
        val calc = EstimateCalculator.calculate(lines, GlobalSettings())
        assertEquals(listOf("Interior door"), calc.verificationItems.map { it.itemName })
        val csv = ProposalExporter.buildCsv(EstimateEntity(id = 1, clientName = "Client", projectTitle = "Bedroom"), calc, GlobalSettings())
        assertTrue(csv.contains("Confirm swing hand."))
        listOf("Price Book", "Check them", "item number is for", "Subject to site verification").forEach { assertFalse(it, csv.contains(it, ignoreCase = true)) }
    }
}
