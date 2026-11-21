package com.example

import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.domain.EstimateCalculator
import com.example.domain.ProposalExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BusinessProfileSettingsTest {

    @Test
    fun parseLicenseInput_supportsMultiStateOneLineAndDeduplicates() {
        val raw = "MHIC 137356, MD 118502, PA PA161294, WV WV060862, MD 118502"
        val parsed = GlobalSettings.parseLicenseInput(raw)
        assertEquals(
            listOf("MHIC 137356", "MD 118502", "PA PA161294", "WV WV060862"),
            parsed
        )

        val settings = GlobalSettings(contractorLicenses = parsed)
        assertEquals("MHIC 137356, MD 118502, PA PA161294, WV WV060862", settings.singleLineLicenses)
        assertEquals("MHIC 137356 • MD 118502 • PA PA161294 • WV WV060862", settings.formattedLicenses)
    }

    @Test
    fun addressAndZipHelpers_formatCleanly() {
        val settings = GlobalSettings(
            contractorAddress = "1240 Builders Way, Suite B",
            contractorCity = "Frederick",
            contractorState = "MD",
            contractorZip = " 21701 "
        )
        assertEquals("21701", settings.cleanZipCode)
        assertEquals("Frederick, MD 21701", settings.formattedCityStateZip)
        assertEquals("1240 Builders Way, Suite B, Frederick, MD 21701", settings.formattedAddress)

        val zipOnly = GlobalSettings(contractorZip = "21701")
        assertEquals("21701", zipOnly.formattedCityStateZip)
        assertEquals("21701", zipOnly.formattedAddress)
    }

    @Test
    fun proposalCsvExport_autoPopulatesFullBusinessProfileAndLogoDataUrl() {
        val logoDataUrl = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
        val settings = GlobalSettings(
            contractorCompany = "PPM Construction LLC",
            contractorPhone = "+1 (240) 284-2465",
            contractorEmail = "office@ppmconstruction.com",
            contractorAddress = "1240 Builders Way",
            contractorCity = "Frederick",
            contractorState = "MD",
            contractorZip = "21701",
            contractorWebsite = "https://ppmconstruction.com",
            contractorLicenses = listOf("MHIC 137356", "MD 118502", "PA PA161294", "WV WV060862"),
            contractorLogoPath = "",
            contractorLogoDataUrl = logoDataUrl
        )
        val estimate = EstimateEntity(
            id = 7L,
            clientName = "Taylor Jordan",
            jobAddress = "412 Oak Ridge Rd",
            projectTitle = "Composite Deck Build"
        )
        val items = listOf(
            EstimateLineItemEntity(
                id = 1L,
                estimateId = 7L,
                category = "Decking",
                itemName = "Trex Composite Deck Board",
                qty = 40.0,
                unit = "board",
                wastePct = 10.0,
                unitMaterialCost = 32.0,
                laborHours = 8.0
            )
        )
        val calc = EstimateCalculator.calculate(items, settings)

        val csv = ProposalExporter.buildCsv(
            estimate = estimate,
            calculation = calc,
            settings = settings,
            groupedView = true
        )

        assertTrue(csv.contains("PPM Construction LLC"))
        assertTrue(csv.contains("+1 (240) 284-2465"))
        assertTrue(csv.contains("office@ppmconstruction.com"))
        assertTrue(csv.contains("1240 Builders Way, Frederick, MD 21701"))
        assertTrue(csv.contains("https://ppmconstruction.com"))
        assertTrue(csv.contains("MHIC 137356 | MD 118502 | PA PA161294 | WV WV060862"))
        assertTrue(csv.contains(logoDataUrl))
        assertFalse(csv.contains("Labor Hours"))
    }
}
