package com.example

import com.example.data.ClientEntity
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.data.StarterPriceBook
import com.example.domain.ClientMetricsCalculator
import com.example.domain.EstimateCalculator
import com.example.domain.PnlStatusFilter
import com.example.domain.PnlTimeframeFilter
import com.example.domain.PriceBookMatcher
import com.example.domain.ProfitLossCalculator
import com.example.domain.ProposalExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.util.Calendar

class EstimateCalculatorTest {

    @Test
    fun wasteRoundingUp_handlesExactAndFractionalQuantitiesDeterministically() {
        // 10 * 1.10 = 11.0 exact (must NOT become 12 due to floating-point artifact)
        assertEquals(11, EstimateCalculator.computeBilledQty(10.0, 10.0))
        // 12 * 1.10 = 13.2 -> rounds UP to 14 whole boards
        assertEquals(14, EstimateCalculator.computeBilledQty(12.0, 10.0))
        // 2 * 1.00 = 2 exact for hardware (0% waste)
        assertEquals(2, EstimateCalculator.computeBilledQty(2.0, 0.0))
        // 0 quantity -> 0 billed
        assertEquals(0, EstimateCalculator.computeBilledQty(0.0, 10.0))
    }

    @Test
    fun calculate_computesSubtotalsMarkupsTaxAndGrandTotalDeterministically() {
        val items = listOf(
            EstimateLineItemEntity(
                id = 1,
                estimateId = 1,
                category = "Framing",
                itemName = "2x4x8 Stud",
                qty = 12.0,
                unit = "board",
                wastePct = 10.0, // billedQty = ceil(13.2) = 14
                unitMaterialCost = 4.00, // 14 * 4.00 = 56.00
                laborHours = 2.0, // 2 * 100 = 200.00
                needsVerification = true,
                verificationNote = "Verify wall height"
            ),
            EstimateLineItemEntity(
                id = 2,
                estimateId = 1,
                category = "Fasteners",
                itemName = "Framing Nails Box",
                qty = 1.0,
                unit = "box",
                wastePct = 0.0, // billedQty = 1
                unitMaterialCost = 50.00, // 50.00
                laborHours = 0.0,
                needsVerification = false
            )
        )
        val materialOnlyTaxSettings = GlobalSettings(
            hourlyLaborRate = 100.0,
            materialMarkupPct = 10.0,
            laborMarkupPct = 20.0,
            taxRatePct = 10.0,
            taxMaterialsOnly = true
        )

        val result = EstimateCalculator.calculate(items, materialOnlyTaxSettings)

        assertEquals(BigDecimal("106.00"), result.materialSubtotal)
        assertEquals(BigDecimal("200.00"), result.laborSubtotal)
        assertEquals(BigDecimal("10.60"), result.materialMarkupAmount)
        assertEquals(BigDecimal("40.00"), result.laborMarkupAmount)
        assertEquals(BigDecimal("50.60"), result.totalMarkup)
        assertEquals(BigDecimal("356.60"), result.subtotalBeforeTax)
        // Tax on materials + material markup only: (106.00 + 10.60) * 10% = 11.66
        assertEquals(BigDecimal("11.66"), result.taxAmount)
        assertEquals(BigDecimal("368.26"), result.grandTotal)
        assertEquals(1, result.verificationItems.size)
        assertEquals(2, result.categoryGroups.size)

        // Verify optional full-subtotal tax mode (materials + labor + markups)
        val fullTaxResult = EstimateCalculator.calculate(
            items,
            materialOnlyTaxSettings.copy(taxMaterialsOnly = false)
        )
        assertEquals(BigDecimal("35.66"), fullTaxResult.taxAmount)
        assertEquals(BigDecimal("392.26"), fullTaxResult.grandTotal)
    }

    @Test
    fun calculate_appliesEmergencyRateMultiplierToLaborDeterministically() {
        val items = listOf(
            EstimateLineItemEntity(
                id = 1,
                estimateId = 1,
                category = "Plumbing",
                itemName = "Burst Pipe Repair",
                qty = 1.0,
                unit = "each",
                wastePct = 0.0,
                unitMaterialCost = 100.00,
                laborHours = 2.0
            )
        )
        val emergencySettings = GlobalSettings(
            hourlyLaborRate = 100.0,
            emergencyRateMultiplier = 1.5,
            materialMarkupPct = 10.0,
            laborMarkupPct = 0.0,
            taxRatePct = 10.0,
            taxMaterialsOnly = true
        )

        val result = EstimateCalculator.calculate(items, emergencySettings)

        assertEquals(BigDecimal("150.00"), result.effectiveHourlyRate)
        assertEquals(BigDecimal("100.00"), result.materialSubtotal)
        // 2.0 hrs * ($100 * 1.5 = $150/hr) = $300.00
        assertEquals(BigDecimal("300.00"), result.laborSubtotal)
        assertEquals(BigDecimal("10.00"), result.materialMarkupAmount)
        // Tax materials only: ($100 + $10) * 10% = $11.00 (emergency labor excluded)
        assertEquals(BigDecimal("11.00"), result.taxAmount)
        assertEquals(BigDecimal("421.00"), result.grandTotal)
    }

    @Test
    fun priceBookMatcher_matchesDimensionalLumberWithoutCrossDimensionFalsePositives() {
        val book = StarterPriceBook.defaultItems()

        val match2x4 = PriceBookMatcher.findBestMatch(
            itemName = "2x4x8 SPF Stud Lumber",
            category = "Framing",
            priceBook = book
        )
        assertNotNull(match2x4)
        assertEquals("00006014", match2x4?.lowes_item_number)

        val matchDrywall = PriceBookMatcher.findBestMatch(
            itemName = "5/8 in 4x8 Fire Rated Type X Drywall Sheet",
            category = "Drywall",
            priceBook = book
        )
        assertNotNull(matchDrywall)
        assertEquals("00011748", matchDrywall?.lowes_item_number)

        val noMatch = PriceBookMatcher.findBestMatch(
            itemName = "Custom Marble Waterfall Island Slab",
            category = "General",
            priceBook = book
        )
        assertNull(noMatch)
    }

    @Test
    fun profitLossCalculator_filtersByStatusAndTimeframeAndFlagsLowMarginJobs() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 15, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val novMs = nowCal.timeInMillis
        val octCal = Calendar.getInstance().apply {
            set(2026, Calendar.OCTOBER, 10, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val octMs = octCal.timeInMillis
        val oldCal = Calendar.getInstance().apply {
            set(2025, Calendar.MARCH, 5, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val oldMs = oldCal.timeInMillis

        val estimates = listOf(
            EstimateEntity(
                id = 1,
                projectTitle = "Accepted Deck Build",
                status = EstimateStatus.WON_IN_PROGRESS.wireValue,
                createdAt = novMs,
                updatedAt = novMs
            ),
            EstimateEntity(
                id = 2,
                projectTitle = "Finished Kitchen Remodel",
                status = EstimateStatus.COMPLETED.wireValue,
                isArchived = true,
                createdAt = octMs,
                updatedAt = octMs
            ),
            EstimateEntity(
                id = 3,
                projectTitle = "Pending Fence Repair",
                status = EstimateStatus.PROPOSAL_SENT.wireValue,
                createdAt = oldMs,
                updatedAt = oldMs
            )
        )

        val lineItems = listOf(
            // Job 1 (Accepted): $1000 cost
            EstimateLineItemEntity(
                id = 10, estimateId = 1, category = "Decking", itemName = "Deck Package",
                qty = 1.0, unit = "job", wastePct = 0.0, unitMaterialCost = 1000.0, laborHours = 0.0
            ),
            // Job 2 (Finished, Archived): $2000 cost
            EstimateLineItemEntity(
                id = 20, estimateId = 2, category = "General", itemName = "Kitchen Scope",
                qty = 1.0, unit = "job", wastePct = 0.0, unitMaterialCost = 2000.0, laborHours = 0.0
            ),
            // Job 3 (Pending, old): $500 cost
            EstimateLineItemEntity(
                id = 30, estimateId = 3, category = "Framing", itemName = "Fence Posts",
                qty = 1.0, unit = "job", wastePct = 0.0, unitMaterialCost = 500.0, laborHours = 0.0
            )
        )

        // 15% material markup => Revenue = 1.15 * Cost => Net Profit = 0.15 * Cost => Margin = 15/115 = 13.04% (<20%, low margin)
        val thinMarginSettings = GlobalSettings(
            hourlyLaborRate = 100.0,
            materialMarkupPct = 15.0,
            laborMarkupPct = 15.0,
            taxRatePct = 8.0
        )

        val allTimeAll = ProfitLossCalculator.calculate(
            estimates = estimates,
            allLineItems = lineItems,
            settings = thinMarginSettings,
            statusFilter = PnlStatusFilter.ALL,
            timeframeFilter = PnlTimeframeFilter.ALL_TIME,
            nowMs = novMs
        )
        // Total cost = 3500.00, revenue (pre-tax) = 4025.00, netProfit = 525.00
        assertEquals(BigDecimal("4025.00"), allTimeAll.totalRevenue)
        assertEquals(BigDecimal("3500.00"), allTimeAll.totalCosts)
        assertEquals(BigDecimal("525.00"), allTimeAll.netProfit)
        assertEquals(3, allTimeAll.jobRows.size)
        assertEquals(3, allTimeAll.monthlySeries.size)
        assertEquals(3, allTimeAll.lowMarginCount)
        assertTrue(allTimeAll.jobRows.first().isLowMargin)
        assertFalse(allTimeAll.jobRows.first().isCriticalMargin)

        // Approved / Won Only (includes Accepted + Finished, excludes Pending)
        val wonOnly = ProfitLossCalculator.calculate(
            estimates = estimates,
            allLineItems = lineItems,
            settings = thinMarginSettings,
            statusFilter = PnlStatusFilter.APPROVED_WON,
            timeframeFilter = PnlTimeframeFilter.ALL_TIME,
            nowMs = novMs
        )
        assertEquals(2, wonOnly.jobRows.size)
        assertEquals(BigDecimal("3450.00"), wonOnly.totalRevenue)
        assertEquals(BigDecimal("3000.00"), wonOnly.totalCosts)
        assertEquals(BigDecimal("450.00"), wonOnly.netProfit)

        // This Month filter only includes November estimate (Job 1)
        val thisMonth = ProfitLossCalculator.calculate(
            estimates = estimates,
            allLineItems = lineItems,
            settings = thinMarginSettings,
            statusFilter = PnlStatusFilter.ALL,
            timeframeFilter = PnlTimeframeFilter.THIS_MONTH,
            nowMs = novMs
        )
        assertEquals(1, thisMonth.jobRows.size)
        assertEquals(1L, thisMonth.jobRows.first().estimate.id)

        // Healthy margin (>20%): 35% markup => 35/135 = 25.93% margin => 0 low margin jobs
        val healthyMargin = ProfitLossCalculator.calculate(
            estimates = estimates,
            allLineItems = lineItems,
            settings = thinMarginSettings.copy(materialMarkupPct = 35.0),
            statusFilter = PnlStatusFilter.ALL,
            timeframeFilter = PnlTimeframeFilter.ALL_TIME,
            nowMs = novMs
        )
        assertEquals(0, healthyMargin.lowMarginCount)
        assertFalse(healthyMargin.jobRows.first().isLowMargin)
    }

    @Test
    fun clientMetricsCalculator_tracksLifetimeValueRecurringCustomersAndUnlinkedNames() {
        val clients = listOf(
            ClientEntity(id = 1, name = "Sarah Jenkins", phone = "555-0101", email = "sarah@example.com"),
            ClientEntity(id = 2, name = "Marcus Cole", phone = "555-0202")
        )
        val estimates = listOf(
            // Explicitly linked won job for Sarah
            EstimateEntity(
                id = 10, clientId = 1, clientName = "Sarah Jenkins",
                projectTitle = "Backyard Deck", status = EstimateStatus.COMPLETED.wireValue, isArchived = true
            ),
            // Case-insensitive name-matched won job for Sarah (pre-link)
            EstimateEntity(
                id = 11, clientId = null, clientName = "sarah jenkins",
                projectTitle = "Pergola Addition", status = EstimateStatus.WON_IN_PROGRESS.wireValue
            ),
            // Open quote for Sarah (counts in totalQuoted, NOT in won LTV)
            EstimateEntity(
                id = 12, clientId = 1, clientName = "Sarah Jenkins",
                projectTitle = "Garage Shelving", status = EstimateStatus.PROPOSAL_SENT.wireValue
            ),
            // Single draft quote for Marcus
            EstimateEntity(
                id = 13, clientId = 2, clientName = "Marcus Cole",
                projectTitle = "Drywall Patch", status = EstimateStatus.DRAFT.wireValue
            ),
            // Unlinked named client not yet in directory
            EstimateEntity(
                id = 14, clientId = null, clientName = "Elena Vance",
                projectTitle = "Front Porch Trim", status = EstimateStatus.DRAFT.wireValue
            )
        )
        val lineItems = listOf(
            EstimateLineItemEntity(
                id = 1, estimateId = 10, category = "Decking", itemName = "Deck",
                qty = 1.0, unit = "job", wastePct = 0.0, unitMaterialCost = 1000.0, laborHours = 0.0
            ),
            EstimateLineItemEntity(
                id = 2, estimateId = 11, category = "Framing", itemName = "Pergola",
                qty = 1.0, unit = "job", wastePct = 0.0, unitMaterialCost = 500.0, laborHours = 0.0
            ),
            EstimateLineItemEntity(
                id = 3, estimateId = 12, category = "General", itemName = "Shelves",
                qty = 1.0, unit = "job", wastePct = 0.0, unitMaterialCost = 200.0, laborHours = 0.0
            ),
            EstimateLineItemEntity(
                id = 4, estimateId = 13, category = "Drywall", itemName = "Patch",
                qty = 1.0, unit = "job", wastePct = 0.0, unitMaterialCost = 300.0, laborHours = 0.0
            )
        )
        // Zero markup & zero tax for simple exact verification
        val zeroSettings = GlobalSettings(
            hourlyLaborRate = 100.0,
            materialMarkupPct = 0.0,
            laborMarkupPct = 0.0,
            taxRatePct = 0.0
        )

        val summary = ClientMetricsCalculator.calculate(clients, estimates, lineItems, zeroSettings)

        assertEquals(2, summary.totalClients)
        assertEquals(1, summary.recurringClientsCount)
        assertEquals(BigDecimal("1500.00"), summary.totalLifetimeValue)
        assertEquals(listOf("Elena Vance"), summary.unlinkedEstimateClientNames)

        val sarah = summary.profiles.first { it.client.id == 1L }
        assertTrue(sarah.isRecurring)
        assertEquals(3, sarah.totalJobsCount)
        assertEquals(2, sarah.wonJobsCount)
        assertEquals(1, sarah.pendingJobsCount)
        assertEquals(BigDecimal("1500.00"), sarah.lifetimeValue)
        assertEquals(BigDecimal("1700.00"), sarah.totalQuotedValue)

        val marcus = summary.profiles.first { it.client.id == 2L }
        assertFalse(marcus.isRecurring)
        assertEquals(1, marcus.totalJobsCount)
        assertEquals(0, marcus.wonJobsCount)
        assertEquals(BigDecimal("0.00"), marcus.lifetimeValue)
        assertEquals(BigDecimal("300.00"), marcus.totalQuotedValue)
    }

    @Test
    fun sentEstimate_expiresAfter14DaysAndDeniedExcludedFromWonTotals() {
        val nowMs = 1_800_000_000_000L
        val dayMs = 24L * 60L * 60L * 1000L

        val pending30Days = EstimateEntity(
            id = 1,
            projectTitle = "Old Pending Quote",
            status = EstimateStatus.PROPOSAL_SENT.wireValue,
            isArchived = false,
            updatedAt = nowMs - (14L * dayMs)
        )
        val pending29Days = EstimateEntity(
            id = 2,
            projectTitle = "Recent Pending Quote",
            status = EstimateStatus.PROPOSAL_SENT.wireValue,
            isArchived = false,
            updatedAt = nowMs - (13L * dayMs)
        )
        val accepted45Days = EstimateEntity(
            id = 3,
            projectTitle = "Won Long Project",
            status = EstimateStatus.WON_IN_PROGRESS.wireValue,
            isArchived = false,
            updatedAt = nowMs - (45L * dayMs)
        )
        val alreadyArchivedPending = EstimateEntity(
            id = 4,
            projectTitle = "Archived Pending",
            status = EstimateStatus.PROPOSAL_SENT.wireValue,
            isArchived = true,
            updatedAt = nowMs - (45L * dayMs)
        )

        assertTrue(pending30Days.isExpiredPending(nowMs))
        assertEquals(0, pending30Days.daysUntilPendingExpiry(nowMs))
        assertFalse(pending29Days.isExpiredPending(nowMs))
        assertEquals(1, pending29Days.daysUntilPendingExpiry(nowMs))
        assertFalse(accepted45Days.isExpiredPending(nowMs))
        assertNull(accepted45Days.daysUntilPendingExpiry(nowMs))
        assertFalse(alreadyArchivedPending.isExpiredPending(nowMs))
        // Drafts never expire
        val oldDraft = EstimateEntity(id = 5, status = EstimateStatus.DRAFT.wireValue, updatedAt = nowMs - (60L * dayMs))
        assertFalse(oldDraft.isExpiredPending(nowMs))
        assertNull(oldDraft.daysUntilPendingExpiry(nowMs))

        // Verify Denied status wire parsing & exclusion from Approved/Won P&L filter
        assertEquals(EstimateStatus.DENIED, EstimateStatus.fromWire("denied"))
        assertFalse(EstimateStatus.DENIED.isApprovedOrWon)

        val deniedEst = EstimateEntity(
            id = 5,
            projectTitle = "Auto-Denied Quote",
            status = EstimateStatus.DENIED.wireValue,
            isArchived = true,
            createdAt = nowMs,
            updatedAt = nowMs
        )
        val lines = listOf(
            EstimateLineItemEntity(
                id = 100, estimateId = 5, category = "General", itemName = "Scope",
                qty = 1.0, unit = "job", wastePct = 0.0, unitMaterialCost = 800.0, laborHours = 0.0
            )
        )
        val pnlWon = ProfitLossCalculator.calculate(
            estimates = listOf(deniedEst),
            allLineItems = lines,
            settings = GlobalSettings(materialMarkupPct = 20.0, taxRatePct = 0.0),
            statusFilter = PnlStatusFilter.APPROVED_WON,
            timeframeFilter = PnlTimeframeFilter.ALL_TIME,
            nowMs = nowMs
        )
        assertEquals(0, pnlWon.jobRows.size)
        assertEquals(BigDecimal("0.00"), pnlWon.totalRevenue)
    }

    @Test
    fun proposalExporter_embedsBase64LogoInCsvHeaderWhenPresent() {
        val tempLogo = File.createTempFile("test_company_logo", ".png")
        try {
            tempLogo.writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
            val est = EstimateEntity(id = 7, projectTitle = "Deck Remodel", clientName = "Jane Doe")
            val settingsWithLogo = GlobalSettings(
                contractorCompany = "Summit Craft Builders",
                contractorLogoPath = tempLogo.absolutePath
            )
            val calc = EstimateCalculator.calculate(emptyList(), settingsWithLogo)

            val csvWithLogo = ProposalExporter.buildCsv(est, calc, settingsWithLogo)
            assertTrue(csvWithLogo.contains("Company Logo,Embedded (Base64 PNG),Logo Data URI,\"data:image/png;base64,iVBORw0KGgo=\""))

            val csvWithoutLogo = ProposalExporter.buildCsv(est, calc, settingsWithLogo.copy(contractorLogoPath = ""))
            assertFalse(csvWithoutLogo.contains("Company Logo,Embedded"))
        } finally {
            tempLogo.delete()
        }
    }

    @Test
    fun voiceMemo_durationFormattingAndTranscriptState() {
        assertEquals("00:00", com.example.domain.VoiceMemoAudioController.formatDuration(0L))
        assertEquals("00:00", com.example.domain.VoiceMemoAudioController.formatDuration(-500L))
        assertEquals("00:09", com.example.domain.VoiceMemoAudioController.formatDuration(9_400L))
        assertEquals("02:15", com.example.domain.VoiceMemoAudioController.formatDuration(135_000L))
        assertEquals("03:00", com.example.domain.VoiceMemoAudioController.formatDuration(180_000L))

        val untranscribed = com.example.data.VoiceMemoEntity(
            id = 1,
            estimateId = 10,
            title = "Onsite Voice Memo #1",
            filePath = "/tmp/memo.m4a",
            durationMs = 14_000L
        )
        assertFalse(untranscribed.isTranscribed)

        val transcribed = untranscribed.copy(
            transcript = "Need 24 pressure-treated 2x8x12 joists and composite railing."
        )
        assertTrue(transcribed.isTranscribed)
    }

    @Test
    fun hiddenLineItems_rollupIntoGroupedClientRowsAndPreserveExactTotals() {
        val visibleItem = EstimateLineItemEntity(
            id = 1,
            estimateId = 10,
            category = "Decking",
            itemName = "Composite Deck Railing Kit",
            qty = 2.0,
            unit = "each",
            wastePct = 0.0,
            unitMaterialCost = 100.0,
            laborHours = 2.0,
            matchedSkuCode = "00816438",
            hiddenInClientProposal = false
        )
        val hiddenFastener1 = EstimateLineItemEntity(
            id = 2,
            estimateId = 10,
            category = "Fasteners",
            itemName = "Secret Bulk Structural Screws",
            qty = 3.0,
            unit = "box",
            wastePct = 0.0,
            unitMaterialCost = 30.0,
            laborHours = 0.5,
            matchedSkuCode = "FST-SEC-1",
            hiddenInClientProposal = true
        )
        val hiddenFastener2 = EstimateLineItemEntity(
            id = 3,
            estimateId = 10,
            category = "Fasteners",
            itemName = "Hidden Joist Hangers",
            qty = 10.0,
            unit = "each",
            wastePct = 0.0,
            unitMaterialCost = 2.50,
            laborHours = 1.0,
            matchedSkuCode = "FST-SEC-2",
            hiddenInClientProposal = true
        )

        val settings = GlobalSettings(
            hourlyLaborRate = 100.0,
            materialMarkupPct = 0.0,
            laborMarkupPct = 0.0,
            taxRatePct = 0.0
        )

        val calcWithHidden = EstimateCalculator.calculate(
            listOf(visibleItem, hiddenFastener1, hiddenFastener2),
            settings
        )
        val calcAllVisible = EstimateCalculator.calculate(
            listOf(
                visibleItem,
                hiddenFastener1.copy(hiddenInClientProposal = false),
                hiddenFastener2.copy(hiddenInClientProposal = false)
            ),
            settings
        )

        // Grand total and subtotals must remain 100% identical when hiding items from the client
        assertEquals(calcAllVisible.grandTotal, calcWithHidden.grandTotal)
        assertEquals(calcAllVisible.materialSubtotal, calcWithHidden.materialSubtotal)
        assertEquals(calcAllVisible.laborSubtotal, calcWithHidden.laborSubtotal)
        assertEquals(1, calcWithHidden.visibleLineCount)
        assertEquals(2, calcWithHidden.hiddenLineCount)

        // Client proposal rows contain 1 itemized row + 1 grouped rollup row for Fasteners
        assertEquals(2, calcWithHidden.clientProposalRows.size)
        val itemized = calcWithHidden.clientProposalRows[0] as com.example.domain.ClientProposalRow.ItemizedRow
        val grouped = calcWithHidden.clientProposalRows[1] as com.example.domain.ClientProposalRow.GroupedRollupRow
        assertEquals("Composite Deck Railing Kit", itemized.line.item.itemName)
        assertEquals("Fasteners", grouped.group.category)
        assertEquals(2, grouped.group.itemCount)
        assertEquals(BigDecimal("115.00"), grouped.group.materialSubtotal)
        assertEquals(BigDecimal("150.00"), grouped.group.laborSubtotal)
        assertEquals(BigDecimal("265.00"), grouped.group.groupTotal)

        // Sum of displayed client rows matches total direct material + labor cost
        val displayedSum = itemized.line.lineTotal.add(grouped.group.groupTotal)
        assertEquals(calcWithHidden.materialSubtotal.add(calcWithHidden.laborSubtotal), displayedSum)

        // Client CSV omits hidden item names/SKUs while including the grouped rollup
        val est = EstimateEntity(id = 10, projectTitle = "Deck Rail Upgrade")
        val csv = ProposalExporter.buildCsv(est, calcWithHidden, settings, groupedView = false)
        assertTrue(csv.contains("Composite Deck Railing Kit"))
        assertTrue(csv.contains("Fasteners (Grouped Scope)"))
        assertFalse(csv.contains("Secret Bulk Structural Screws"))
        assertFalse(csv.contains("FST-SEC-1"))
        assertFalse(csv.contains("Hidden Joist Hangers"))
        // Visible items linked to a Price Book Lowe's Item # must not expose the item number on client proposals
        assertFalse(csv.contains("00816438"))
    }

    @Test
    fun convertQuoteToActiveJob_locksApprovedScopeAndPinsWonJobsToTop() {
        // Legacy wire values map cleanly to new lifecycle statuses
        assertEquals(EstimateStatus.DRAFT, EstimateStatus.fromWire("draft"))
        assertEquals(EstimateStatus.PROPOSAL_SENT, EstimateStatus.fromWire("proposal_sent"))
        assertEquals(EstimateStatus.PROPOSAL_SENT, EstimateStatus.fromWire("pending"))
        assertEquals(EstimateStatus.WON_IN_PROGRESS, EstimateStatus.fromWire("won_in_progress"))
        assertEquals(EstimateStatus.WON_IN_PROGRESS, EstimateStatus.fromWire("accepted"))
        assertEquals(EstimateStatus.COMPLETED, EstimateStatus.fromWire("completed"))
        assertEquals(EstimateStatus.COMPLETED, EstimateStatus.fromWire("finished"))
        assertEquals(EstimateStatus.DENIED, EstimateStatus.fromWire("denied"))

        // Sorting priority pins Won / In Progress strictly at the top
        val estimates = listOf(
            EstimateEntity(id = 1, projectTitle = "Draft Fence", status = EstimateStatus.DRAFT.wireValue, updatedAt = 5000L),
            EstimateEntity(id = 2, projectTitle = "Sent Patio", status = EstimateStatus.PROPOSAL_SENT.wireValue, updatedAt = 6000L),
            EstimateEntity(id = 3, projectTitle = "Won Deck Build", status = EstimateStatus.WON_IN_PROGRESS.wireValue, approvedAtMs = 4000L, updatedAt = 4000L),
            EstimateEntity(id = 4, projectTitle = "Completed Roof", status = EstimateStatus.COMPLETED.wireValue, updatedAt = 9000L)
        )
        val sortedIds = estimates.sortedWith(
            compareBy<EstimateEntity> { it.estimateStatus().sortPriority }
                .thenByDescending { it.approvedAtMs ?: 0L }
                .thenByDescending { it.updatedAt }
        ).map { it.id }
        assertEquals(listOf(3L, 2L, 1L, 4L), sortedIds)

        // ApprovedScopeSnapshot captures baseline & round-trips cleanly through JSON and Firestore Map
        val estimate = EstimateEntity(
            id = 3,
            projectTitle = "Won Deck Build",
            clientName = "Jordan Miller",
            jobAddress = "1420 Oak Ridge Dr",
            scopeNotes = "12x16 raised deck"
        )
        val lines = listOf(
            EstimateLineItemEntity(
                id = 10,
                estimateId = 3,
                category = "Decking",
                itemName = "5/4x6x12 PT Deck Board",
                qty = 34.0,
                unit = "board",
                wastePct = 10.0,
                unitMaterialCost = 14.0,
                laborHours = 8.0,
                matchedSkuCode = "00142891"
            )
        )
        val settings = GlobalSettings(
            hourlyLaborRate = 85.0,
            materialMarkupPct = 20.0,
            laborMarkupPct = 15.0,
            taxRatePct = 8.0,
            taxMaterialsOnly = true
        )
        val priceBook = listOf(
            com.example.data.PriceBookItemEntity(
                lowes_item_number = "00142891",
                itemName = "5/4x6x12 PT Deck Board",
                category = "Decking",
                unit = "board",
                unitCost = 14.0,
                defaultLaborHrs = 0.25
            )
        )
        val snapshot = com.example.data.ApprovedScopeSnapshot.captureFromEntities(
            estimate = estimate,
            lineItems = lines,
            settings = settings,
            priceBook = priceBook,
            lockedByUid = "uid_alice",
            lockedByName = "Alice Admin",
            lockedAtMs = 1_750_000_000_000L
        )
        assertEquals(1, snapshot.items.size)
        assertEquals(8.0, snapshot.quotedLaborHours, 0.001)
        assertEquals("00142891", snapshot.items.first().lowesItemNumber)
        assertTrue(snapshot.quotedMaterialCost > 0.0)
        assertTrue(snapshot.quotedTotal > snapshot.quotedMaterialCost)

        val fromJson = com.example.data.ApprovedScopeSnapshot.fromJson(snapshot.toJson())
        assertEquals(snapshot, fromJson)

        val fromMap = com.example.data.ApprovedScopeSnapshot.fromFirestoreMap(snapshot.toFirestoreMap())
        assertEquals(snapshot.projectTitle, fromMap?.projectTitle)
        assertEquals(snapshot.quotedTotal, fromMap?.quotedTotal ?: 0.0, 0.01)
        assertEquals(snapshot.quotedLaborHours, fromMap?.quotedLaborHours ?: 0.0, 0.01)
        assertEquals(1, fromMap?.items?.size)
        assertEquals("00142891", fromMap?.items?.first()?.lowesItemNumber)
    }

    @Test
    fun `rates markups tax collapsed summary reflects live rates, emergency multiplier, and tax mode`() {
        val standardSettings = GlobalSettings(
            hourlyLaborRate = 65.0,
            emergencyRateMultiplier = 1.0,
            materialMarkupPct = 20.0,
            laborMarkupPct = 10.0,
            taxRatePct = 6.0,
            taxMaterialsOnly = true
        )
        val standardSummary = com.example.ui.formatRatesMarkupsTaxSummary(
            settings = standardSettings,
            effectiveHourlyRate = 65.0
        )
        assertEquals("$65/hr • Mat +20% • Lab +10% • Mat Tax 6%", standardSummary)

        val emergencyAllTaxSettings = standardSettings.copy(
            emergencyRateMultiplier = 1.5,
            taxMaterialsOnly = false
        )
        val emergencySummary = com.example.ui.formatRatesMarkupsTaxSummary(
            settings = emergencyAllTaxSettings,
            effectiveHourlyRate = 97.5
        )
        assertEquals("$97.5/hr (1.5x) • Mat +20% • Lab +10% • Tax 6%", emergencySummary)
    }

    @Test
    fun calculate_treatsNaNAndInfiniteHoursAndCostsAsZero() {
        val items = listOf(
            EstimateLineItemEntity(
                id = 1, estimateId = 1, category = "Demo", itemName = "Bad hours",
                qty = 1.0, unit = "ea", wastePct = 0.0,
                unitMaterialCost = Double.NaN, laborHours = Double.NaN
            ),
            EstimateLineItemEntity(
                id = 2, estimateId = 1, category = "Demo", itemName = "Good hours",
                qty = 1.0, unit = "ea", wastePct = 0.0,
                unitMaterialCost = 10.0, laborHours = Double.POSITIVE_INFINITY
            )
        )
        val calc = EstimateCalculator.calculate(items, GlobalSettings(hourlyLaborRate = 50.0))
        assertEquals(0.0, calc.totalLaborHours, 0.0)
        assertEquals(0.0, calc.categoryGroups.single().totalLaborHours, 0.0)
        assertEquals(BigDecimal("10.00"), calc.materialSubtotal)
        assertEquals(1, calc.unpricedCount)
    }

    @Test
    fun clientLaborAndMaterial_addUpExactlyToEachLineAndToSubtotal() {
        val items = listOf(
            EstimateLineItemEntity(id = 1, estimateId = 1, category = "Framing", itemName = "Studs",
                qty = 13.0, unit = "board", wastePct = 10.0, unitMaterialCost = 3.37, laborHours = 2.33),
            EstimateLineItemEntity(id = 2, estimateId = 1, category = "Framing", itemName = "Labor only",
                qty = 1.0, unit = "ea", wastePct = 0.0, unitMaterialCost = 0.0, laborHours = 1.17),
            EstimateLineItemEntity(id = 3, estimateId = 1, category = "Paint", itemName = "Primer",
                qty = 3.0, unit = "gal", wastePct = 0.0, unitMaterialCost = 21.99, laborHours = 0.0)
        )
        val settings = GlobalSettings(
            hourlyLaborRate = 67.5,
            materialMarkupPct = 17.5,
            laborMarkupPct = 12.5,
            taxRatePct = 6.0
        )
        val calc = EstimateCalculator.calculate(items, settings)

        calc.lines.forEach { line ->
            assertEquals(line.clientLineTotal, line.clientMaterialTotal.add(line.clientLaborTotal))
            assertTrue(line.clientMaterialTotal.signum() >= 0)
            assertTrue(line.clientLaborTotal.signum() >= 0)
        }
        val summed = calc.lines.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.clientLineTotal) }
        assertEquals(calc.subtotalBeforeTax, summed)
        assertEquals(calc.clientLaborTotal, calc.lines.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.clientLaborTotal) })

        // Primer has no labor, labor-only line has no materials
        assertEquals(0, calc.lines.first { it.item.id == 3L }.clientLaborTotal.signum())
        // 1.17 hrs x $67.50 = $78.98 cost, +12.5% markup = $88.85
        assertEquals(BigDecimal("88.85"), calc.lines.first { it.item.id == 2L }.clientLaborTotal)
    }
}
