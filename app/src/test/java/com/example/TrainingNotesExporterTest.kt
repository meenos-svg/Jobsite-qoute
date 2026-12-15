package com.example

import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.domain.TrainingNotesExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingNotesExporterTest {

    private fun item(
        estimateId: Long,
        name: String,
        qty: Double = 1.0,
        unit: String = "each",
        category: String = "General",
        laborHours: Double = 0.0,
        needsVerification: Boolean = false,
        verificationNote: String = "",
        sortOrder: Int = 0
    ) = EstimateLineItemEntity(
        estimateId = estimateId,
        category = category,
        itemName = name,
        qty = qty,
        unit = unit,
        wastePct = 0.0,
        unitMaterialCost = 123.45,
        laborHours = laborHours,
        needsVerification = needsVerification,
        verificationNote = verificationNote,
        sortOrder = sortOrder
    )

    @Test
    fun export_writesNotesScopeMaterialsAndChecks_withoutPrices() {
        val estimate = EstimateEntity(
            id = 7,
            projectTitle = "bathroom remodel",
            scopeNotes = "Tub out,\nwalk in shower in. Toilet too close to the wall.",
            proposalScopeNarrative = "PROJECT OVERVIEW\nConvert the tub to a walk-in shower.\n\nPHASED SCOPE OF WORK\nPhase 1: Demo\n• Remove tub"
        )
        val items = listOf(
            item(7, "Moisture-Resistant Drywall Panel", qty = 11.0, unit = "sheet", category = "Drywall", laborHours = 8.0, sortOrder = 2),
            item(7, "Subfloor repair allowance", category = "Framing", laborHours = 3.5, needsVerification = true,
                verificationNote = "Confirm extent of rot after tear-out", sortOrder = 1)
        )

        val result = TrainingNotesExporter.export(listOf(estimate), items)

        assertEquals(1, result.included)
        assertEquals(0, result.skipped)
        assertTrue(result.text.contains("=== JOB 1 ==="))
        assertTrue(result.text.contains("TITLE: bathroom remodel"))
        assertTrue(result.text.contains("NOTE: Tub out, walk in shower in. Toilet too close to the wall."))
        assertTrue(result.text.contains("SCOPE:\nPROJECT OVERVIEW\nConvert the tub to a walk-in shower."))
        assertTrue(result.text.contains("- 11 sheet | Moisture-Resistant Drywall Panel | Drywall | 8 labor hrs"))
        assertTrue(result.text.contains("- 1 each | Subfloor repair allowance | Framing | 3.5 labor hrs"))
        assertTrue(result.text.contains("WATCH FOR:\n- Subfloor repair allowance: Confirm extent of rot after tear-out"))
        assertTrue(
            "items follow their sort order",
            result.text.indexOf("Subfloor repair allowance") < result.text.indexOf("Moisture-Resistant Drywall Panel")
        )
        assertFalse("prices stay out", result.text.contains("123.45"))
        assertFalse(result.text.contains("$"))
    }

    @Test
    fun export_removesClientNameAddressPhoneAndEmail() {
        val estimate = EstimateEntity(
            id = 1,
            clientName = "Pat Sample",
            jobAddress = "12 Example Road, Testville, MD 21500",
            projectTitle = "12 example road",
            scopeNotes = "Pat wants the kitchen painted. Call 240-555-0142 or pat.sample@example.com. " +
                "Mrs. Sample says the neighbor at 40 Walker Rd had the same leak.",
            proposalScopeNarrative = "Interior repaint for Pat Sample at 12 Example Road, Testville, MD 21500.\n" +
                "Crew parks at 12  EXAMPLE   ROAD. Office line (240) 555 0142."
        )

        val text = TrainingNotesExporter.export(listOf(estimate), emptyList()).text

        listOf("Pat", "Sample", "Example Road", "12 example", "Walker", "555", "example.com", "21500", "Testville").forEach {
            assertFalse("should not contain $it:\n$text", text.contains(it, ignoreCase = true))
        }
        assertTrue(text.contains("the client wants the kitchen painted"))
        assertTrue(text.contains("Interior repaint for the client at the property."))
        assertTrue(text.contains(TrainingNotesExporter.PHONE_PLACEHOLDER))
        assertTrue(text.contains(TrainingNotesExporter.EMAIL_PLACEHOLDER))
        assertFalse("a title that is only the address is dropped", text.contains("TITLE:"))
    }

    @Test
    fun scrub_keepsMeasurementsItemNumbersAndTradeWords() {
        val estimate = EstimateEntity(id = 2, clientName = "Jordan Mason", jobAddress = "")
        val raw = "Mason to lay block for Jordan. Set 2 new posts along the drive, 20 ft of gravel drive, " +
            "plastic expansion joint Lowe's item number 47492, kitchen 12 by 20, 1192 sq ft of paint."

        val text = TrainingNotesExporter.scrub(raw, estimate)

        assertEquals(
            "Mason to lay block for the client. Set 2 new posts along the drive, 20 ft of gravel drive, " +
                "plastic expansion joint Lowe's item number 47492, kitchen 12 by 20, 1192 sq ft of paint.",
            text
        )
    }

    @Test
    fun scrub_leavesThePlaceholderClientNameAlone() {
        val estimate = EstimateEntity(id = 3, clientName = "Valued Client")
        assertEquals(
            "Client wants a valued opinion on the porch.",
            TrainingNotesExporter.scrub("Client wants a valued opinion on the porch.", estimate)
        )
    }

    @Test
    fun export_skipsJobsWithNothingToLearnFrom() {
        val noNotes = EstimateEntity(id = 1, scopeNotes = "   ", proposalScopeNarrative = "PROJECT OVERVIEW\nSomething")
        val notesOnly = EstimateEntity(id = 2, scopeNotes = "Fix the gate")
        val notesAndItems = EstimateEntity(id = 3, scopeNotes = "Fix the gate", createdAt = 5L)
        val items = listOf(item(3, "4x4 PT post", qty = 1.5, unit = "each", category = ""))

        val result = TrainingNotesExporter.export(listOf(noNotes, notesOnly, notesAndItems), items)

        assertEquals(1, result.included)
        assertEquals(2, result.skipped)
        assertTrue(result.text.startsWith("# JobSite Quote training notes: 1 jobs"))
        assertTrue(result.text.contains("- 1.5 each | 4x4 PT post"))
        assertFalse(result.text.contains("SCOPE:"))
        assertFalse(result.text.contains("WATCH FOR:"))
        assertNull(TrainingNotesExporter.buildExample(noNotes, emptyList()))
    }
}
