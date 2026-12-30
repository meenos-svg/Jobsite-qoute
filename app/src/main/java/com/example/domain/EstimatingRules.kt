package com.example.domain

import java.util.Locale

/**
 * Company estimating rules that get added to the AI prompts, so the AI builds (and fixes)
 * quotes the way a careful estimator would.
 *
 * The general rules go into every prompt. The deck rules are added only when the job text
 * mentions deck work, so a bathroom or roofing quote does not get a deck checklist.
 */
object EstimatingRules {

    /** Line-item cap for the first AI takeoff. Deck jobs need room for their hardware lines. */
    const val DEFAULT_MAX_LINE_ITEMS = 25
    const val DECK_MAX_LINE_ITEMS = 35

    private val deckWords = listOf(
        "deck", "decking", "ledger", "joist", "stair", "stringer", "railing", "guardrail",
        "baluster", "landing", "porch"
    )

    private val auditWords = listOf(
        "check", "review", "audit", "fix", "correct", "missing", "what's wrong", "whats wrong",
        "verify", "double check", "double-check", "go over", "look over", "clean up"
    )

    val generalRules: List<String> = listOf(
        "List EVERY material as its own line item: lumber by size and length, each connector type, each fastener type, concrete, flashing, sealants, and consumables. Never use lumped lines like 'misc hardware', 'assorted fasteners', 'supplies', or 'materials as needed'.",
        "Do not guess. Every quantity must be (a) stated in the notes, (b) calculated from a stated or visible dimension with the math in verification_note, or (c) a placeholder marked confidence = low and needs_verification = true with a clarifying question. Never present an assumed size or count as certain.",
        "Never drop a required material to stay under the line-item limit. Combine only identical items.",
        "Every item, connector, and task the scope promises (for example flashing, footings, a concrete pad, a handrail) must have its own priced line item. Nothing promised for free.",
        "Every material line needs the fasteners and connectors that install it. Joist hangers need hanger nails or structural screws; any concrete pad needs a gravel base and form lumber.",
        "Counts that depend on each other must agree: posts = footings = post bases; connectors match the members they connect.",
        "Put the quantity math in verification_note when a count comes from a formula, e.g. '110 ln ft guard x 12 / 5 = 264, +5% = 278'.",
        "qty must equal the NET number your own math gives in verification_note. Waste goes only in waste_pct, never baked into qty, and qty is never below the net number.",
        "item_name must name the product for its actual use. Never name a material after a different use (e.g. decking boards are 'deck boards', not 'bottom plate').",
        "Fees and services (permits, plan review, inspections, engineering, dumpster, landfill) are separate lines with 'permit', 'inspection fee', 'dumpster', or 'landfill' in item_name so the app leaves them out of sales tax.",
        "Blades and bags are their own lines: saw blades on any job that cuts wood, sawzall blades on any job with demolition or tear-out, and contractor trash bags on almost every job. No labor hours on them.",
        "Every number used in more than one line (heights, lengths, counts) must be the same everywhere. Never use two different values for the same thing."
    )

    val deckRules: List<String> = listOf(
        "Heights FIRST: state one set of heights (grade to lower deck, grade to any landing, grade to upper deck). Use these same numbers for posts, stairs, risers, bracing, and every verification_note. If the notes don't give them, ask for them in clarifying_questions and mark every height-based line confidence = low.",
        "Post lengths: post length must reach from footing to the underside of the beam it carries (height minus joist and beam depth). Landing posts reach the landing height, not a default length.",
        "Landings: a freestanding landing gets 4 posts and 4 footings. Use 2 only if the landing is bolted to the deck or house framing, and say how in verification_note.",
        "Ledger: price ledger fasteners as their own line (1/2 in through-bolts or lag screws, or code-listed ledger screws such as FastenMaster LedgerLOK). General wood-to-wood structural screws are NOT ledger fasteners. Add Z-flashing and butyl flashing tape for every ledger.",
        "Beam: add a separate beam line (2-ply or 3-ply built-up), sized from IRC R507.5; mark needs_verification for span.",
        "Posts: add a post base (e.g. Simpson ABU66Z) at every post and a post-to-beam cap or through-bolts at every post.",
        "Joists: add hurricane ties at every joist-to-beam crossing and rim corner angles.",
        "Hanger fasteners: a separate line sized from the hanger's nail schedule (e.g. LUC28Z = 10 face + 6 joist nails = 16 per hanger), using 10d hot-dip galvanized nails or Simpson SD screws. SDS screws are not hanger fasteners.",
        "Lateral load: add lateral load connectors (e.g. Simpson DTT2Z) at each ledger, 2 per deck level minimum.",
        "Guards: add guard post anchoring (1/2 in through-bolts plus blocking or tension ties) for every guard post.",
        "Balusters: qty = total guard length in inches / 5, +5%. Guard length counts every open deck edge, every landing edge, and BOTH sides of every stair flight.",
        "Stairs: count flights separately (grade to deck, deck to landing, landing to deck). Stringers = flights x (stair width in inches / 12 + 1). Stringer connectors = one per stringer top. Riser max 7-3/4 in, tread min 10 in; give riser count per flight in verification_note.",
        "Handrail: every stair flight needs a continuous graspable handrail (1-1/4 to 2 in round or listed profile). A 2x4 or 2x6 cap is not graspable. Sloped flight length = square root of (rise squared + run squared). Rail pieces = for each flight, sloped length / stock length rounded UP; pick a stock length that covers a flight in one piece if one exists. Brackets = for each flight, sloped length / 4 ft rounded up, at least 3 per flight.",
        "Decking boards = (deck area + landing area + stair tread area) / board coverage, +10% waste. Use the waste_pct field for the waste.",
        "Concrete pad: add a gravel base line (4 in compacted, in bags or cu yd) and a form board line for every pad.",
        "Footings: count every support point, landings included. A switchback landing needs its own posts and footings unless it is ledgered to the deck.",
        "Code flag: if electrical work is excluded, add a clarifying question about the light required at the top of exterior stairs.",
        "Cost lines to include or ask about: permit and inspection fees, drawings or engineering for tall or multi-level decks, dumpster or landfill fees, auger or equipment rental, delivery, Miss Utility (811) locate."
    )

    val egressRules: List<String> = listOf(
        "Egress window: give each of these its own line, never one lumped line: the window; the well; well cover; ladder when the well is deeper than 44 in and has no built-in steps (assume a plastic well with built-in steps unless the notes say otherwise); excavator with operator and laborer (dig and backfill); cutting the opening, with saw and blade rental; header or lintel; clean gravel (in the well and around it); well drain; pressure-treated buck; flashing and foam; masonry sealant; concrete anchors; inside jamb and trim; dirt removal; topsoil and seed; permit.",
        "Egress window: ask in clarifying_questions whether the wall is block or poured, how deep the well is, and whether there is a footing drain, unless the notes say."
    )

    /** Rules for the AI that writes the client-facing Scope of Work from the priced line items. */
    val proposalRules: List<String> = listOf(
        "Only describe materials, connectors, and components that appear in the Priced Line Items list. Do not promise flashing, hardware, footings, pads, lighting, or anything else that is not priced there.",
        "Do not invent dimensions, counts, or specs that are not in the notes or the Priced Line Items list.",
        "If the notes describe work that has no priced line item, list it in assumptions_and_exclusions as 'Not included in this price: ...' instead of promising it."
    )

    fun proposalPromptBlock(): String = proposalRules.joinToString("\n") { "- $it" }

    fun isDeckJob(jobText: String): Boolean {
        val text = jobText.lowercase(Locale.US)
        return deckWords.any { Regex("\\b${Regex.escape(it)}s?\\b").containsMatchIn(text) }
    }

    /** True when the user is asking the AI to check or fix the quote rather than make one change. */
    fun isAuditRequest(instruction: String): Boolean {
        val text = instruction.lowercase(Locale.US)
        return auditWords.any { text.contains(it) }
    }

    fun maxLineItemsFor(jobText: String): Int =
        if (isDeckJob(jobText) || EgressPlanReader.isEgressJob(emptyList(), jobText)) DECK_MAX_LINE_ITEMS else DEFAULT_MAX_LINE_ITEMS

    /** The rule lines for this job, ready to drop into a prompt under a heading. */
    fun forJob(jobText: String): List<String> =
        generalRules + (if (isDeckJob(jobText)) deckRules else emptyList()) + (if (EgressPlanReader.isEgressJob(emptyList(), jobText)) egressRules else emptyList())

    fun promptBlock(jobText: String): String =
        forJob(jobText).joinToString("\n") { "- $it" }
}
