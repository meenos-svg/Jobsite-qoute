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
        "Put the quantity math in verification_note when a count comes from a formula, e.g. '110 ln ft guard x 12 / 5 = 264, +5% = 278'."
    )

    val deckRules: List<String> = listOf(
        "Ledger: price ledger fasteners as their own line (1/2 in through-bolts or lag screws, or code-listed ledger screws such as FastenMaster LedgerLOK). General wood-to-wood structural screws are NOT ledger fasteners. Add Z-flashing and butyl flashing tape for every ledger.",
        "Beam: add a separate beam line (2-ply or 3-ply built-up), sized from IRC R507.5; mark needs_verification for span.",
        "Posts: add a post base (e.g. Simpson ABU66Z) at every post and a post-to-beam cap or through-bolts at every post.",
        "Joists: add hurricane ties at every joist-to-beam crossing, rim corner angles, and hanger nails or SD screws for every joist hanger.",
        "Lateral load: add lateral load connectors (e.g. Simpson DTT2Z) at each ledger, 2 per deck level minimum.",
        "Guards: add guard post anchoring (1/2 in through-bolts plus blocking or tension ties) for every guard post.",
        "Balusters: qty = total guard length in inches / 5, +5%. Guard length counts every open deck edge, every landing edge, and BOTH sides of every stair flight.",
        "Stairs: count flights separately (grade to deck, deck to landing, landing to deck). Stringers = flights x (stair width in inches / 12 + 1). Stringer connectors = one per stringer top. Riser max 7-3/4 in, tread min 10 in; give riser count per flight in verification_note.",
        "Handrail: every stair flight needs a graspable handrail (1-1/4 to 2 in round or listed profile) plus brackets. A 2x4 or 2x6 cap is not graspable.",
        "Decking boards = (deck area + landing area + stair tread area) / board coverage, +10% waste. Use the waste_pct field for the waste.",
        "Footings: count every support point, landings included. A switchback landing needs its own posts and footings unless it is ledgered to the deck.",
        "Code flag: if electrical work is excluded, add a clarifying question about the light required at the top of exterior stairs.",
        "Cost lines to include or ask about: permit and inspection fees, drawings or engineering for tall or multi-level decks, dumpster or landfill fees, auger or equipment rental, delivery, Miss Utility (811) locate."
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
        if (isDeckJob(jobText)) DECK_MAX_LINE_ITEMS else DEFAULT_MAX_LINE_ITEMS

    /** The rule lines for this job, ready to drop into a prompt under a heading. */
    fun forJob(jobText: String): List<String> =
        if (isDeckJob(jobText)) generalRules + deckRules else generalRules

    fun promptBlock(jobText: String): String =
        forJob(jobText).joinToString("\n") { "- $it" }
}
