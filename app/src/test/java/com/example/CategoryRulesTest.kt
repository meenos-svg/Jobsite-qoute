package com.example

import com.example.data.ConstructionCategories
import com.example.domain.BarcodeMaterialParser
import com.example.domain.PriceBookCsvImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryRulesTest {

    private fun cat(name: String, hint: String = "") = BarcodeMaterialParser.normalizeCategory(hint, name)

    @Test
    fun listKeepsItsEndsAndHasNoRepeats() {
        assertEquals("Framing", ConstructionCategories.ALL.first())
        assertEquals("General", ConstructionCategories.ALL.last())
        assertEquals(ConstructionCategories.ALL.size, ConstructionCategories.ALL.map { it.lowercase() }.toSet().size)
        assertTrue(ConstructionCategories.ALL.containsAll(listOf("Fencing", "Concrete", "Hardware", "Painting", "Flooring", "Tile")))
    }

    @Test
    fun fenceItemsGoToFencing() {
        assertEquals("Fencing", cat("5/8-in x 5-1/2-in x 6-ft Unfinished Cedar Dog Ear Fence Picket"))
        assertEquals("Fencing", cat("2x4x8 Pressure Treated Fence Rail"))
        assertEquals("Fencing", cat("4-ft x 6-ft Cedar Walk Gate"))
        assertEquals("Fencing", cat("Heavy Duty Gate Latch"))
        assertEquals("Fencing", cat("6-ft x 50-ft Galvanized Chain-Link Fabric"))
        assertEquals("Plumbing", cat("3/4 in. Brass Gate Valve"))
    }

    @Test
    fun newTradesAreSortedByName() {
        assertEquals("Concrete", cat("80 lb. High-Strength Concrete Mix Bag"))
        assertEquals("Concrete", cat("50-lb Fast Setting Quikrete"))
        assertEquals("Tile", cat("1/2 in. Cement Board 3x5"))
        assertEquals("Tile", cat("12x24 Porcelain Floor Tile"))
        assertEquals("Hardware", cat("Black Self-Closing Hinge 2-Pack"))
        assertEquals("Flooring", cat("7mm Waterproof Vinyl Plank"))
        assertEquals("Painting", cat("Exterior Semi-Transparent Wood Stain 1 gal"))
        assertEquals("Bath & Shower", cat("60 in. Alcove Bathtub"))
        assertEquals("Cabinets", cat("30 in. Base Cabinet"))
        assertEquals("Doors & Windows", cat("36 in. Steel Entry Door"))
        assertEquals("Siding", cat("Vinyl Siding Panel Dutch Lap"))
        assertEquals("Insulation", cat("R-13 Kraft Faced Insulation"))
        assertEquals("Landscaping", cat("2 cu ft Brown Mulch"))
    }

    @Test
    fun whatWorkedBeforeStillLandsInTheSamePlace() {
        assertEquals("Framing", cat("2x4x8 Kiln-Dried SPF Framing Stud"))
        assertEquals("Framing", cat("3/4 in. x 4x8 T&G Plywood Subfloor"))
        assertEquals("Decking", cat("5/4x6x12 Pressure-Treated Deck Board"))
        assertEquals("Drywall", cat("1/2 in. x 4x8 Standard Gypsum Drywall"))
        assertEquals("Fasteners", cat("3-1/4 in. Framing Nails (2,000 ct. Box)"))
        assertEquals("Trim", cat("Paintable Acrylic Latex Painter's Caulk (10 oz)"))
        assertEquals("Trim", cat("3-1/4 in. Primed Pine Door & Window Casing"))
        assertEquals("Roofing", cat("Synthetic Roof Underlayment"))
        assertEquals("Electrical", cat("12/2 NM-B Romex Copper Wire 250 ft Roll"))
        assertEquals("Plumbing", cat("1/2 in. PEX Pipe 100 ft"))
        assertEquals("General", cat("Wheelbarrow"))
    }

    @Test
    fun aCategoryNamedInTheFileIsUsedAsWritten() {
        assertEquals("Fencing", cat("Wheelbarrow", hint = "fencing"))
        assertEquals("Doors & Windows", cat("Thing", hint = "Doors & Windows"))
        // a near miss still finds the right place
        assertEquals("Painting", cat("Thing", hint = "Paint"))
        val csv = """
            lowes_item_number,item_name,category,unit,unit_cost
            26812,"6-ft Cedar Dog Ear Fence Picket",Fencing,each,3.78
            10385,"80 lb. Concrete Mix",Concrete,bag,6.85
        """.trimIndent()
        val table = PriceBookCsvImporter.parseCsv(csv, "lowes.csv")
        val items = PriceBookCsvImporter.mapToPriceBookPreview(table, PriceBookCsvImporter.autoDetectMapping(table.headers), emptyList()).validItems
        assertEquals(listOf("Fencing", "Concrete"), items.map { it.category })
        assertEquals(0.25, items[1].defaultLaborHrs, 0.0001)
    }
}
