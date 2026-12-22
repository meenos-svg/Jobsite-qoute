package com.example.domain

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import com.example.data.EstimateEntity
import com.example.data.GlobalSettings
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

data class PaymentScheduleMilestone(
    val title: String,
    val detail: String,
    val percentLabel: String,
    val amount: BigDecimal
)

object ProposalExporter {

    private const val PAGE_WIDTH = 612 // 8.5 in at 72 dpi
    private const val PAGE_HEIGHT = 792 // 11 in at 72 dpi
    private const val MARGIN = 40f
    private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN * 2)

    // Itemized scope table columns; item title wraps before the ITEM # column
    private const val ITEM_TITLE_WIDTH = 235f
    private const val COL_ITEM_NUMBER_LEFT = MARGIN + 252f
    private const val ITEM_NUMBER_WIDTH = 95f
    private const val COL_QTY_RIGHT = MARGIN + 430f

    // Cost by section table columns (right edges); section name is cut to fit before MATERIALS
    private const val SECTION_NAME_WIDTH = 210f
    private const val COL_SECTION_MATERIALS_RIGHT = MARGIN + 310f
    private const val COL_SECTION_LABOR_RIGHT = MARGIN + 415f

    const val STANDARD_PAYMENT_TERMS =
        "Proposal valid for 14 days. Work begins upon signed acceptance and initial deposit. Any scope additions or unforeseen site conditions will be documented in a written Change Order prior to execution."

    /**
     * Computes a clean 50% / 25% / 25% contractor payment schedule that reconciles
     * to the exact penny of [contractTotal].
     */
    fun buildPaymentSchedule(contractTotal: BigDecimal): List<PaymentScheduleMilestone> {
        val safeTotal = contractTotal.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        val deposit = safeTotal.multiply(BigDecimal("0.50")).setScale(2, RoundingMode.HALF_UP)
        val progress = safeTotal.multiply(BigDecimal("0.25")).setScale(2, RoundingMode.HALF_UP)
        val finalBalance = safeTotal.subtract(deposit).subtract(progress)
            .max(BigDecimal.ZERO)
            .setScale(2, RoundingMode.HALF_UP)

        return listOf(
            PaymentScheduleMilestone(
                title = "Initial Deposit",
                detail = "Due upon proposal acceptance to schedule work & order materials",
                percentLabel = "50%",
                amount = deposit
            ),
            PaymentScheduleMilestone(
                title = "Progress Draw",
                detail = "Due at material delivery / project midpoint",
                percentLabel = "25%",
                amount = progress
            ),
            PaymentScheduleMilestone(
                title = "Final Balance",
                detail = "Due upon substantial completion & final walkthrough",
                percentLabel = "25%",
                amount = finalBalance
            )
        )
    }

    fun printProposalPdf(
        context: Context,
        estimate: EstimateEntity,
        calculation: EstimateCalculation,
        settings: GlobalSettings,
        groupedView: Boolean,
        changeOrdersSummary: JobChangeOrdersSummary? = null,
        contact: ProposalContact = ProposalContact()
    ) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val safeTitle = sanitizeFileName(estimate)
        val modeSuffix = if (groupedView) "Summary" else "Itemized"

        val adapter = ProposalPrintAdapter(
            estimate = estimate,
            calculation = calculation,
            settings = settings,
            groupedView = groupedView,
            documentName = "${safeTitle}_${modeSuffix}.pdf",
            changeOrdersSummary = changeOrdersSummary,
            contact = contact
        )
        printManager.print("JobSite Quote - $safeTitle", adapter, PrintAttributes.Builder().build())
    }

    /**
     * Renders a clean client-facing PDF into app cache and opens the Android system Share sheet
     * so contractors can text, email, or send the quote cleanly with zero internal controls or margins.
     */
    fun shareProposalPdf(
        context: Context,
        estimate: EstimateEntity,
        calculation: EstimateCalculation,
        settings: GlobalSettings,
        groupedView: Boolean,
        changeOrdersSummary: JobChangeOrdersSummary? = null,
        contact: ProposalContact = ProposalContact()
    ): Result<Unit> = runCatching {
        val shareDir = File(context.cacheDir, "shared_proposals").apply { mkdirs() }
        val safeTitle = sanitizeFileName(estimate)
        val modeSuffix = if (groupedView) "Summary" else "Itemized"
        val pdfFile = File(shareDir, "${safeTitle}_${modeSuffix}_Proposal.pdf")

        val document = renderPdfDocument(
            estimate = estimate,
            calculation = calculation,
            settings = settings,
            groupedView = groupedView,
            changeOrdersSummary = changeOrdersSummary,
            contact = contact
        )
        try {
            FileOutputStream(pdfFile).use { out ->
                document.writeTo(out)
            }
        } finally {
            document.close()
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )
        val projectLabel = estimate.projectTitle.ifBlank { "Construction Proposal" }
        val companyLabel = settings.contractorCompany.ifBlank { "JobSite Quote" }
        val hasApprovedCos = changeOrdersSummary?.hasApprovedChangeOrders == true
        val activeTotal = if (hasApprovedCos) {
            changeOrdersSummary.revisedContractTotal
        } else {
            calculation.grandTotal
        }
        val shareText = buildString {
            append("Please find attached the proposal for $projectLabel from $companyLabel.")
            append("\nTotal: ${EstimateCalculator.formatCurrency(activeTotal)}")
        }

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Proposal: $projectLabel — $companyLabel")
            putExtra(Intent.EXTRA_TEXT, shareText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "Share Client Proposal PDF").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    /**
     * Generates a strictly client-safe CSV export matching the active Proposal View Mode:
     * - `groupedView == true` ("Summary Total"): grouped category subtotals, payment schedule, and grand total
     *   (hides individual line items, unit prices, quantities, labor hours, hourly rates, and markups).
     * - `groupedView == false` ("Itemized Scope"): cost by section (labor is one lump per section), then item names,
     *   store item numbers, quantities, units, material prices, and approved change orders
     *   (strictly hides hourly labor rates and markup/profit percentages).
     */
    fun buildCsv(
        estimate: EstimateEntity,
        calculation: EstimateCalculation,
        settings: GlobalSettings,
        groupedView: Boolean = false,
        changeOrdersSummary: JobChangeOrdersSummary? = null
    ): String {
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val sb = StringBuilder()
        val modeLabel = if (groupedView) "Summary Total" else "Itemized Scope"
        sb.appendLine("JobSite Quote Client Proposal ($modeLabel)")
        sb.appendLine("Contractor,${csvEscape(settings.contractorCompany)},Licenses,${csvEscape(settings.cleanLicenses.joinToString(" | "))}")
        sb.appendLine("Phone,${csvEscape(settings.contractorPhone)},Email,${csvEscape(settings.contractorEmail)}")
        if (settings.formattedAddress.isNotBlank() || settings.contractorWebsite.isNotBlank()) {
            sb.appendLine("Business Address,${csvEscape(settings.formattedAddress)},Website,${csvEscape(settings.contractorWebsite)}")
        }
        val logoDataUri = buildLogoDataUriForCsv(settings.contractorLogoPath)
            ?: settings.contractorLogoDataUrl.trim().takeIf { it.startsWith("data:image/") }
        if (logoDataUri != null) {
            val embedLabel = if (logoDataUri.startsWith("data:image/png")) {
                "Embedded (Base64 PNG)"
            } else {
                "Embedded (Base64 Image)"
            }
            sb.appendLine("Company Logo,$embedLabel,Logo Data URI,${csvEscape(logoDataUri)}")
        }
        sb.appendLine("Client,${csvEscape(estimate.clientName)},Job Address,${csvEscape(estimate.jobAddress)}")
        sb.appendLine("Project Title,${csvEscape(estimate.projectTitle)},Proposal Date,$dateStr")
        sb.appendLine("Project Description,${csvEscape(estimate.scopeNotes)}")
        if (estimate.proposalScopeNarrative.isNotBlank()) {
            sb.appendLine("Detailed Scope of Work,${csvEscape(ScopeFreshness.forDisplay(estimate.proposalScopeNarrative, calculation.totalLaborHours))}")
        }
        sb.appendLine()

        val showSummaryTotal = groupedView || (calculation.lines.isNotEmpty() && calculation.visibleLineCount == 0)
        if (showSummaryTotal) {
            sb.appendLine("Category,Scope Summary,Category Subtotal (USD)")
            if (calculation.categoryGroups.size <= 1) {
                val label = calculation.categoryGroups.firstOrNull()?.category ?: "Complete Project Scope"
                sb.appendLine(
                    listOf(
                        csvEscape(label),
                        csvEscape("Lump-Sum Project Scope"),
                        calculation.subtotalBeforeTax.toPlainString()
                    ).joinToString(",")
                )
            } else {
                calculation.categoryGroups.forEach { group ->
                    sb.appendLine(
                        listOf(
                            csvEscape(group.category),
                            csvEscape("${group.category} (Scope Package)"),
                            group.clientGroupTotal.toPlainString()
                        ).joinToString(",")
                    )
                }
            }
        } else {
            sb.appendLine("Cost by Section,Materials (USD),Labor Hours,Labor (USD),Section Total (USD)")
            calculation.categoryGroups.forEach { g ->
                sb.appendLine(
                    listOf(
                        csvEscape(g.category),
                        g.clientMaterialTotal.toPlainString(),
                        EstimateCalculator.formatDecimal(g.totalLaborHours),
                        g.clientLaborTotal.toPlainString(),
                        g.clientGroupTotal.toPlainString()
                    ).joinToString(",")
                )
            }
            sb.appendLine(
                listOf(
                    "Subtotal before tax",
                    calculation.subtotalBeforeTax.subtract(calculation.clientLaborTotal).toPlainString(),
                    EstimateCalculator.formatDecimal(calculation.totalLaborHours),
                    calculation.clientLaborTotal.toPlainString(),
                    calculation.subtotalBeforeTax.toPlainString()
                ).joinToString(",")
            )
            sb.appendLine()
            sb.appendLine("Section,Item Name,Item #,Quantity,Unit,Materials (USD),Notes")
            calculation.clientSections.forEach { section ->
                section.visibleLines.forEach { line ->
                    val i = line.item
                    sb.appendLine(
                        listOf(
                            csvEscape(section.group.category),
                            csvEscape(i.itemName),
                            csvEscape(i.clientItemNumber.orEmpty()),
                            line.billedQty.toString(),
                            csvEscape(i.unit),
                            line.clientMaterialTotal.toPlainString(),
                            csvEscape(if (i.needsVerification) ClientNotes.forClient(i.verificationNote, "Subject to site verification") else "")
                        ).joinToString(",")
                    )
                }
                if (section.hiddenCount > 0) {
                    sb.appendLine(
                        listOf(
                            csvEscape(section.group.category),
                            csvEscape("${section.group.category} (Grouped Scope)"),
                            "",
                            "1",
                            "package",
                            section.hiddenMaterialTotal.toPlainString(),
                            csvEscape("Grouped scope package")
                        ).joinToString(",")
                    )
                }
            }
        }

        val hasApprovedCos = changeOrdersSummary?.hasApprovedChangeOrders == true
        if (hasApprovedCos) {
            sb.appendLine()
            sb.appendLine("Approved Change Orders")
            if (showSummaryTotal) {
                sb.appendLine("CO #,Title,Reason Note,CO Total (USD)")
                changeOrdersSummary.approvedChangeOrders.forEach { coCalc ->
                    sb.appendLine(
                        listOf(
                            csvEscape(coCalc.changeOrder.coNumber),
                            csvEscape(coCalc.changeOrder.title),
                            csvEscape(coCalc.changeOrder.reasonNote),
                            coCalc.grandTotal.toPlainString()
                        ).joinToString(",")
                    )
                }
            } else {
                sb.appendLine("CO #,Title,Reason Note,Itemized Scope Additions,CO Total (USD)")
                changeOrdersSummary.approvedChangeOrders.forEach { coCalc ->
                    val itemizedSummary = coCalc.calculation.lines.joinToString("; ") { calcLine ->
                        "${calcLine.item.itemName} (${calcLine.billedQty} ${calcLine.item.unit})"
                    }
                    sb.appendLine(
                        listOf(
                            csvEscape(coCalc.changeOrder.coNumber),
                            csvEscape(coCalc.changeOrder.title),
                            csvEscape(coCalc.changeOrder.reasonNote),
                            csvEscape(itemizedSummary),
                            coCalc.grandTotal.toPlainString()
                        ).joinToString(",")
                    )
                }
            }
        }

        val activeGrandTotal = if (hasApprovedCos) {
            changeOrdersSummary.revisedContractTotal
        } else {
            calculation.grandTotal
        }

        sb.appendLine()
        sb.appendLine("Summary,Notes,Amount (USD)")
        sb.appendLine("Project Subtotal,,${calculation.subtotalBeforeTax.toPlainString()}")
        val taxLabel = if (settings.taxMaterialsOnly) "Sales Tax (Materials)" else "Estimated Tax"
        sb.appendLine("$taxLabel,${EstimateCalculator.formatDecimal(settings.taxRatePct)}%,${calculation.taxAmount.toPlainString()}")
        if (hasApprovedCos) {
            sb.appendLine("Original Bid,,${calculation.grandTotal.toPlainString()}")
            sb.appendLine("Approved Change Orders (${changeOrdersSummary.approvedCount}),,${changeOrdersSummary.approvedGrandTotalDelta.toPlainString()}")
            sb.appendLine("REVISED CONTRACT TOTAL,,${changeOrdersSummary.revisedContractTotal.toPlainString()}")
        } else {
            sb.appendLine("GRAND TOTAL,,${calculation.grandTotal.toPlainString()}")
        }

        sb.appendLine()
        sb.appendLine("Payment Schedule & Terms")
        sb.appendLine("Milestone,Share,Schedule Details,Amount (USD)")
        buildPaymentSchedule(activeGrandTotal).forEach { milestone ->
            sb.appendLine(
                listOf(
                    csvEscape(milestone.title),
                    milestone.percentLabel,
                    csvEscape(milestone.detail),
                    milestone.amount.toPlainString()
                ).joinToString(",")
            )
        }
        sb.appendLine("Terms,${csvEscape(STANDARD_PAYMENT_TERMS)}")

        if (calculation.verificationItems.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("Site Verification & Exclusions")
            sb.appendLine("Category,Scope Item,Verification Note")
            calculation.verificationItems.forEach { item ->
                val displayName = if (showSummaryTotal || item.hiddenInClientProposal) {
                    "${item.category} (Grouped Scope)"
                } else {
                    item.itemName
                }
                sb.appendLine("${csvEscape(item.category)},${csvEscape(displayName)},${csvEscape(ClientNotes.forClient(item.verificationNote, "Requires on-site field confirmation."))}")
            }
        }
        return sb.toString()
    }

    private fun sanitizeFileName(estimate: EstimateEntity): String =
        estimate.projectTitle.ifBlank { "JobSite_Quote_${estimate.id}" }
            .replace(Regex("[^A-Za-z0-9_\\- ]"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .ifBlank { "JobSite_Quote" }

    private fun csvEscape(value: String): String {
        val clean = value.replace("\r\n", " ").replace("\n", " ")
        return if (clean.contains(",") || clean.contains("\"")) {
            "\"${clean.replace("\"", "\"\"")}\""
        } else {
            clean
        }
    }

    /**
     * Renders a clean, mobile-friendly client PDF with strictly zero internal admin controls,
     * zero edit buttons, zero labor hours / hourly labor rates, and zero markup / profit percentages.
     */
    internal fun renderPdfDocument(
        estimate: EstimateEntity,
        calculation: EstimateCalculation,
        settings: GlobalSettings,
        groupedView: Boolean,
        changeOrdersSummary: JobChangeOrdersSummary? = null,
        contact: ProposalContact = ProposalContact()
    ): PdfDocument {
        val doc = PdfDocument()
        val dateStr = SimpleDateFormat("MMM dd, yyyy", Locale.US).format(Date())

        val slatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B") }
        val amberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D97706") }
        val lightGrayBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F1F5F9") }
        val softCardBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F8FAFC") }
        val amberBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FEF3C7") }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.8f
        }

        val whiteHeader = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val whiteSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E2E8F0")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val sectionTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 9.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val boldBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 9.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 9f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textAlign = Paint.Align.RIGHT
        }
        val monoBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }

        var pageNum = 1
        var currentPage = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = currentPage.canvas
        var y = 0f

        fun startNewPage() {
            drawPageFooter(canvas, pageNum, settings, mutedPaint, linePaint)
            doc.finishPage(currentPage)
            pageNum += 1
            currentPage = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            canvas = currentPage.canvas
            y = MARGIN
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > PAGE_HEIGHT - 56f) {
                startNewPage()
            }
        }

        // Contractor Banner Header
        val logoBitmap = loadLogoBitmap(settings.contractorLogoPath, settings.contractorLogoDataUrl)
        val hasLogo = logoBitmap != null
        val logoBoxSize = 56f
        val textStartX = if (hasLogo) MARGIN + logoBoxSize + 12f else MARGIN
        val headerWrapWidth = if (hasLogo) 275f else 340f

        val company = settings.contractorCompany.ifBlank { "JobSite Quote Proposal" }
        val contactLine = listOf(
            settings.contractorPhone,
            settings.contractorEmail,
            settings.contractorWebsite
        ).filter { it.isNotBlank() }.joinToString("  •  ")
        val contactLines = if (contactLine.isNotBlank()) {
            wrapText(contactLine, whiteSub, headerWrapWidth)
        } else {
            emptyList()
        }
        val addressLines = if (settings.formattedAddress.isNotBlank()) {
            wrapText(settings.formattedAddress, whiteSub, headerWrapWidth)
        } else {
            emptyList()
        }
        val licenseLines = if (settings.formattedLicenses.isNotBlank()) {
            wrapText(settings.formattedLicenses, whiteSub, headerWrapWidth)
        } else {
            emptyList()
        }
        val detailLineCount = contactLines.size + addressLines.size + licenseLines.size
        val computedBannerHeight = 36f + (detailLineCount * 12f) + 28f
        val bannerHeight = maxOf(90f, computedBannerHeight)

        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), bannerHeight, slatePaint)
        canvas.drawRect(0f, bannerHeight, PAGE_WIDTH.toFloat(), bannerHeight + 4f, amberPaint)

        if (logoBitmap != null) {
            val logoTop = (bannerHeight - logoBoxSize) / 2f
            val badgeRect = RectF(MARGIN, logoTop, MARGIN + logoBoxSize, logoTop + logoBoxSize)
            val whiteBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            canvas.drawRoundRect(badgeRect, 6f, 6f, whiteBadgePaint)

            val pad = 4f
            val availW = logoBoxSize - (pad * 2f)
            val availH = logoBoxSize - (pad * 2f)
            val bmpW = logoBitmap.width.coerceAtLeast(1).toFloat()
            val bmpH = logoBitmap.height.coerceAtLeast(1).toFloat()
            val scale = min(availW / bmpW, availH / bmpH)
            val drawW = bmpW * scale
            val drawH = bmpH * scale
            val drawLeft = MARGIN + (logoBoxSize - drawW) / 2f
            val drawTop = logoTop + (logoBoxSize - drawH) / 2f
            val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(
                logoBitmap,
                Rect(0, 0, logoBitmap.width, logoBitmap.height),
                RectF(drawLeft, drawTop, drawLeft + drawW, drawTop + drawH),
                bitmapPaint
            )
            logoBitmap.recycle()
        }

        canvas.drawText(company, textStartX, 30f, whiteHeader)
        var headerTextY = 45f
        contactLines.forEach { line ->
            canvas.drawText(line, textStartX, headerTextY, whiteSub)
            headerTextY += 12f
        }
        addressLines.forEach { line ->
            canvas.drawText(line, textStartX, headerTextY, whiteSub)
            headerTextY += 12f
        }
        licenseLines.forEach { licLine ->
            canvas.drawText(licLine, textStartX, headerTextY, whiteSub)
            headerTextY += 12f
        }
        canvas.drawText(
            "PROPOSAL #JSQ-${estimate.id.toString().padStart(4, '0')}  •  $dateStr",
            textStartX,
            maxOf(headerTextY + 4f, bannerHeight - 12f),
            whiteSub
        )

        val hasApprovedCos = changeOrdersSummary?.hasApprovedChangeOrders == true
        val bannerTotal = if (hasApprovedCos) {
            changeOrdersSummary.revisedContractTotal
        } else {
            calculation.grandTotal
        }
        val totalRightPaint = Paint(whiteHeader).apply {
            textAlign = Paint.Align.RIGHT
            textSize = 16f
            color = Color.parseColor("#FDE68A")
        }
        canvas.drawText(EstimateCalculator.formatCurrency(bannerTotal), PAGE_WIDTH - MARGIN, 44f, totalRightPaint)
        val grandLabelRight = Paint(whiteSub).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawText(
            if (hasApprovedCos) "REVISED CONTRACT TOTAL" else "PROPOSAL TOTAL",
            PAGE_WIDTH - MARGIN,
            60f,
            grandLabelRight
        )

        y = bannerHeight + 24f

        // Project Summary Card
        val summaryTop = y
        val summarySubtitle = if (estimate.proposalScopeNarrative.isNotBlank()) {
            "Prepared in accordance with the Scope of Work and payment schedule detailed below."
        } else {
            estimate.scopeNotes.ifBlank { "Complete residential construction scope per proposal schedule below." }
        }
        val wrappedNotes = wrapText(summarySubtitle, bodyPaint, CONTENT_WIDTH - 24f).take(5)
        val summaryHeight = 76f + (wrappedNotes.size * 12f)
        canvas.drawRoundRect(RectF(MARGIN, summaryTop, PAGE_WIDTH - MARGIN, summaryTop + summaryHeight), 6f, 6f, lightGrayBg)
        canvas.drawText("PROJECT SUMMARY", MARGIN + 12f, summaryTop + 16f, sectionTitle)
        canvas.drawText("Project: ${estimate.projectTitle.ifBlank { "Remodeling Proposal" }}", MARGIN + 12f, summaryTop + 32f, boldBodyPaint)
        canvas.drawText("Client: ${ProposalContact.orBlank(contact.name.ifBlank { estimate.clientName })}", MARGIN + 12f, summaryTop + 46f, bodyPaint)
        canvas.drawText("Job Address: ${ProposalContact.orBlank(contact.address.ifBlank { estimate.jobAddress })}", PAGE_WIDTH / 2f, summaryTop + 46f, bodyPaint)
        canvas.drawText("Phone: ${ProposalContact.orBlank(contact.phone)}", MARGIN + 12f, summaryTop + 60f, bodyPaint)
        canvas.drawText("Email: ${ProposalContact.orBlank(contact.email)}", PAGE_WIDTH / 2f, summaryTop + 60f, bodyPaint)
        var noteY = summaryTop + 76f
        wrappedNotes.forEach { line ->
            canvas.drawText(line, MARGIN + 12f, noteY, mutedPaint)
            noteY += 12f
        }
        y = summaryTop + summaryHeight + 18f

        val showSummaryTotal = groupedView || (calculation.lines.isNotEmpty() && calculation.visibleLineCount == 0)

        // Cost by section, up top with the summary (Summary Total mode lists the same totals in its own table below)
        if (!showSummaryTotal && calculation.lines.isNotEmpty()) {
            val right = PAGE_WIDTH - MARGIN - 8f
            fun drawSectionCost(name: String, materials: BigDecimal, labor: BigDecimal, total: BigDecimal, money: Paint) {
                ensureSpace(20f)
                canvas.drawText(ellipsize(name, boldBodyPaint, SECTION_NAME_WIDTH), MARGIN + 8f, y + 11f, boldBodyPaint)
                canvas.drawText(EstimateCalculator.formatCurrency(materials), COL_SECTION_MATERIALS_RIGHT, y + 11f, money)
                canvas.drawText(EstimateCalculator.formatCurrency(labor), COL_SECTION_LABOR_RIGHT, y + 11f, money)
                canvas.drawText(EstimateCalculator.formatCurrency(total), right, y + 11f, monoBoldPaint)
                y += 16f
                canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
                y += 3f
            }
            ensureSpace(70f)
            canvas.drawText("COST BY SECTION", MARGIN, y, sectionTitle)
            y += 8f
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 18f, slatePaint)
            val th = Paint(whiteSub).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
            val thEnd = Paint(th).apply { textAlign = Paint.Align.RIGHT }
            canvas.drawText("SECTION", MARGIN + 8f, y + 12.5f, th)
            canvas.drawText("MATERIALS", COL_SECTION_MATERIALS_RIGHT, y + 12.5f, thEnd)
            canvas.drawText("LABOR", COL_SECTION_LABOR_RIGHT, y + 12.5f, thEnd)
            canvas.drawText("TOTAL", right, y + 12.5f, thEnd)
            y += 21f
            calculation.categoryGroups.forEach { g ->
                drawSectionCost(g.category, g.clientMaterialTotal, g.clientLaborTotal, g.clientGroupTotal, monoPaint)
            }
            drawSectionCost(
                "Subtotal before tax",
                calculation.subtotalBeforeTax.subtract(calculation.clientLaborTotal),
                calculation.clientLaborTotal,
                calculation.subtotalBeforeTax,
                monoBoldPaint
            )
            y += 18f
        }

        // Detailed Scope of Work Narrative (if generated/authored)
        if (estimate.proposalScopeNarrative.isNotBlank()) {
            val scopeSectionHeaders = setOf(
                "PROJECT OVERVIEW",
                "PHASED SCOPE OF WORK",
                "SITE PROTECTION & CLEANUP",
                "ESTIMATED TIMELINE",
                "STANDARD ASSUMPTIONS & EXCLUSIONS"
            )
            ensureSpace(36f)
            canvas.drawText("SCOPE OF WORK", MARGIN, y, sectionTitle)
            y += 6f
            canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, amberPaint)
            y += 14f

            ScopeFreshness.forDisplay(estimate.proposalScopeNarrative, calculation.totalLaborHours).lines().forEach { rawLine ->
                val trimmed = rawLine.trim()
                when {
                    trimmed.isEmpty() -> y += 5f
                    trimmed in scopeSectionHeaders -> {
                        ensureSpace(18f)
                        y += 4f
                        canvas.drawText(trimmed, MARGIN, y, boldBodyPaint)
                        y += 13f
                    }
                    trimmed.startsWith("Phase ", ignoreCase = true) -> {
                        ensureSpace(16f)
                        y += 3f
                        canvas.drawText(trimmed, MARGIN + 4f, y, boldBodyPaint)
                        y += 12f
                    }
                    trimmed.startsWith("•") || trimmed.startsWith("-") -> {
                        val wrapped = wrapText(trimmed, bodyPaint, CONTENT_WIDTH - 14f)
                        wrapped.forEach { wLine ->
                            ensureSpace(13f)
                            canvas.drawText(wLine, MARGIN + 10f, y, bodyPaint)
                            y += 11.5f
                        }
                    }
                    else -> {
                        val wrapped = wrapText(trimmed, mutedPaint, CONTENT_WIDTH - 6f)
                        wrapped.forEach { wLine ->
                            ensureSpace(13f)
                            canvas.drawText(wLine, MARGIN + 4f, y, mutedPaint)
                            y += 11.5f
                        }
                    }
                }
            }
            y += 14f
        }

        // Scope Table — Strictly Client-Safe ("Summary Total" vs. "Itemized Scope")
        fun drawTableHeader() {
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 20f, slatePaint)
            val thPaint = Paint(whiteSub).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
            val thRight = Paint(thPaint).apply { textAlign = Paint.Align.RIGHT }
            if (showSummaryTotal) {
                canvas.drawText("SCOPE CATEGORY", MARGIN + 8f, y + 13.5f, thPaint)
                canvas.drawText("SUBTOTAL", PAGE_WIDTH - MARGIN - 8f, y + 13.5f, thRight)
            } else {
                canvas.drawText("SCOPE ITEM", MARGIN + 8f, y + 13.5f, thPaint)
                canvas.drawText("ITEM #", COL_ITEM_NUMBER_LEFT, y + 13.5f, thPaint)
                canvas.drawText("QTY", COL_QTY_RIGHT, y + 13.5f, thRight)
                canvas.drawText("PRICE", PAGE_WIDTH - MARGIN - 8f, y + 13.5f, thRight)
            }
            y += 24f
        }

        val scopeTableTitle = if (showSummaryTotal) {
            "PROJECT INVESTMENT SUMMARY"
        } else {
            "ITEMIZED SCOPE OF WORK"
        }
        ensureSpace(50f)
        canvas.drawText(scopeTableTitle, MARGIN, y, sectionTitle)
        y += 10f
        drawTableHeader()

        if (showSummaryTotal) {
            if (calculation.categoryGroups.size <= 1) {
                ensureSpace(24f)
                val lumpLabel = calculation.categoryGroups.firstOrNull()?.category?.let {
                    "$it — Complete Project Scope"
                } ?: "Complete Project Scope (Lump Sum)"
                canvas.drawText(lumpLabel, MARGIN + 8f, y + 12f, boldBodyPaint)
                canvas.drawText(
                    EstimateCalculator.formatCurrency(calculation.subtotalBeforeTax),
                    PAGE_WIDTH - MARGIN - 8f,
                    y + 12f,
                    monoBoldPaint
                )
                y += 20f
                canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
                y += 4f
            } else {
                calculation.categoryGroups.forEach { group ->
                    ensureSpace(22f)
                    canvas.drawText(group.category, MARGIN + 8f, y + 11f, boldBodyPaint)
                    canvas.drawText(
                        EstimateCalculator.formatCurrency(group.clientGroupTotal),
                        PAGE_WIDTH - MARGIN - 8f,
                        y + 11f,
                        monoBoldPaint
                    )
                    y += 18f
                    canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
                    y += 4f
                }
            }
        } else {
            val right = PAGE_WIDTH - MARGIN - 8f
            fun rule() {
                canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
                y += 4f
            }
            calculation.clientSections.forEach { section ->
                val group = section.group
                // Section header with its total; kept on the same page as the first item under it
                ensureSpace(64f)
                canvas.drawRect(MARGIN, y - 4f, PAGE_WIDTH - MARGIN, y + 16f, lightGrayBg)
                canvas.drawText(ellipsize(group.category, sectionTitle, 360f), MARGIN + 8f, y + 10f, sectionTitle)
                canvas.drawText(EstimateCalculator.formatCurrency(group.clientGroupTotal), right, y + 10f, monoBoldPaint)
                y += 20f

                section.visibleLines.forEach { line ->
                    val item = line.item
                    val titleLines = wrapText(item.itemName, bodyPaint, ITEM_TITLE_WIDTH).take(2)
                    val rowHeight = 5f + (titleLines.size + if (item.needsVerification) 1 else 0) * 11f
                    ensureSpace(rowHeight + 6f)

                    var textY = y + 9f
                    titleLines.forEach { t ->
                        canvas.drawText(t, MARGIN + 8f, textY, bodyPaint)
                        textY += 11f
                    }
                    if (item.needsVerification) {
                        canvas.drawText("Subject to Site Verification", MARGIN + 8f, textY, mutedPaint)
                    }
                    canvas.drawText(
                        ellipsize(item.clientItemNumber ?: "—", bodyPaint, ITEM_NUMBER_WIDTH),
                        COL_ITEM_NUMBER_LEFT, y + 9f, bodyPaint
                    )
                    canvas.drawText("${line.billedQty} ${item.unit}", COL_QTY_RIGHT, y + 9f, monoPaint)
                    canvas.drawText(clientMaterialText(line), right, y + 9f, monoPaint)
                    y += rowHeight
                    rule()
                }
                if (section.hiddenCount > 0) {
                    ensureSpace(22f)
                    canvas.drawText("${group.category} (Grouped Scope)", MARGIN + 8f, y + 9f, bodyPaint)
                    canvas.drawText("1 package", COL_QTY_RIGHT, y + 9f, monoPaint)
                    canvas.drawText(EstimateCalculator.formatCurrency(section.hiddenMaterialTotal), right, y + 9f, monoPaint)
                    y += 16f
                    rule()
                }
                if (section.hasLabor) {
                    ensureSpace(22f)
                    canvas.drawText("Labor for this section", MARGIN + 8f, y + 9f, boldBodyPaint)
                    canvas.drawText(
                        "${EstimateCalculator.formatDecimal(group.totalLaborHours)} hrs",
                        COL_QTY_RIGHT, y + 9f, monoPaint
                    )
                    canvas.drawText(EstimateCalculator.formatCurrency(group.clientLaborTotal), right, y + 9f, monoPaint)
                    y += 16f
                    rule()
                }
                y += 6f
            }
        }

        // Approved Change Orders Section (only Approved COs; zero labor hours or internal rates)
        if (hasApprovedCos) {
            y += 14f
            ensureSpace(46f)
            canvas.drawText("APPROVED CHANGE ORDERS", MARGIN, y, sectionTitle)
            y += 6f
            canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, amberPaint)
            y += 14f
            changeOrdersSummary.approvedChangeOrders.forEach { coCalc ->
                val co = coCalc.changeOrder
                val headerText = "${co.coNumber}: ${co.title.ifBlank { "Additional Scope" }}"
                val wrappedTitle = wrapText(headerText, boldBodyPaint, CONTENT_WIDTH - 110f).take(2)
                val reasonWrapped = if (co.reasonNote.isNotBlank()) {
                    wrapText(co.reasonNote, mutedPaint, CONTENT_WIDTH - 110f).take(2)
                } else emptyList()
                val coItemLines = if (!showSummaryTotal) {
                    coCalc.calculation.lines.map { line ->
                        "• ${line.item.itemName} — ${line.billedQty} ${line.item.unit}"
                    }
                } else {
                    emptyList()
                }
                val blockHeight = (wrappedTitle.size * 11f) +
                    (reasonWrapped.size * 10.5f) +
                    (coItemLines.size * 10.5f) + 10f
                ensureSpace(blockHeight + 6f)

                var rowY = y + 10f
                wrappedTitle.forEach { tLine ->
                    canvas.drawText(tLine, MARGIN + 6f, rowY, boldBodyPaint)
                    rowY += 11f
                }
                reasonWrapped.forEach { rLine ->
                    canvas.drawText(rLine, MARGIN + 6f, rowY, mutedPaint)
                    rowY += 10.5f
                }
                coItemLines.forEach { itemBullet ->
                    canvas.drawText(itemBullet, MARGIN + 14f, rowY, bodyPaint)
                    rowY += 10.5f
                }
                canvas.drawText(
                    "+${EstimateCalculator.formatCurrency(coCalc.grandTotal)}",
                    PAGE_WIDTH - MARGIN - 8f,
                    y + 11f,
                    monoBoldPaint
                )
                y += blockHeight
                canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
                y += 4f
            }
        }

        // Clean Client Totals Block (strictly NO material/labor split, NO labor hours, NO hourly rates, NO markup %)
        y += 12f
        ensureSpace(if (hasApprovedCos) 130f else 95f)
        val totalsLeft = PAGE_WIDTH - MARGIN - 250f
        fun drawTotalRow(label: String, value: String, bold: Boolean = false) {
            canvas.drawText(label, totalsLeft, y + 11f, if (bold) boldBodyPaint else bodyPaint)
            canvas.drawText(value, PAGE_WIDTH - MARGIN - 8f, y + 11f, if (bold) monoBoldPaint else monoPaint)
            y += 16f
        }
        drawTotalRow("Project Subtotal", EstimateCalculator.formatCurrency(calculation.subtotalBeforeTax))
        val pdfTaxLabel = if (settings.taxMaterialsOnly) {
            "Sales Tax (Materials • ${EstimateCalculator.formatDecimal(settings.taxRatePct)}%)"
        } else {
            "Estimated Tax (${EstimateCalculator.formatDecimal(settings.taxRatePct)}%)"
        }
        drawTotalRow(pdfTaxLabel, EstimateCalculator.formatCurrency(calculation.taxAmount))
        if (hasApprovedCos) {
            drawTotalRow("Original Bid", EstimateCalculator.formatCurrency(calculation.grandTotal), bold = true)
            drawTotalRow(
                "Approved Change Orders (${changeOrdersSummary.approvedCount})",
                "+${EstimateCalculator.formatCurrency(changeOrdersSummary.approvedGrandTotalDelta)}",
                bold = true
            )
        }
        y += 4f
        canvas.drawRoundRect(RectF(totalsLeft - 8f, y, PAGE_WIDTH - MARGIN, y + 26f), 4f, 4f, amberBg)
        canvas.drawText(if (hasApprovedCos) "REVISED TOTAL" else "GRAND TOTAL", totalsLeft, y + 17f, sectionTitle)
        val grandMoney = Paint(monoBoldPaint).apply { textSize = 12f; color = Color.parseColor("#78350F") }
        canvas.drawText(EstimateCalculator.formatCurrency(bannerTotal), PAGE_WIDTH - MARGIN - 8f, y + 17f, grandMoney)
        y += 40f

        // Payment Schedule & Terms Section
        val milestones = buildPaymentSchedule(bannerTotal)
        val termsLines = wrapText(STANDARD_PAYMENT_TERMS, mutedPaint, CONTENT_WIDTH - 24f)
        val paymentCardHeight = 28f + (milestones.size * 24f) + (termsLines.size * 11f) + 12f
        ensureSpace(paymentCardHeight + 12f)
        val payTop = y
        canvas.drawRoundRect(
            RectF(MARGIN, payTop, PAGE_WIDTH - MARGIN, payTop + paymentCardHeight),
            6f,
            6f,
            softCardBg
        )
        canvas.drawText("PAYMENT SCHEDULE & TERMS", MARGIN + 12f, payTop + 16f, sectionTitle)
        var payY = payTop + 32f
        milestones.forEach { milestone ->
            canvas.drawText("${milestone.title} (${milestone.percentLabel})", MARGIN + 12f, payY, boldBodyPaint)
            canvas.drawText(
                EstimateCalculator.formatCurrency(milestone.amount),
                PAGE_WIDTH - MARGIN - 12f,
                payY,
                monoBoldPaint
            )
            payY += 11f
            canvas.drawText(milestone.detail, MARGIN + 12f, payY, mutedPaint)
            payY += 13f
        }
        payY += 2f
        termsLines.forEach { tLine ->
            canvas.drawText(tLine, MARGIN + 12f, payY, mutedPaint)
            payY += 11f
        }
        y = payTop + paymentCardHeight + 16f

        // Site Verification & Exclusions Section
        if (calculation.verificationItems.isNotEmpty()) {
            ensureSpace(50f)
            canvas.drawText("SITE VERIFICATION & EXCLUSIONS", MARGIN, y, sectionTitle)
            y += 14f
            calculation.verificationItems.forEach { item ->
                val note = ClientNotes.forClient(item.verificationNote, "Final conditions subject to field verification prior to work.")
                val label = if (showSummaryTotal || item.hiddenInClientProposal) {
                    "${item.category} (Grouped Scope)"
                } else {
                    "${item.itemName} (${item.category})"
                }
                val bulletLines = wrapText("• $label: $note", bodyPaint, CONTENT_WIDTH - 12f)
                ensureSpace(bulletLines.size * 12f + 6f)
                bulletLines.forEach { bl ->
                    canvas.drawText(bl, MARGIN + 6f, y, bodyPaint)
                    y += 12f
                }
                y += 4f
            }
            y += 10f
        }

        // Client Acceptance & Signature Block
        ensureSpace(230f)
        canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
        y += 18f
        canvas.drawText("CLIENT ACCEPTANCE & AUTHORIZATION", MARGIN, y, sectionTitle)
        y += 14f
        val acceptanceCopy = wrapText(
            "Proposal valid for 14 days from date above. By signing below, the client approves the scope of work, total contract pricing, payment schedule, and any listed site verification items.",
            mutedPaint,
            CONTENT_WIDTH
        )
        acceptanceCopy.forEach { line ->
            canvas.drawText(line, MARGIN, y, mutedPaint)
            y += 11f
        }
        y += 28f

        val sigWidth = 220f
        canvas.drawLine(MARGIN, y, MARGIN + sigWidth, y, slatePaint)
        canvas.drawText("Client Signature", MARGIN, y + 12f, mutedPaint)

        val dateLineLeft = MARGIN + sigWidth + 32f
        canvas.drawLine(dateLineLeft, y, PAGE_WIDTH - MARGIN, y, slatePaint)
        canvas.drawText("Date", dateLineLeft, y + 12f, mutedPaint)

        y += 32f
        canvas.drawLine(MARGIN, y, MARGIN + sigWidth, y, slatePaint)
        canvas.drawText("Printed Name", MARGIN, y + 12f, mutedPaint)

        // Client contact spots: filled from the saved client, blank lines when missing
        y += 30f
        canvas.drawLine(MARGIN, y, MARGIN + sigWidth, y, slatePaint)
        if (contact.phone.isNotBlank()) canvas.drawText(contact.phone, MARGIN, y - 3f, bodyPaint)
        canvas.drawText("Client Phone", MARGIN, y + 12f, mutedPaint)
        canvas.drawLine(dateLineLeft, y, PAGE_WIDTH - MARGIN, y, slatePaint)
        if (contact.email.isNotBlank()) canvas.drawText(contact.email, dateLineLeft, y - 3f, bodyPaint)
        canvas.drawText("Client Email", dateLineLeft, y + 12f, mutedPaint)

        // Contractor signature
        y += 40f
        canvas.drawLine(MARGIN, y, MARGIN + sigWidth, y, slatePaint)
        canvas.drawText(
            "Contractor Signature${settings.contractorCompany.trim().takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: ""}",
            MARGIN,
            y + 12f,
            mutedPaint
        )
        canvas.drawLine(dateLineLeft, y, PAGE_WIDTH - MARGIN, y, slatePaint)
        canvas.drawText("Date", dateLineLeft, y + 12f, mutedPaint)

        y += 32f
        canvas.drawLine(MARGIN, y, MARGIN + sigWidth, y, slatePaint)
        canvas.drawText("Contractor Printed Name & Title", MARGIN, y + 12f, mutedPaint)

        drawPageFooter(canvas, pageNum, settings, mutedPaint, linePaint)
        doc.finishPage(currentPage)
        return doc
    }

    /** An item's materials price. A labor-only item points at the section's labor lump instead of showing $0.00. */
    internal fun clientMaterialText(line: CalculatedLineItem): String =
        if (line.clientMaterialTotal.signum() == 0 && line.item.laborHours > 0.0) "in labor"
        else EstimateCalculator.formatCurrency(line.clientMaterialTotal)

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var trimmed = text
        while (trimmed.isNotEmpty() && paint.measureText("$trimmed…") > maxWidth) trimmed = trimmed.dropLast(1)
        return "$trimmed…"
    }

    private fun drawPageFooter(
        canvas: Canvas,
        pageNum: Int,
        settings: GlobalSettings,
        mutedPaint: Paint,
        linePaint: Paint
    ) {
        val footerY = PAGE_HEIGHT - 28f
        canvas.drawLine(MARGIN, footerY - 12f, PAGE_WIDTH - MARGIN, footerY - 12f, linePaint)
        val footerText = listOf(
            settings.contractorCompany.ifBlank { "Client Proposal" },
            settings.contractorPhone.trim(),
            settings.formattedLicenses
        ).filter { it.isNotBlank() }.joinToString("  •  ")
        val maxFooterWidth = CONTENT_WIDTH - 58f
        canvas.drawText(ellipsize(footerText, mutedPaint, maxFooterWidth), MARGIN, footerY, mutedPaint)
        val rightMuted = Paint(mutedPaint).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawText("Page $pageNum", PAGE_WIDTH - MARGIN, footerY, rightMuted)
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (text.isBlank()) return emptyList()
        val words = text.replace("\n", " ").split(Regex("\\s+")).filter { it.isNotEmpty() }
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) lines.add(current.toString())
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }

    internal fun loadLogoBitmap(logoPath: String, logoDataUrl: String = ""): Bitmap? {
        if (logoPath.isNotBlank()) {
            val file = File(logoPath)
            if (file.exists() && file.isFile) {
                val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                if (decoded != null) return decoded
            }
        }
        val trimmedUrl = logoDataUrl.trim()
        if (trimmedUrl.startsWith("data:image/")) {
            val commaIndex = trimmedUrl.indexOf(',')
            if (commaIndex > 0) {
                val base64Payload = trimmedUrl.substring(commaIndex + 1)
                return runCatching {
                    val bytes = android.util.Base64.decode(base64Payload, android.util.Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }.getOrNull()
            }
        }
        return null
    }

    internal fun buildLogoDataUriForCsv(logoPath: String): String? {
        if (logoPath.isBlank()) return null
        val file = File(logoPath)
        if (!file.exists() || !file.isFile) return null

        // Downscale thumbnail when Android BitmapFactory is available; fall back to raw file bytes in JVM tests.
        val bytes: ByteArray = runCatching {
            val rawBmp = BitmapFactory.decodeFile(file.absolutePath)
            if (rawBmp != null) {
                val maxDim = 128
                val scale = min(
                    1f,
                    min(maxDim.toFloat() / rawBmp.width.coerceAtLeast(1), maxDim.toFloat() / rawBmp.height.coerceAtLeast(1))
                )
                val target = if (scale < 1f) {
                    Bitmap.createScaledBitmap(
                        rawBmp,
                        (rawBmp.width * scale).toInt().coerceAtLeast(1),
                        (rawBmp.height * scale).toInt().coerceAtLeast(1),
                        true
                    ).also { if (it != rawBmp) rawBmp.recycle() }
                } else {
                    rawBmp
                }
                val out = ByteArrayOutputStream()
                target.compress(Bitmap.CompressFormat.PNG, 90, out)
                target.recycle()
                out.toByteArray()
            } else {
                file.readBytes()
            }
        }.getOrElse {
            runCatching { file.readBytes() }.getOrNull() ?: return null
        }

        if (bytes.isEmpty()) return null
        return "data:image/png;base64,${encodeBase64(bytes)}"
    }

    private fun encodeBase64(data: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val hasB1 = i + 1 < data.size
            val hasB2 = i + 2 < data.size
            val b1 = if (hasB1) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) data[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(alphabet[(triple ushr 18) and 0x3F])
            sb.append(alphabet[(triple ushr 12) and 0x3F])
            sb.append(if (hasB1) alphabet[(triple ushr 6) and 0x3F] else '=')
            sb.append(if (hasB2) alphabet[triple and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    private class ProposalPrintAdapter(
        private val estimate: EstimateEntity,
        private val calculation: EstimateCalculation,
        private val settings: GlobalSettings,
        private val groupedView: Boolean,
        private val documentName: String,
        private val changeOrdersSummary: JobChangeOrdersSummary? = null,
        private val contact: ProposalContact = ProposalContact()
    ) : PrintDocumentAdapter() {

        private var pdfDocument: PdfDocument? = null

        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback,
            extras: Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback.onLayoutCancelled()
                return
            }
            pdfDocument?.close()
            pdfDocument = renderPdfDocument(estimate, calculation, settings, groupedView, changeOrdersSummary, contact)
            val info = PrintDocumentInfo.Builder(documentName)
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(pdfDocument?.pages?.size ?: 1)
                .build()
            callback.onLayoutFinished(info, true)
        }

        override fun onWrite(
            pages: Array<out PageRange>?,
            destination: ParcelFileDescriptor,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback
        ) {
            val doc = pdfDocument
            if (doc == null) {
                callback.onWriteFailed("PDF document could not be created.")
                return
            }
            try {
                FileOutputStream(destination.fileDescriptor).use { out ->
                    doc.writeTo(out)
                }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback.onWriteFailed(e.localizedMessage ?: "Failed writing PDF.")
            }
        }

        override fun onFinish() {
            pdfDocument?.close()
            pdfDocument = null
        }
    }
}
