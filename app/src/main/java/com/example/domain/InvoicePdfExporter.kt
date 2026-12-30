package com.example.domain

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.example.data.EstimateEntity
import com.example.data.GlobalSettings
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

/** Renders a Time & Materials invoice to a PDF and opens the share sheet. */
object InvoicePdfExporter {

    private const val PAGE_WIDTH = 612
    private const val PAGE_HEIGHT = 792
    private const val MARGIN = 40f
    private const val BOTTOM_LIMIT = PAGE_HEIGHT - 60f

    fun shareInvoicePdf(
        context: Context,
        estimate: EstimateEntity,
        settings: GlobalSettings,
        invoice: TmInvoice
    ): Result<Unit> = runCatching {
        val dir = File(context.cacheDir, "shared_proposals").apply { mkdirs() }
        val safeNumber = invoice.options.invoiceNumber.ifBlank { "Invoice" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(dir, "${safeNumber}_Invoice.pdf")
        val doc = render(estimate, settings, invoice)
        try {
            FileOutputStream(file).use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
        com.example.data.SentCopies.keep(context, estimate.id, "Invoice ${invoice.options.invoiceNumber}", file)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val company = settings.contractorCompany.ifBlank { "JobSite Quote" }
        val job = estimate.projectTitle.ifBlank { estimate.jobAddress.ifBlank { "your project" } }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Invoice ${invoice.options.invoiceNumber} — $company")
            putExtra(
                Intent.EXTRA_TEXT,
                "Please find attached invoice ${invoice.options.invoiceNumber} for $job.\n" +
                    "Balance due: ${EstimateCalculator.formatCurrency(invoice.balanceDue)}"
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, "Share invoice PDF").apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        )
    }

    private fun render(estimate: EstimateEntity, settings: GlobalSettings, inv: TmInvoice): PdfDocument {
        val slate = Color.parseColor("#1E293B")
        val amber = Color.parseColor("#D97706")
        val headerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = slate }
        val amberBar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = amber }
        val rowBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F1F5F9") }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CBD5E1"); strokeWidth = 0.8f }
        val whiteTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 18f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val whiteSmall = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E2E8F0"); textSize = 9f; typeface = Typeface.SANS_SERIF
        }
        val invoiceWord = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FBBF24"); textSize = 22f; textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val whiteRight = Paint(whiteSmall).apply { textAlign = Paint.Align.RIGHT }
        val section = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slate; textSize = 11f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = slate; textSize = 9.5f; typeface = Typeface.SANS_SERIF }
        val bold = Paint(body).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val muted = Paint(body).apply { color = Color.parseColor("#64748B"); textSize = 8.5f }
        val mono = Paint(body).apply { typeface = Typeface.MONOSPACE; textAlign = Paint.Align.RIGHT }
        val monoBold = Paint(mono).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
        val bigRight = Paint(monoBold).apply { textSize = 13f }
        val labelRight = Paint(bold).apply { textAlign = Paint.Align.RIGHT }
        val bigLabelRight = Paint(labelRight).apply { textSize = 13f }

        val doc = PdfDocument()
        var pageNo = 0
        lateinit var page: PdfDocument.Page
        lateinit var canvas: Canvas
        var y = 0f
        val right = PAGE_WIDTH - MARGIN
        val dateFmt = SimpleDateFormat("MMM d, yyyy", Locale.US)

        fun footer() {
            val company = settings.contractorCompany.ifBlank { "JobSite Quote" }
            canvas.drawLine(MARGIN, PAGE_HEIGHT - 40f, right, PAGE_HEIGHT - 40f, line)
            canvas.drawText("$company · Invoice ${inv.options.invoiceNumber}", MARGIN, PAGE_HEIGHT - 26f, muted)
            canvas.drawText("Page $pageNo", right, PAGE_HEIGHT - 26f, Paint(muted).apply { textAlign = Paint.Align.RIGHT })
        }

        fun newPage(first: Boolean) {
            if (pageNo > 0) {
                footer(); doc.finishPage(page)
            }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNo).create())
            canvas = page.canvas
            y = if (first) 0f else MARGIN
        }

        fun ensure(space: Float) {
            if (y + space > BOTTOM_LIMIT) newPage(first = false)
        }

        fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
            val out = mutableListOf<String>()
            text.split("\n").forEach { para ->
                var cur = ""
                para.split(" ").forEach { w ->
                    val next = if (cur.isEmpty()) w else "$cur $w"
                    if (paint.measureText(next) <= maxWidth || cur.isEmpty()) cur = next else {
                        out += cur; cur = w
                    }
                }
                out += cur
            }
            return out
        }

        fun fit(text: String, paint: Paint, maxWidth: Float): String {
            if (paint.measureText(text) <= maxWidth) return text
            var t = text
            while (t.isNotEmpty() && paint.measureText("$t…") > maxWidth) t = t.dropLast(1)
            return "$t…"
        }

        fun money(v: BigDecimal) = EstimateCalculator.formatCurrency(v)

        // ---- Header band ----
        newPage(first = true)
        val bandH = 96f
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), bandH, headerBg)
        canvas.drawRect(0f, bandH, PAGE_WIDTH.toFloat(), bandH + 4f, amberBar)
        var textX = MARGIN
        ProposalExporter.loadLogoBitmap(settings.contractorLogoPath, settings.contractorLogoDataUrl)?.let { bmp ->
            val box = 64f
            val scale = min(box / bmp.width.coerceAtLeast(1), box / bmp.height.coerceAtLeast(1))
            val w = bmp.width * scale
            val h = bmp.height * scale
            val top = (bandH - h) / 2f
            canvas.drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), RectF(MARGIN, top, MARGIN + w, top + h), null)
            bmp.recycle()
            textX = MARGIN + box + 12f
        }
        canvas.drawText(fit(settings.contractorCompany.ifBlank { "Your Company" }, whiteTitle, 300f), textX, 34f, whiteTitle)
        var hy = 50f
        listOf(
            settings.formattedAddress,
            listOf(settings.contractorPhone, settings.contractorEmail).filter { it.isNotBlank() }.joinToString("  ·  "),
            settings.singleLineLicenses
        ).filter { it.isNotBlank() }.forEach {
            canvas.drawText(fit(it, whiteSmall, 300f), textX, hy, whiteSmall); hy += 12f
        }
        canvas.drawText("INVOICE", right, 38f, invoiceWord)
        canvas.drawText("# ${inv.options.invoiceNumber}", right, 54f, whiteRight)
        canvas.drawText("Date: ${dateFmt.format(Date(inv.options.issuedAtMs))}", right, 67f, whiteRight)
        if (inv.options.terms.isNotBlank()) canvas.drawText("Terms: ${inv.options.terms}", right, 80f, whiteRight)
        y = bandH + 28f

        // ---- Bill to / Job ----
        canvas.drawText("BILL TO", MARGIN, y, muted)
        canvas.drawText("JOB", PAGE_WIDTH / 2f, y, muted)
        y += 14f
        canvas.drawText(fit(estimate.clientName.ifBlank { "Client" }, bold, 250f), MARGIN, y, bold)
        canvas.drawText(fit(estimate.projectTitle.ifBlank { "Time & Materials work" }, bold, 250f), PAGE_WIDTH / 2f, y, bold)
        y += 13f
        if (estimate.jobAddress.isNotBlank()) {
            canvas.drawText(fit(estimate.jobAddress, body, 250f), MARGIN, y, body)
            canvas.drawText(fit(estimate.jobAddress, body, 250f), PAGE_WIDTH / 2f, y, body)
            y += 13f
        }
        val s = inv.options.periodStartMs
        val e = inv.options.periodEndMs
        if (s != null || e != null) {
            val period = "Work period: " + (s?.let { dateFmt.format(Date(it)) } ?: "start") + " – " + (e?.let { dateFmt.format(Date(it)) } ?: "today")
            canvas.drawText(period, PAGE_WIDTH / 2f, y, muted); y += 13f
        }
        y += 14f

        // Column x positions (right edges for numbers)
        val c1 = MARGIN + 6f            // date
        val c2 = MARGIN + 70f           // person / vendor
        val cQty = right - 170f
        val cRate = right - 90f
        val cAmt = right - 6f

        fun tableHeader(title: String, cols: List<Pair<String, Float>>) {
            ensure(50f)
            canvas.drawText(title, MARGIN, y, section)
            y += 8f
            canvas.drawRect(MARGIN, y, right, y + 18f, headerBg)
            cols.forEach { (label, x) ->
                val p = if (x > PAGE_WIDTH / 2f) whiteRight else whiteSmall
                canvas.drawText(label, x, y + 12.5f, p)
            }
            y += 18f
        }

        // ---- Labor ----
        if (inv.laborLines.isNotEmpty()) {
            tableHeader("LABOR", listOf("Date" to c1, "Worker" to c2, "Hours" to cQty, "Rate" to cRate, "Amount" to cAmt))
            inv.laborLines.forEachIndexed { i, l ->
                ensure(18f)
                if (i % 2 == 1) canvas.drawRect(MARGIN, y, right, y + 17f, rowBg)
                canvas.drawText(l.dateLabel, c1, y + 12f, body)
                canvas.drawText(fit(l.worker, body, cQty - c2 - 50f), c2, y + 12f, body)
                canvas.drawText(String.format(Locale.US, "%.2f", l.hours), cQty, y + 12f, mono)
                canvas.drawText(money(l.rate), cRate, y + 12f, mono)
                canvas.drawText(money(l.amount), cAmt, y + 12f, mono)
                y += 17f
            }
            ensure(20f)
            canvas.drawLine(MARGIN, y, right, y, line)
            y += 13f
            canvas.drawText(String.format(Locale.US, "Labor total (%.2f hrs)", inv.laborHours), cRate, y, labelRight)
            canvas.drawText(money(inv.laborTotal), cAmt, y, monoBold)
            y += 24f
        }

        // ---- Materials ----
        if (inv.materialLines.isNotEmpty()) {
            val markupPct = inv.options.materialMarkupPct
            tableHeader("MATERIALS", listOf("Date" to c1, "Vendor / items" to c2, "Cost" to cRate, "Amount" to cAmt))
            inv.materialLines.forEachIndexed { i, m ->
                val desc = wrap(m.description, muted, cRate - c2 - 70f).take(3)
                val rowH = 15f + desc.size * 10f
                ensure(rowH + 2f)
                if (i % 2 == 1) canvas.drawRect(MARGIN, y, right, y + rowH, rowBg)
                canvas.drawText(fit(m.dateLabel, body, c2 - c1 - 6f), c1, y + 12f, body)
                canvas.drawText(fit(m.vendor, bold, cRate - c2 - 70f), c2, y + 12f, bold)
                canvas.drawText(money(m.cost), cRate, y + 12f, mono)
                canvas.drawText(money(m.amount), cAmt, y + 12f, mono)
                desc.forEachIndexed { di, d -> canvas.drawText(d, c2, y + 23f + di * 10f, muted) }
                y += rowH
            }
            ensure(20f)
            canvas.drawLine(MARGIN, y, right, y, line)
            y += 13f
            val label = if (markupPct > 0.0) {
                "Materials total (incl. ${String.format(Locale.US, "%.0f", markupPct)}% handling)"
            } else "Materials total"
            canvas.drawText(label, cRate, y, labelRight)
            canvas.drawText(money(inv.materialTotal), cAmt, y, monoBold)
            y += 24f
        }

        // ---- Totals ----
        ensure(110f)
        val totalsLabelX = right - 110f
        fun totalRow(label: String, value: String, big: Boolean = false) {
            canvas.drawText(label, totalsLabelX, y, if (big) bigLabelRight else labelRight)
            canvas.drawText(value, cAmt, y, if (big) bigRight else monoBold)
            y += if (big) 20f else 15f
        }
        canvas.drawLine(totalsLabelX - 140f, y - 4f, right, y - 4f, line)
        y += 10f
        totalRow("Subtotal", money(inv.subtotal))
        if (inv.tax.signum() > 0) {
            totalRow(String.format(Locale.US, "Sales tax (%.2f%%)", inv.options.taxRatePct), money(inv.tax))
        }
        totalRow("Invoice total", money(inv.total))
        if (inv.paymentsReceived.signum() > 0) totalRow("Payments received", "−" + money(inv.paymentsReceived))
        y += 4f
        canvas.drawRect(totalsLabelX - 140f, y - 14f, right, y + 10f, rowBg)
        totalRow("BALANCE DUE", money(inv.balanceDue), big = true)
        y += 10f

        // ---- Notes ----
        val notes = inv.options.notes.trim()
        if (notes.isNotEmpty()) {
            ensure(40f)
            canvas.drawText("NOTES", MARGIN, y, section)
            y += 14f
            wrap(notes, body, right - MARGIN).forEach {
                ensure(13f); canvas.drawText(it, MARGIN, y, body); y += 13f
            }
            y += 8f
        }
        ensure(30f)
        canvas.drawText("Materials billed from job receipts. Labor billed from recorded time on site.", MARGIN, y, muted)
        y += 12f
        canvas.drawText("Thank you for your business!", MARGIN, y, bold)

        footer()
        doc.finishPage(page)
        return doc
    }
}
