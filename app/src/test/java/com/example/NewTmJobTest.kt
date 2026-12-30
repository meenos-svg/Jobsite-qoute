package com.example

import com.example.data.ClientEntity
import com.example.ui.NewTmJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewTmJobTest {
    private val clients = listOf(
        ClientEntity(id = 1, name = "Sample One", address = "1 Example St"),
        ClientEntity(id = 2, name = "Same Name", address = "2 Example St"),
        ClientEntity(id = 3, name = "same name", address = "3 Example St")
    )

    @Test
    fun theTitleMarksItByTheHourOnce() {
        assertEquals("T&M – Fix a gate", NewTmJob(" Fix a gate ").title)
        assertEquals("T&M – Fix a gate", NewTmJob("t&m - Fix a gate").title)
        assertEquals("T&M – Sample One", NewTmJob("", clientName = "Sample One").title)
        assertEquals("T&M – Client", NewTmJob("").title)
    }

    @Test
    fun aSavedClientIsTiedInOnlyWhenItsClearWhichOne() {
        assertEquals(NewTmJob("Gate", 1, "Sample One", "1 Example St"), NewTmJob.of("Gate", " sample one", "", clients))
        assertEquals("5 Other St", NewTmJob.of("Gate", "Sample One", "5 Other St", clients).address)
        assertNull(NewTmJob.of("Gate", "Same Name", "", clients).clientId)
        assertEquals(NewTmJob("Gate", null, "Somebody New", ""), NewTmJob.of("Gate", "Somebody New", "", clients))
        assertNull(NewTmJob.of("Gate", "", "", clients + ClientEntity(id = 9, name = "")).clientId)
    }
}
