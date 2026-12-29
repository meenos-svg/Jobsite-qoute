package com.example.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import kotlinx.coroutines.launch

/** One explanation shown in an [InfoTip] bubble. */
data class HelpTopic(val key: String, val title: String, val body: String)

/**
 * Small "ⓘ" button that opens an explanation bubble when tapped.
 * Tapping outside the bubble or "Got it" closes it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoTip(topic: HelpTopic, modifier: Modifier = Modifier) {
    val tooltipState = rememberTooltipState(isPersistent = true)
    val scope = rememberCoroutineScope()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberRichTooltipPositionProvider(),
        tooltip = {
            RichTooltip(
                title = { Text(topic.title) },
                action = {
                    TextButton(onClick = { tooltipState.dismiss() }) { Text("Got it") }
                }
            ) {
                Text(topic.body, style = MaterialTheme.typography.bodyMedium)
            }
        },
        state = tooltipState,
        modifier = modifier
    ) {
        IconButton(
            onClick = { scope.launch { tooltipState.show() } },
            modifier = Modifier.testTag("info_tip_${topic.key}")
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = "What is ${topic.title}?",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * All help-bubble text in one place, so wording can be edited without hunting through screens.
 */
object HelpTopics {
    // --- Hub ---
    val HubWeather = HelpTopic(
        "hub_weather", "Jobsite weather",
        "Current conditions and today's high/low for your location. Use it to plan outdoor work, concrete pours and material deliveries."
    )
    val AcceptedJobs = HelpTopic(
        "accepted_jobs", "Accepted & active jobs",
        "Quotes marked Won / In Progress show here, sorted by scheduled date. Tap one to open it. Mark a quote Won from the Estimate screen to add it."
    )
    val QuickNote = HelpTopic(
        "quick_note", "Quick field note",
        "Jot down what you see on site. Notes are saved even with no signal and can be used by AI to draft scope line items."
    )
    val QuickPhoto = HelpTopic(
        "quick_photo", "Quick job photo",
        "Snap a photo and file it to a job in one step. Photos upload automatically when you're back online."
    )
    val ChangeOrders = HelpTopic(
        "change_orders", "Change orders",
        "Extra work added after the client approved the quote. File the form first, then clock into it from the time clock: those hours fill in its labor. Each change order is priced and approved separately, and approved ones update the revised contract total."
    )
    val JobChecklist = HelpTopic(
        "job_checklist", "Milestones & inspections",
        "A checklist of job stages and inspections. Check items off as you go, or mark N/A if they don't apply. Add your own items for anything special."
    )

    // --- Estimate ---
    val ProjectDetails = HelpTopic(
        "project_details", "Project details",
        "The job name, client and address. The address is used for weather checks and is printed on the proposal."
    )
    val QuickStart = HelpTopic(
        "quick_start", "Start building",
        "Four ways to start an estimate: load a saved template, let AI build items from photos, scan a product barcode, or add items by hand."
    )
    val LineItems = HelpTopic(
        "line_items", "Scope line items",
        "Every material and task on the job. Each line's cost is quantity (plus waste) × unit cost, plus labor hours × your hourly rate. Markup and tax are added on top. A Duplicate? tag means the line may repeat another one. Delete one of them, or tap Not a duplicate if both belong."
    )
    val RatesMarkupsTax = HelpTopic(
        "rates_markups_tax", "Rates, markups & tax",
        "Your hourly labor rate, the markup added to materials and labor, and sales tax. Turn on Just this quote for an emergency job or a different rate; off, they're your company rates and move every draft. A quote keeps its rates once it's sent."
    )
    val EmergencyMultiplier = HelpTopic(
        "emergency_multiplier", "Emergency rate",
        "Multiplies your labor rate for rush or after-hours work. For example, 1.5× turns a $60/hr rate into $90/hr. Set to 1× for normal jobs."
    )
    val TaxMaterialsOnly = HelpTopic(
        "tax_materials_only", "Tax materials only",
        "When on, sales tax is charged on materials only, not labor. Many states work this way. Check your local tax rules."
    )
    val ConvertQuoteToJob = HelpTopic(
        "convert_quote", "Mark quote won",
        "When the client says yes, mark the quote Won to turn it into an active job. The approved scope is locked so later changes go through change orders."
    )
    val LockedScope = HelpTopic(
        "locked_scope", "Locked scope",
        "This is the scope the client approved. It's locked so the original price stays on record. Add extra work as a change order instead."
    )
    val JobExtras = HelpTopic(
        "job_extras", "Photos, AI scope & receipts",
        "Job photos, AI tools that build or change line items from photos and notes, and receipts for what you actually spent. Tap to open or close."
    )
    val PhotoGallery = HelpTopic(
        "photo_gallery", "Project photos",
        "Before, during, after and issue photos for this job. Add captions so the crew and client know what they're looking at. Admins can generate scope items from photos."
    )
    val AiScopeModifier = HelpTopic(
        "ai_scope_modifier", "Change scope with AI",
        "Describe a change in plain words, like \"add a second coat of paint\" or \"swap to LVP flooring\". AI suggests line-item changes, and nothing changes until you tap Apply."
    )
    val JobReceipts = HelpTopic(
        "job_receipts", "Receipts & actual spend",
        "A running tab for the job. It starts with the material money on the estimate (your cost, before markup), and every receipt comes off it, so you see what's left and when you go over. Clients never see this."
    )
    val VoiceMemos = HelpTopic(
        "voice_memos", "Voice memos",
        "Record notes hands-free on site. Memos can be transcribed to text and added to the scope notes."
    )
    val OfflineNotes = HelpTopic(
        "offline_notes", "Offline quick notes",
        "Notes saved on this phone with no signal needed. They sync to the job when you're back online."
    )
    val Templates = HelpTopic(
        "templates", "Estimate templates",
        "Saved sets of line items for jobs you do often, like a bathroom remodel or deck. Apply one to start an estimate in seconds."
    )
    val ExteriorWeather = HelpTopic(
        "exterior_weather", "Exterior weather check",
        "For outdoor work, checks the 7-day forecast at the job address and warns about rain, freezing or extreme heat that could delay the job."
    )

    val SentLocked = HelpTopic(
        "sent_locked", "Locked quote",
        "Once a quote is marked Sent, Won or Completed, its line items, prices and rates are locked. A sent quote is good for 14 days from the day you sent it. Only an admin can tap Unlock to edit."
    )

    val MaterialListPdf = HelpTopic(
        "material_list_pdf", "Import a material list",
        "Pick a Lowe's quote, cart or order PDF (or any supplier's). AI reads each item, its quantity and price, then shows them for review before adding to this estimate. Prices from the PDF are used; labor comes from your Price Book when there's a match."
    )

    val AddOns = HelpTopic(
        "add_ons", "Suggested add-ons",
        "Optional upgrades the AI thinks the client might want. They're not added unless you tap Add. Prices are AI estimates unless the item is in your Price Book."
    )
    val AiEstimate = HelpTopic(
        "ai_estimate", "AI Estimate",
        "Describe the job in your own words (or tap the mic), add photos, and tap Generate. The AI builds the line items, prices them from your Price Book or local store prices, asks about anything unclear, and suggests add-ons. You review everything before it's added."
    )

    val LaborTime = HelpTopic(
        "labor_time", "Time on this job",
        "Tap the floating clock bubble (any screen) or Start here when you begin work. Tap Change to clock into any job — or pick a client: if they have no job yet, a new Time & Materials job is created for them. Pick what the hours are for (Framing, Plumbing, Travel…). Extra work needs a change order form filed first, then you clock into it. Lunch only comes out if you tick Took lunch. When you clock out you're asked what you got done, what you used, and for photos — that goes to the office for invoices and the daily report. Forgot? Use Add hours. Worker hours by week shows everyone's hours by job, and admins can add hours there for someone who doesn't use the app. Drag the bubble anywhere. Everyone's time adds up by task and is compared with the estimate's labor hours, so the P&L shows which jobs ran over. Once the job is Completed or closed out, this card also shows estimated next to clocked for each kind of work, and how the hours were figured. Starting a clock on another job stops this one."
    )
    val LaborVsEstimate = HelpTopic(
        "labor_vs_estimate", "Labor: estimated vs actual",
        "For each job with logged time: the labor hours you estimated versus the hours your team actually clocked. Over-estimate hours cost you money at your hourly rate; use this to tighten future bids."
    )

    val WinRate = HelpTopic(
        "win_rate", "Win rate",
        "Quotes from the last 6 months by the month they were created. Close rate is won ÷ (won + denied), so quotes still waiting don't count against you. A very high close rate can mean you're priced too low; a low one can mean too high."
    )
    val LaborInsights = HelpTopic(
        "labor_insights", "Labor insights",
        "Compares clocked hours with estimated labor on jobs marked Completed. Time is clocked per job, so each job's hours are split across its trades by their estimated share. Adjust updates labor on that trade's Price Book items for future bids."
    )
    val CalendarTab = HelpTopic(
        "calendar_tab", "Calendar",
        "Shows when jobs start, estimate walkthroughs, meetings and when sent quotes expire (red). Tap a day to see it. \"Estimate walkthrough\" books a visit with a client (pick a saved client or type one) and can start the draft estimate for you; \"Meeting\" adds any other appointment; \"Schedule job\" sets a job's start date and time. For each one, pick when to remind and WHO gets the notification — only the people you pick are notified, on their own phones. The gear sets the default start time and reminder for new jobs."
    )
    val CloseOut = HelpTopic(
        "close_out", "Close out an estimate",
        "Locks the estimate (line items, prices, project details and status) so nobody changes it by accident — works on drafts too. Tap Reopen on the Quote tab to edit again. Only admins can close out or reopen."
    )
    val TmBilling = HelpTopic(
        "tm_billing", "Time & Materials job",
        "Turn this on for jobs you bill by the hour. The P&L then counts what you invoiced (before tax) as revenue, your logged receipts as material cost, and clocked hours times your crew cost per hour as labor cost, instead of the quoted price. Saving a T&M invoice turns it on by itself when nothing is quoted on the job. A quoted job keeps its bid as the limit unless you turn this on."
    )
    val TmInvoice = HelpTopic(
        "tm_invoice", "Time & Materials invoice",
        "For jobs billed by the hour. The invoice adds up clocked hours times your labor rate, plus every receipt logged on this job with your material markup. Scan receipts here (tap \"Log as job expense\" after the scan), pick the work period, enter any payment already received, then generate a PDF to text or email."
    )
    val DailyReport = HelpTopic(
        "daily_report", "Daily log",
        "One report covering every job worked that day. Crew, hours, receipts, photos and notes fill in on their own. You answer a few questions per job, then send it by text or email. It has no prices in it."
    )

    // --- Scope / field ---
    val FieldScopeSummary = HelpTopic(
        "field_scope_summary", "Field scope summary",
        "A crew-friendly view of the job: what to do, materials needed and site notes, without any pricing."
    )
    val ShoppingList = HelpTopic(
        "shopping_list", "Material shopping list",
        "Everything to buy for this job, with waste already added and quantities rounded up to whole units."
    )
    val SiteNotes = HelpTopic(
        "site_notes", "Site notes",
        "Instructions for the crew, such as access codes, where to park, or what to protect. Visible to everyone on the job."
    )

    // --- Saved estimates ---
    val SavedEstimates = HelpTopic(
        "saved_estimates", "Saved estimates",
        "All your quotes and jobs, sorted into folders by status: Drafts, Sent, Approved, Closed (completed or denied) and Archived. Change a job's status to move it."
    )

    // --- Price book ---
    val PriceBook = HelpTopic(
        "price_book", "Price book",
        "Your company's saved materials and prices. Items added from here fill in cost automatically, and everyone on your team shares the same list."
    )

    // --- Proposal ---
    val ProposalHeader = HelpTopic(
        "proposal_header", "Proposal header",
        "Your company name, licenses, phone and email as they appear at the top of every proposal you send."
    )
    val LineVisibility = HelpTopic(
        "line_visibility", "What the client sees",
        "Choose which line items show on the proposal one by one. Hidden items are rolled into a category total, so the price stays the same."
    )
    val AiProposalWriter = HelpTopic(
        "ai_proposal_writer", "AI scope writer",
        "Turns your line items and notes into a clear, professional description of the work for the client to read."
    )
    val CompanyLogo = HelpTopic(
        "company_logo", "Company logo",
        "Shown at the top of your proposals. A square or wide image on a white background works best."
    )

    // --- P&L ---
    val ProfitLoss = HelpTopic(
        "profit_loss", "Profit & loss",
        "Revenue, costs and profit on the jobs you've won. Tap All Estimates or Pending to see the rest. Sales tax is left out because it passes through to the state. Only admins can see this."
    )
    val MarginHealth = HelpTopic(
        "margin_health", "Profit margins",
        "The share of each job's price left after materials and labor, with labor at what a worker costs you, not the rate you charge. Overhead isn't taken out, so your target has to cover it. Margin isn't markup: a 15% markup only keeps about 13% of the price. Red bars are jobs with a thin margin. Tap one for ways to fix it."
    )
    val Overhead = HelpTopic(
        "overhead", "Company overhead",
        "Monthly costs that aren't tied to one job, like insurance, truck payments, phone and software. Profit has to cover these before you break even."
    )
    val ReceiptsVsBudget = HelpTopic(
        "receipts_vs_budget", "Receipts vs. budget",
        "What you've actually spent on materials compared to what each estimate planned. Over budget means less profit than quoted."
    )

    // --- Clients / company ---
    val Clients = HelpTopic(
        "clients", "Clients",
        "Your customers, their contact info and every job you've quoted them, plus how much they've spent with you over time."
    )
    val CompanyTeam = HelpTopic(
        "company_team", "Company & team",
        "Share the invite code to add crew members. Admins see pricing and profit. Crew see scope, photos and checklists, but not money."
    )
    val CloudSync = HelpTopic(
        "cloud_sync", "Sync",
        "Your work saves on this phone first, then syncs to your company so the whole team sees the same jobs. Offline changes upload when you reconnect."
    )
    val BusinessProfile = HelpTopic(
        "business_profile", "Business profile",
        "Your company details printed on proposals and used across the app. Keep your license numbers current."
    )
    val GeminiKey = HelpTopic(
        "gemini_key", "Your own AI key",
        "Optional. Paste a Google Gemini API key to use your own AI quota instead of the app's shared one. Leave blank to use the built-in AI."
    )
}
