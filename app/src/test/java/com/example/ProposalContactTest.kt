package com.example

import com.example.data.ClientEntity
import com.example.data.EstimateEntity
import com.example.domain.ProposalContact
import org.junit.Assert.assertEquals
import org.junit.Test

class ProposalContactTest {

    private val clients = listOf(
        ClientEntity(id = 1, name = "Pat Doe", phone = "301-555-0101", email = "pat@example.com", address = "1 Main St"),
        ClientEntity(id = 2, name = "Sam Roe", phone = "301-555-0202")
    )

    @Test
    fun linkedClientFillsPhoneAndEmail() {
        val c = ProposalContact.from(EstimateEntity(clientId = 1, clientName = "Pat Doe", jobAddress = "9 Oak Rd"), clients)
        assertEquals("301-555-0101", c.phone)
        assertEquals("pat@example.com", c.email)
        assertEquals("9 Oak Rd", c.address)
    }

    @Test
    fun unlinkedEstimateMatchesByName() {
        val c = ProposalContact.from(EstimateEntity(clientName = "sam roe"), clients)
        assertEquals("301-555-0202", c.phone)
        assertEquals("", c.email)
    }

    @Test
    fun missingValuesPrintAsBlankLines() {
        val c = ProposalContact.from(EstimateEntity(), clients)
        assertEquals(ProposalContact.BLANK, ProposalContact.orBlank(c.phone))
        assertEquals(ProposalContact.BLANK, ProposalContact.orBlank(c.name))
    }
}
