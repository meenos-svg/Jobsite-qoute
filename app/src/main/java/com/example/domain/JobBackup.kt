package com.example.domain

import com.example.data.CalendarEventEntity
import com.example.data.ChangeOrderEntity
import com.example.data.ClientEntity
import com.example.data.CloudClockPunch
import com.example.data.CloudCompanyFinancialRecord
import com.example.data.CloudCompanyMember
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.EstimateTemplateEntity
import com.example.data.EstimateTemplateItemEntity
import com.example.data.GlobalSettings
import com.example.data.InvoiceEntity
import com.example.data.JobReceiptEntity
import com.example.data.LaborEntryEntity
import com.example.data.OfflineQuickNoteEntity
import com.example.data.PriceBookItemEntity
import com.example.data.ProjectPhotoCategory
import com.example.data.ProjectPhotoEntity
import com.example.data.QuoteRates
import com.example.data.VoiceMemoEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Everything a backup is made from. */
data class BackupData(
    val settings: GlobalSettings,
    val jobs: List<EstimateEntity>,
    val lines: List<EstimateLineItemEntity> = emptyList(),
    val changeOrders: List<ChangeOrderEntity> = emptyList(),
    val receipts: List<JobReceiptEntity> = emptyList(),
    val photos: List<ProjectPhotoEntity> = emptyList(),
    val labor: List<LaborEntryEntity> = emptyList(),
    val invoices: List<InvoiceEntity> = emptyList(),
    val quickNotes: List<OfflineQuickNoteEntity> = emptyList(),
    val voiceMemos: List<VoiceMemoEntity> = emptyList(),
    val dailyLog: Map<DailyLog.Key, String> = emptyMap(),
    val clients: List<ClientEntity> = emptyList(),
    val priceBook: List<PriceBookItemEntity> = emptyList(),
    val templates: List<EstimateTemplateEntity> = emptyList(),
    val templateItems: List<EstimateTemplateItemEntity> = emptyList(),
    val calendar: List<CalendarEventEntity> = emptyList(),
    val punches: List<CloudClockPunch> = emptyList(),
    val financials: List<CloudCompanyFinancialRecord> = emptyList(),
    val team: List<CloudCompanyMember> = emptyList(),
    /** PDFs that were shared from this phone, by job. */
    val sentCopies: Map<Long, List<File>> = emptyMap(),
    /** The saved settings that aren't in [settings], without any key or password. */
    val otherSettings: Map<String, String> = emptyMap()
) {
    val realJobs: List<EstimateEntity> get() = jobs.filterNot { it.isOffJob }
}

/** Where a file in the backup comes from. */
sealed interface BackupSource {
    data class Text(val text: String) : BackupSource
    /** Copied as is. The first one that can be read is used. */
    data class Copy(val file: File?, val url: String = "", val small: String = "") : BackupSource
    data class QuotePdf(val job: EstimateEntity, val calc: EstimateCalculation, val rates: GlobalSettings, val changes: JobChangeOrdersSummary, val contact: ProposalContact, val dateMs: Long) : BackupSource
    data object Database : BackupSource
}

/** [folders] under Job Quotes. [once] files never change, so a second backup to the same drive skips them. */
data class BackupFile(val folders: List<String>, val name: String, val source: BackupSource, val once: Boolean = false)

/** A job's folder is found again by its [date] and [tag], so a renamed job doesn't get a second one. */
data class JobFolder(val date: String, val label: String, val tag: String) {
    val name: String get() = "$date $label $tag"
    fun isSameJob(other: String): Boolean = other.startsWith("$date ") && other.endsWith(" $tag")
}

/**
 * Lays out a backup as folders a person can read without the app: Job Quotes, then a folder per job, then a folder per
 * kind of record. Nothing is ever taken off the drive, and the company lists go in a folder for the day, so an older
 * backup is still there after a job is changed or deleted.
 */
object JobBackup {
    const val ROOT = "Job Quotes"
    const val JOBS = "Jobs"
    /** Meetings and shop time, which aren't on any job. */
    const val OFFICE = "Office time"
    /** Loading tools and materials, which isn't on any job either. */
    const val YARD = "Yard time"
    const val LISTS = "Company lists"
    const val APP_DATA = "App data"

    const val QUOTE = "1 Quote"
    const val CHANGES = "2 Change orders"
    const val PHOTOS = "3 Photos"
    const val RECEIPTS = "4 Receipts"
    const val HOURS = "5 Worker hours"
    const val INVOICES = "6 Invoices"
    const val NOTES = "7 Notes and voice memos"
    const val LOGS = "8 Daily logs"

    private fun fmt(pattern: String, ms: Long) = SimpleDateFormat(pattern, Locale.US).format(Date(ms))
    private fun day(ms: Long?) = if (ms == null || ms <= 0L) "" else fmt("yyyy-MM-dd", ms)
    private fun time(ms: Long?) = if (ms == null || ms <= 0L) "" else fmt("yyyy-MM-dd h:mm a", ms)
    private fun num(v: Double) = String.format(Locale.US, "%.2f", v)
    /** Quantities and unit prices keep whatever they were typed with. */
    private fun exact(v: Double) = if (v.isFinite()) java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString() else "0"
    private fun tag(id: Long) = "#" + (id % 100_000).toString().padStart(5, '0')

    /** Windows won't take some characters, or a dot or space on the end, and hard drives are usually set up for Windows. */
    fun safeName(raw: String, max: Int = 60): String = raw
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim()
        .take(max).trimEnd('.', ' ')

    fun jobFolder(e: EstimateEntity): JobFolder {
        val title = safeName(DailyLog.jobTitle(e)).ifBlank { "Job" }
        val client = safeName(e.clientName, 30).takeIf { it.isNotBlank() && !title.contains(it, ignoreCase = true) }
        return JobFolder(day(e.createdAt).ifBlank { "0000-00-00" }, listOfNotNull(title, client).joinToString(" - "), tag(e.id))
    }

    fun files(data: BackupData, nowMs: Long): List<BackupFile> {
        val today = day(nowMs)
        return data.jobs.sortedByDescending { it.createdAt }.flatMap { jobFiles(it, data, nowMs) } +
            companyLists(data, nowMs).map { (name, text) -> BackupFile(listOf(LISTS, today), name, BackupSource.Text(text)) } +
            BackupFile(listOf(APP_DATA, today), "jobsite_quote_db", BackupSource.Database)
    }

    private fun jobFiles(e: EstimateEntity, data: BackupData, nowMs: Long): List<BackupFile> = buildList {
        val folder = when (e.id) {
            EstimateEntity.OFFICE_ID -> listOf(OFFICE)
            EstimateEntity.YARD_ID -> listOf(YARD)
            else -> listOf(JOBS, jobFolder(e).name)
        }
        fun add(section: String, name: String, source: BackupSource, once: Boolean = false) = add(BackupFile(folder + section, name, source, once))
        fun sheet(section: String, name: String, head: List<String>, rows: List<List<String>>) {
            if (rows.isNotEmpty()) add(section, name, BackupSource.Text(csv(head, rows)))
        }

        val rates = e.ratesFor(data.settings)
        val lines = data.lines.filter { it.estimateId == e.id }
        val calc = EstimateCalculator.calculate(lines, rates)
        val orders = data.changeOrders.filter { it.estimateId == e.id }
        val changes = ChangeOrderCalculator.summarizeJob(calc, orders, rates)

        if (!e.isOffJob) add(BackupFile(folder, "Job details.txt", BackupSource.Text(details(e, calc, changes, rates))))
        if (lines.isNotEmpty()) {
            // A quote that went out is named by its day, so sending a new one later leaves the old one on the drive
            val sentAt = QuoteRates.sentAtMs(e.lockedRates) ?: e.approvedAtMs?.takeIf { it > 0L }
            val sent = e.estimateStatus() != EstimateStatus.DRAFT && sentAt != null
            val date = if (sent) sentAt!! else e.updatedAt
            val contact = ProposalContact.from(e, data.clients)
            add(QUOTE, if (sent) "Quote ${day(date)}.pdf" else "Quote.pdf", BackupSource.QuotePdf(e, calc, rates, changes, contact, date))
        }
        sheet(QUOTE, "Quote items.csv", LINE_HEAD, calc.lines.map { lineRow(it.item, num(it.chargedHours), it.clientLineTotal.toPlainString()) })
        e.approvedScopeSnapshot()?.let { won ->
            sheet(QUOTE, "Items when the job was won.csv", listOf("Section", "Item", "Quantity", "Unit", "Unit cost", "Man-hours"),
                won.items.map { listOf(it.category, it.itemName, exact(it.qty), it.unit, exact(it.unitMaterialCost), exact(it.laborHours)) })
        }
        data.sentCopies[e.id].orEmpty().forEach {
            add(if (it.name.startsWith("Invoice")) INVOICES else QUOTE, it.name, BackupSource.Copy(it), once = true)
        }

        sheet(CHANGES, "Change orders.csv", listOf("Number", "Title", "Why", "Status", "Written", "Approved", "Written by", "Total with tax"),
            changes.allChangeOrders.map { c -> c.changeOrder.let { listOf(it.coNumber, it.title, it.reasonNote, it.statusEnum().label, day(it.createdAt), day(it.approvedAt), it.createdBy, c.grandTotal.toPlainString()) } })
        sheet(CHANGES, "Change order items.csv", listOf("Change order", "Section", "Item", "Item number", "Quantity", "Unit", "Unit cost", "Man-hours"),
            orders.flatMap { o -> o.items().map { listOf(o.coNumber, it.category, it.itemName, it.lowesItemNumber.ifBlank { it.matchedSkuCode.orEmpty() }, exact(it.qty), it.unit, exact(it.unitMaterialCost), exact(it.laborHours)) } })

        val photos = data.photos.filter { it.estimateId == e.id }.sortedBy { it.takenAt }
        val named = photos.map { "${fmt("yyyy-MM-dd HHmm", it.takenAt)} ${tag(it.id)}.jpg" to it }
        named.forEach { (name, p) -> add(PHOTOS, name, BackupSource.Copy(p.filePath.toFile(), p.downloadUrl, p.thumbnailBase64), once = true) }
        val inGallery = photos.map { it.filePath }.toSet()
        e.photoPaths().filter { it !in inGallery }.map(::File).forEach { add(PHOTOS, "Walk-through ${safeName(it.name)}", BackupSource.Copy(it), once = true) }
        sheet(PHOTOS, "Photo list.csv", listOf("File", "Taken", "Kind", "Caption", "Goes with", "Taken by"),
            named.map { (name, p) -> listOf(name, time(p.takenAt), ProjectPhotoCategory.fromWire(p.category).label, p.caption, p.lineItemName, p.uploadedByName) })

        val receipts = data.receipts.filter { it.estimateId == e.id }.sortedBy { it.createdAt }
        val pictures = receipts.filter { it.photoPath.isNotBlank() }.associate { it.id to "${DailyLog.receiptDay(it)} ${safeName(it.vendorName, 30)} ${tag(it.id)}.jpg" }
        receipts.forEach { r -> pictures[r.id]?.let { add(RECEIPTS, it, BackupSource.Copy(File(r.photoPath)), once = true) } }
        sheet(RECEIPTS, "Receipts.csv", RECEIPT_HEAD + "Picture", receipts.map { receiptRow(it) + pictures[it.id].orEmpty() })

        sheet(HOURS, "Worker hours.csv", HOURS_HEAD, data.labor.filter { it.estimateId == e.id }.sortedBy { it.startedAt }.map { hoursRow(it, data.labor, nowMs) })
        sheet(INVOICES, "Invoices.csv", INVOICE_HEAD, data.invoices.filter { it.estimateId == e.id }.sortedBy { it.issuedAt }.map(::invoiceRow))

        val memos = data.voiceMemos.filter { it.estimateId == e.id }.sortedBy { it.createdAt }
        val notes = data.quickNotes.filter { it.estimateId == e.id }.map { it.createdAt to it.noteText.trim() } +
            memos.map { it.createdAt to "Voice memo, ${it.title}: ${it.transcript.trim().ifBlank { "not typed out" }}" }
        if (notes.isNotEmpty()) add(NOTES, "Notes.txt", BackupSource.Text(notes.sortedBy { it.first }.joinToString("\r\n\r\n") { "${time(it.first)}\r\n${it.second}" }))
        memos.filter { it.filePath.isNotBlank() }.forEach { m ->
            val file = File(m.filePath)
            add(NOTES, "${fmt("yyyy-MM-dd HHmm", m.createdAt)} ${tag(m.id)}.${file.extension.ifBlank { "m4a" }}", BackupSource.Copy(file), once = true)
        }
        sheet(LOGS, "Daily logs.csv", LOG_HEAD, data.dailyLog.filterKeys { it.jobId == e.id }.toRows())
    }

    private fun String.toFile() = trim().takeIf { it.isNotEmpty() }?.let(::File)

    private fun details(e: EstimateEntity, calc: EstimateCalculation, changes: JobChangeOrdersSummary, rates: GlobalSettings): String = buildList {
        add(DailyLog.jobTitle(e))
        add("")
        add("Client: ${e.clientName}")
        add("Address: ${e.jobAddress}")
        add("Status: ${e.estimateStatus().label}" + (if (e.isClosedOut) ", closed out" else "") + if (e.isArchived) ", in the archive" else "")
        add("Billing: ${if (e.isTimeAndMaterials) "Time and material" else "Quoted price"}")
        add("Written: ${day(e.createdAt)}")
        QuoteRates.sentAtMs(e.lockedRates)?.let { add("Sent: ${day(it)}") }
        e.approvedAtMs?.takeIf { it > 0L }?.let { add("Won: ${day(it)}") }
        e.scheduledDateMs?.takeIf { it > 0L }?.let { add("Scheduled: ${day(it)}") }
        add("Last changed: ${time(e.updatedAt)} ${e.lastUpdatedByName}".trim())
        add("")
        add("Quote total: ${EstimateCalculator.formatCurrency(calc.grandTotal)}")
        if (changes.hasApprovedChangeOrders) add("With approved change orders: ${EstimateCalculator.formatCurrency(changes.revisedContractTotal)}")
        add("Man-hours in the quote: ${num(calc.totalLaborHours)}")
        add("Labor rate: ${num(rates.hourlyLaborRate)} an hour" + (rates.plumbingLaborRate?.let { ", plumbing ${num(it)}" } ?: ""))
        add("Material markup: ${exact(rates.materialMarkupPct)}%. Labor markup: ${exact(rates.laborMarkupPct)}%. Tax: ${exact(rates.taxRatePct)}%")
        if (e.scopeNotes.isNotBlank()) { add(""); add("NOTES"); add(e.scopeNotes.trim()) }
        if (e.proposalScopeNarrative.isNotBlank()) { add(""); add("SCOPE OF WORK ON THE QUOTE"); add(e.proposalScopeNarrative.trim()) }
        val steps = if (e.checklistJson.isBlank()) emptyList() else e.checklistItems()
        if (steps.isNotEmpty()) {
            add(""); add("CHECKLIST")
            steps.forEach { add((if (it.isCompleted) "Done ${day(it.completedAtMs)}: " else "Not done: ") + it.title + it.note.trim().let { n -> if (n.isEmpty()) "" else " ($n)" }) }
        }
    }.joinToString("\r\n") { it.replace("\r\n", "\n").replace("\n", "\r\n") }

    private fun companyLists(d: BackupData, nowMs: Long): List<Pair<String, String>> {
        val jobs = d.jobs.associateBy { it.id }
        fun job(id: Long) = jobs[id]?.let { listOf(DailyLog.jobTitle(it), tag(id)) } ?: listOf(if (id > 0L) "Deleted job" else "", if (id > 0L) tag(id) else "")
        val jobHead = listOf("Job", "Job number")
        val templates = d.templates.associateBy { it.id }
        return listOf(
            Triple("All jobs.csv", jobHead + listOf("Client", "Address", "Status", "Time and material", "Written", "Won", "Quote total", "With approved change orders"),
                d.realJobs.sortedByDescending { it.createdAt }.map { e ->
                    val rates = e.ratesFor(d.settings)
                    val calc = EstimateCalculator.calculate(d.lines.filter { it.estimateId == e.id }, rates)
                    val changes = ChangeOrderCalculator.summarizeJob(calc, d.changeOrders.filter { it.estimateId == e.id }, rates)
                    job(e.id) + listOf(e.clientName, e.jobAddress, e.estimateStatus().label, if (e.isTimeAndMaterials) "Yes" else "No", day(e.createdAt), day(e.approvedAtMs), calc.grandTotal.toPlainString(), changes.revisedContractTotal.toPlainString())
                }),
            Triple("All quote items.csv", jobHead + LINE_HEAD.dropLast(2), d.lines.map { job(it.estimateId) + lineRow(it) }),
            Triple("All receipts.csv", jobHead + RECEIPT_HEAD, d.receipts.sortedBy { it.createdAt }.map { job(it.estimateId) + receiptRow(it) }),
            Triple("All worker hours.csv", jobHead + HOURS_HEAD, d.labor.sortedBy { it.startedAt }.map { job(it.estimateId) + hoursRow(it, d.labor, nowMs) }),
            Triple("All invoices.csv", jobHead + INVOICE_HEAD, d.invoices.sortedBy { it.issuedAt }.map { job(it.estimateId) + invoiceRow(it) }),
            Triple("All change orders.csv", jobHead + listOf("Number", "Title", "Why", "Status", "Written", "Approved", "Items"),
                d.changeOrders.map { job(it.estimateId) + listOf(it.coNumber, it.title, it.reasonNote, it.statusEnum().label, day(it.createdAt), day(it.approvedAt), it.itemsJson) }),
            Triple("All daily logs.csv", jobHead + LOG_HEAD, d.dailyLog.entries.groupBy { it.key.jobId }.flatMap { (id, list) -> list.associate { it.toPair() }.toRows().map { job(id) + it } }),
            Triple("Clients.csv", listOf("Name", "Company", "Phone", "Email", "Address", "Notes", "Added"),
                d.clients.map { listOf(it.name, it.companyName, it.phone, it.email, it.address, it.notes, day(it.createdAt)) }),
            Triple("Price book.csv", listOf("Item number", "Item", "Section", "Unit", "Unit cost", "Man-hours", "Price from", "Where the price came from"),
                d.priceBook.map { listOf(it.lowes_item_number, it.itemName, it.category, it.unit, exact(it.unitCost), exact(it.defaultLaborHrs), day(it.lastUpdated), it.sourceNote) }),
            Triple("Templates.csv", listOf("Template", "Kind", "Section", "Item", "Quantity", "Unit", "Unit cost", "Man-hours"),
                d.templateItems.map { listOf(templates[it.templateId]?.name.orEmpty(), templates[it.templateId]?.category.orEmpty(), it.category, it.itemName, exact(it.qty), it.unit, exact(it.unitMaterialCost), exact(it.laborHours)) }),
            Triple("Calendar.csv", listOf("Kind", "What", "Starts", "Minutes", "Where", "Notes", "Added by") + jobHead,
                d.calendar.sortedBy { it.startMs }.map { listOf(it.kind, it.title, time(it.startMs), it.durationMinutes.toString(), it.location, it.notes, it.createdByName) + job(it.estimateId) }),
            Triple("Overhead receipts.csv", listOf("Bought", "Store", "Total", "Notes"),
                OverheadReceipts.list(d.financials).map { listOf(it.date, it.vendor, it.amount.toPlainString(), it.notes) }),
            Triple("Overhead and profit records.csv", listOf("Record", "Title", "Money in", "Materials", "Labor", "Overhead", "Profit", "Notes"),
                d.financials.filterNot(OverheadReceipts::isReceipt).map { listOf(it.id, it.title, num(it.totalRevenue), num(it.totalMaterialCost), num(it.totalLaborCost), num(it.monthlyOverheadCost), num(it.totalNetProfit), it.notes) }),
            Triple("Clock-in locations.csv", jobHead + listOf("Worker", "In or out", "Time on the phone", "Time it reached the office", "Location", "Latitude", "Longitude", "Miles from the job", "What they said"),
                d.punches.sortedBy { it.atMs }.map { p ->
                    val who = d.labor.firstOrNull { it.id == p.laborLocalId }?.workerName ?: d.team.firstOrNull { it.userId == p.workerUid }?.displayName ?: p.workerUid
                    job(p.estimateLocalId) + listOf(who, p.kind, time(p.atMs), time(p.createdAt?.toDate()?.time), p.address.ifBlank { p.gps }, p.lat?.toString().orEmpty(), p.lng?.toString().orEmpty(), p.jobMiles?.let(::num).orEmpty(), p.reason)
                }),
            Triple("Team.csv", listOf("Name", "Email", "Role"), d.team.map { listOf(it.displayName, it.email, it.role) }),
            Triple("Business settings.csv", listOf("Setting", "Value"), settingsRows(d))
        ).filter { it.third.isNotEmpty() }.map { (name, head, rows) -> name to csv(head, rows) }
    }

    private fun settingsRows(d: BackupData): List<List<String>> = d.settings.run {
        listOf(
            listOf("Company", contractorCompany), listOf("Phone", contractorPhone), listOf("Email", contractorEmail), listOf("Address", formattedAddress),
            listOf("Website", contractorWebsite), listOf("Licenses", singleLineLicenses), listOf("Labor rate", exact(hourlyLaborRate)),
            listOf("Plumbing rate", plumbingLaborRate?.let(::exact).orEmpty()), listOf("Material markup %", exact(materialMarkupPct)),
            listOf("Labor markup %", exact(laborMarkupPct)), listOf("Tax %", exact(taxRatePct)), listOf("Tax on materials only", if (taxMaterialsOnly) "Yes" else "No")
        )
    } + d.otherSettings.toSortedMap().map { listOf(it.key, it.value) }

    private val LINE_HEAD = listOf("Section", "Item", "Item number", "Quantity", "Unit", "Waste %", "Unit cost", "Man-hours", "Note", "Hours charged", "Price to client before tax")
    private fun lineRow(i: EstimateLineItemEntity, vararg priced: String) =
        listOf(i.category, i.itemName, i.clientItemNumber.orEmpty(), exact(i.qty), i.unit, exact(i.wastePct), exact(i.unitMaterialCost), exact(i.laborHours), i.verificationNote) + priced

    private val RECEIPT_HEAD = listOf("Bought", "Store", "Total", "How many items", "Items", "Notes", "Logged by", "Logged")
    private fun receiptRow(r: JobReceiptEntity) = listOf(DailyLog.receiptDay(r), r.vendorName, num(r.totalAmount), r.itemCount.toString(), r.itemsSummary, r.notes, r.loggedByName, time(r.createdAt))

    private val HOURS_HEAD = listOf("Worker", "In", "Out", "Lunch taken out, minutes", "Hours", "Note", "Off the clock before this, minutes")

    /** A lunch that was punched is the time between two punches, so the last column shows it. Jobs count together: [all] is everybody's. */
    private fun hoursRow(l: LaborEntryEntity, all: List<LaborEntryEntity>, nowMs: Long): List<String> {
        val before = all.filter { it.workerUid == l.workerUid && it.id != l.id && it.startedAt < l.startedAt && day(it.startedAt) == day(l.startedAt) }.mapNotNull { it.endedAt }.maxOrNull()
        val off = before?.let { Math.round((l.startedAt - it) / 60_000.0) }?.takeIf { it > 0 }
        return listOf(l.workerName, time(l.startedAt), if (l.isRunning) "Still on the clock" else time(l.endedAt), l.breakMinutes.toString(), num(l.hours(nowMs)), l.note, off?.toString().orEmpty())
    }

    private val INVOICE_HEAD = listOf("Number", "Sent", "Hours", "Labor", "Materials", "Tax", "Total", "Paid", "Paid on", "Still owed", "Notes")
    private fun invoiceRow(i: InvoiceEntity) =
        listOf(i.invoiceNumber, day(i.issuedAt), num(i.laborHours), num(i.laborTotal), num(i.materialTotal), num(i.taxTotal), num(i.total), num(i.amountPaid), day(i.paidAt), num(i.balanceDue), i.notes)

    private val LOG_HEAD = listOf("Day", "Question", "Answer")
    private fun Map<DailyLog.Key, String>.toRows() = entries.filter { it.key.question != null }.sortedWith(compareBy({ it.key.day }, { it.key.question })).map { (k, v) ->
        listOf(k.day, k.question!!.heading, if (v == DailyLog.NONE) k.question.none else v.removePrefix(DailyLog.LOOKED_UP).trim())
    }

    /** Opens in Excel or Google Sheets. The mark in front is how Excel knows that accents and dashes are UTF-8. */
    fun csv(head: List<String>, rows: List<List<String>>): String =
        (listOf(head) + rows).joinToString("\r\n", prefix = "\uFEFF", postfix = "\r\n") { row -> row.joinToString(",", transform = ::cell) }

    /** Quoted when needed. A leading = + - @ would run as a formula in Excel, so it gets an apostrophe unless it's a number. */
    private fun cell(raw: String): String {
        val v = if (raw.firstOrNull() in listOf('=', '+', '-', '@') && raw.toDoubleOrNull() == null) "'$raw" else raw
        return if (v.any { it in ",\"\r\n" }) "\"${v.replace("\"", "\"\"")}\"" else v
    }

    /** The page at the top of the folder. [notCopied] is anything that should have been there and isn't. */
    fun readMe(company: String, nowMs: Long, jobs: Int, notCopied: List<String>): String = (listOf(
        "JOB QUOTES", company, "Last backup: ${fmt("MMMM d, yyyy 'at' h:mm a", nowMs)}, $jobs jobs", "",
        "Jobs: one folder per job, named by the day it was written, the job and the client.",
        "   $QUOTE, $CHANGES, $PHOTOS, $RECEIPTS,",
        "   $HOURS, $INVOICES, $NOTES, $LOGS.",
        "   A folder is only there if the job has something to go in it.",
        "Office time: meetings and shop time that aren't on a job.",
        "Yard time: loading tools and materials.",
        "Company lists: every job, receipt, hour, client and price in one sheet each. Every backup day keeps its own.",
        "App data: a copy of the app's own database, for putting everything back into the app. Leave it as it is.", "",
        "The .csv files open in Excel or Google Sheets.",
        "A job deleted in the app stays here. Nothing in this folder gets deleted by a backup.", ""
    ) + if (notCopied.isEmpty()) listOf("Everything on the phone was copied.") else listOf("NOT COPIED:") + notCopied).joinToString("\r\n")
}
