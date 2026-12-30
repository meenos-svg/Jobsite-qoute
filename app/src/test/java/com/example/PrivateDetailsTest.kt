package com.example

import com.example.data.EstimateEntity
import com.example.domain.PrivateDetails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateDetailsTest {

    @Test
    fun scrub_removesClientNameAddressPhoneAndEmail() {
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

        val text = listOf(estimate.projectTitle, estimate.scopeNotes, estimate.proposalScopeNarrative)
            .joinToString("\n") { PrivateDetails.scrub(it, estimate) }

        listOf("Pat", "Sample", "Example Road", "12 example", "Walker", "555", "example.com", "21500", "Testville").forEach {
            assertFalse("should not contain $it:\n$text", text.contains(it, ignoreCase = true))
        }
        assertTrue(text.contains("the client wants the kitchen painted"))
        assertTrue(text.contains("Interior repaint for the client at the property."))
        assertTrue(text.contains(PrivateDetails.PHONE_PLACEHOLDER))
        assertTrue(text.contains(PrivateDetails.EMAIL_PLACEHOLDER))
    }

    @Test
    fun scrub_keepsMeasurementsItemNumbersAndTradeWords() {
        val estimate = EstimateEntity(id = 2, clientName = "Jordan Mason", jobAddress = "")
        val raw = "Mason to lay block for Jordan. Set 2 new posts along the drive, 20 ft of gravel drive, " +
            "plastic expansion joint Lowe's item number 47492, kitchen 12 by 20, 1192 sq ft of paint."

        val text = PrivateDetails.scrub(raw, estimate)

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
            PrivateDetails.scrub("Client wants a valued opinion on the porch.", estimate)
        )
    }
}
