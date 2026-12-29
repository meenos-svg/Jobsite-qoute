package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.DuplicateLineItemChecker
import com.example.domain.FitCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FitCheckTest {
    private var next = 1L
    private fun line(name: String, category: String = "General", unit: String = "each") =
        EstimateLineItemEntity(id = next++, estimateId = 1, category = category, itemName = name, qty = 1.0, unit = unit, wastePct = 0.0, unitMaterialCost = 1.0, laborHours = 1.0)
    private fun odd(notes: String, vararg lines: EstimateLineItemEntity, title: String = "Smith job") =
        FitCheck.check(lines.toList(), title, notes, 1).odd.map { it.line.itemName }

    private val thinset = "Modified Thinset Tile Mortar (50 lb)"

    @Test
    fun thinsetNeedsTile() {
        assertEquals(listOf(thinset), odd("Basement bedroom, vinyl plank floor", line(thinset, "Tile"), line("Vinyl plank flooring", "Flooring")))
        assertTrue(odd("Tile the entry", line(thinset)).isEmpty())
        assertTrue(odd("", line(thinset), line("12x24 porcelain tile", "Tile")).isEmpty())
        assertEquals("grout is no reason for thinset", 2, odd("Bedroom", line(thinset), line("Sanded grout")).size)
        assertEquals("tile coming out isn't new tile", listOf(thinset), odd("Tear out the old tile floor, lay vinyl plank", line(thinset), line("Tear out tile floor", "Demo")))
        assertEquals("a drop ceiling isn't tile work", listOf(thinset), odd("Bedroom", line(thinset), line("2x2 ceiling tile")))
        assertTrue(odd("Set posts", line("Non-shrink grout")).isEmpty())
    }

    @Test
    fun otherPartsNeedTheirWork() {
        assertEquals(1, odd("Paint the bedroom", line("All-Purpose Joint Compound", "Drywall")).size)
        assertTrue(odd("Hang drywall", line("All-Purpose Joint Compound", "Drywall")).isEmpty())
        assertEquals(1, odd("Vinyl plank in the bedroom", line("Carpet pad")).size)
        assertTrue(odd("New carpet in the bedroom", line("Carpet pad")).isEmpty())
        assertEquals(1, odd("Bedroom paint", line("Drip edge")).size)
        assertTrue(odd("", line("Architectural shingles", "Roofing"), line("Drip edge", "Roofing")).isEmpty())
    }

    @Test
    fun bathroomFixturesNeedABathroom() {
        assertEquals(listOf("36 in. vanity"), odd("Basement bedroom", line("36 in. vanity")))
        assertTrue(odd("Bedroom and bath", line("36 in. vanity")).isEmpty())
        assertTrue("nothing says what room", odd("Smith house", line("36 in. vanity")).isEmpty())
    }

    @Test
    fun moistureItemsAreNeverFlagged() {
        assertTrue(odd("Basement bedroom", line("1/2 in. moisture-resistant drywall", "Drywall"), line("6 mil polyethylene sheeting"), line("Mold-resistant joint compound"), line("Greenboard")).isEmpty())
    }

    @Test
    fun tearsOutWhatTheNotesSayIsThere() {
        val demo = "Tear out and dispose of existing drywall, ceiling and walls"
        assertEquals(listOf(demo), odd("Bedroom has paneling on the walls, hang drywall", line(demo, "Demo"), line("Tear out drop ceiling grid", "Demo")))
        assertTrue(odd("Bedroom has paneling, tear out the drywall ceiling", line(demo, "Demo")).isEmpty())
        assertTrue(odd("Hang drywall in the bedroom", line(demo, "Demo")).isEmpty())
    }

    @Test
    fun aTitleThatDisagreesIsAsked() {
        fun title(t: String, notes: String, kept: Set<String> = emptySet()) = FitCheck.check(emptyList(), t, notes, 1, kept)
        val r = title("Adding bathroom in basement", "New bedroom, paneling on the walls")
        assertEquals("The title says bathroom, but the notes say bedroom.", r.title)
        assertNull(title("Adding bathroom in basement", "New bedroom, paneling on the walls", setOf(r.titleKey)).title)
        assertNull(title("Basement bedroom", "Bedroom and a bath").title)
        assertNull(title("Smith", "Bedroom").title)
        assertEquals("The first line of the notes says bathroom, but the rest says bedroom.", title("Smith", "Adding a bathroom\nHang drywall in the bedroom").title)
        assertNull("walk-through rooms", title("Smith", "Bathroom\nnew floor\n\nBedroom\npaint").title)
    }

    @Test
    fun keepsAndDuplicates() {
        val t = line(thinset)
        assertTrue(FitCheck.check(listOf(t), "", "Bedroom", 1, setOf(FitCheck.keepKey(t))).isEmpty)
        val a = line("Tear out drywall", "Demo", "sq ft"); val b = line("Demo existing drywall", "Demo", "sq ft")
        assertEquals(listOf(a to b), FitCheck.check(listOf(a, b), "", "", 1).duplicates)
        assertTrue(FitCheck.check(listOf(a, b), "", "", 1, notDuplicates = setOf(DuplicateLineItemChecker.pairKey(a, b))).isEmpty)
    }
}
