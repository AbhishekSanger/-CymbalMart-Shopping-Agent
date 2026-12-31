package com.example.agent

import com.example.data.AgentMessageEntity
import com.example.data.AgentProposal
import com.example.data.AgentProposalAction
import com.example.data.CartItemEntity
import com.example.data.CatalogItem
import com.example.data.ChecklistGap
import com.example.data.DietaryTag
import com.example.data.PartyCategory
import com.example.data.PartyPlanEntity
import com.example.data.PartyTheme
import com.example.data.PriceTier
import com.example.data.ProposedLineItem
import com.example.data.SampleCatalog
import com.example.data.SwapSuggestion
import kotlin.math.ceil
import kotlin.math.max

data class AgentResponse(
    val message: String,
    val reasoningBadge: String,
    val proposal: AgentProposal? = null,
    val updatedPlan: PartyPlanEntity? = null,
    val quickReplies: List<String> = emptyList(),
)

object ProposalCodec {
    fun encode(proposal: AgentProposal): String {
        val header = "${proposal.action.name}::${proposal.title.replace("::", " ").replace("|", " ")}"
        val rows = proposal.lines.joinToString("|") { line ->
            listOf(
                line.itemId,
                line.quantity.toString(),
                line.reason.replace(";", ",").replace("|", " "),
                if (line.isSwap) "1" else "0",
                line.savingsVsOriginal.toString(),
            ).joinToString(";")
        }
        return "$header::$rows"
    }

    fun decode(payload: String?): AgentProposal? {
        if (payload.isNullOrBlank()) return null
        val parts = payload.split("::", limit = 3)
        if (parts.size < 3) return null
        val action = AgentProposalAction.entries.firstOrNull { it.name == parts[0] } ?: return null
        val title = parts[1]
        val lines = parts[2].split("|").mapNotNull { row ->
            val cols = row.split(";")
            if (cols.size < 4) return@mapNotNull null
            val item = SampleCatalog.getById(cols[0]) ?: return@mapNotNull null
            val qty = cols[1].toIntOrNull() ?: return@mapNotNull null
            val reason = cols[2]
            val isSwap = cols[3] == "1"
            val savings = cols.getOrNull(4)?.toDoubleOrNull() ?: 0.0
            ProposedLineItem(
                itemId = item.id,
                name = item.name,
                quantity = qty,
                unitPrice = item.price,
                category = item.category,
                reason = reason,
                isSwap = isSwap,
                savingsVsOriginal = savings,
            )
        }
        if (lines.isEmpty()) return null
        return AgentProposal(action = action, title = title, lines = lines)
    }

    fun encodeQuickReplies(replies: List<String>): String? =
        if (replies.isEmpty()) null else replies.joinToString("||")

    fun decodeQuickReplies(payload: String?): List<String> =
        payload?.split("||")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
}

object PartyAgentEngine {

    fun createWelcomeMessage(plan: PartyPlanEntity): AgentMessageEntity {
        val kit = SampleCatalog.curatedKits.firstOrNull { it.theme == plan.theme }
            ?: SampleCatalog.curatedKits.first()
        val lines = kit.itemQuantities.entries.take(7).mapNotNull { (id, qty) ->
            val item = SampleCatalog.getById(id) ?: return@mapNotNull null
            ProposedLineItem(
                itemId = id,
                name = item.name,
                quantity = qty,
                unitPrice = item.price,
                category = item.category,
                reason = "Scaled for ${plan.guestCount} guests",
            )
        }
        val proposal = AgentProposal(
            action = AgentProposalAction.REPLACE_BUNDLE,
            title = "${plan.theme.label} Starter Bundle",
            lines = lines,
        )
        return AgentMessageEntity(
            isUser = false,
            text = "Welcome to Confetti! I'm your built-in party shopping agent — everything runs locally using our ${SampleCatalog.items.size}-item sample catalog (no API key needed).\n\nTell me your guest count, theme, budget, or dietary needs and I'll build a smart shopping list you can tweak or add in one tap.",
            reasoningBadge = "${SampleCatalog.items.size} catalog items • 100% offline",
            proposalPayload = ProposalCodec.encode(proposal),
            quickRepliesPayload = ProposalCodec.encodeQuickReplies(
                listOf(
                    "Plan a tropical birthday for 16 under $180 with vegan options",
                    "Cozy grazing dinner for 10 under $140",
                    "Backyard BBQ for 20 on a budget",
                    "What am I missing?",
                )
            ),
        )
    }

    fun recommendedQuantity(item: CatalogItem, guests: Int): Int {
        if (guests <= 0) return 1
        val safeUnits = ceil(guests.toDouble() / max(1, item.servingsPerUnit).toDouble()).toInt()
        return max(1, safeUnits)
    }

    fun processQuery(
        input: String,
        activePlan: PartyPlanEntity,
        cart: List<CartItemEntity>,
    ): AgentResponse {
        val q = input.lowercase().trim()
        val parsedGuests = parseGuestCount(q)
        val parsedBudget = parseBudget(q)
        val parsedTheme = parseTheme(q)
        val parsedDietary = parseDietary(q)

        val mergedGuests = parsedGuests ?: activePlan.guestCount
        val mergedBudget = parsedBudget ?: activePlan.budget
        val mergedTheme = parsedTheme ?: activePlan.theme
        val mergedDietary = if (parsedDietary.isNotEmpty()) {
            activePlan.dietaryTags + parsedDietary
        } else {
            activePlan.dietaryTags
        }

        // 1. Checklist / Missing essentials audit
        if (q.contains("miss") || q.contains("audit") || q.contains("check") || q.contains("forgot") || q.contains("gap")) {
            return buildChecklistAudit(activePlan.copy(guestCount = mergedGuests, budget = mergedBudget), cart)
        }

        // 2. Cut cost / Budget swaps
        if (q.contains("cheap") || q.contains("save") || q.contains("cut cost") || q.contains("lower") || q.contains("budget swap") || q.contains("less expensive")) {
            val target = parsedBudget ?: (activePlan.budget * 0.85)
            return buildBudgetSwapResponse(activePlan.copy(budget = target), cart)
        }

        // 3. Upgrade / Boutique swaps
        if (q.contains("upgrade") || q.contains("fancy") || q.contains("premium") || q.contains("elevate") || q.contains("upscale")) {
            return buildUpgradeResponse(activePlan, cart)
        }

        // 4. Add specific item / category requests
        val isAddRequest = q.startsWith("add ") || q.contains("need more") || q.contains("include ") ||
            q.contains("bring ") || q.contains("want some") ||
            (parsedTheme == null && parsedGuests == null && parsedBudget == null && containsCatalogKeyword(q))
        if (isAddRequest && !q.contains("plan ") && !q.contains("party for") && !q.contains("throw a")) {
            return buildAddItemResponse(q, activePlan.copy(guestCount = mergedGuests, dietaryCsv = mergedDietary.joinToString(",") { it.name }))
        }

        // 5. Full party plan generation (theme, guests, budget, dietary, or explicit "plan")
        val isPlanIntent = q.contains("plan") || q.contains("party") || q.contains("throw") ||
            q.contains("build") || q.contains("bundle") || q.contains("menu") ||
            parsedTheme != null || parsedGuests != null || parsedBudget != null || parsedDietary.isNotEmpty()
        if (isPlanIntent) {
            val nextPlan = activePlan.copy(
                title = buildPlanTitle(mergedTheme, mergedGuests),
                themeId = mergedTheme.id,
                guestCount = mergedGuests,
                budget = mergedBudget,
                dietaryCsv = mergedDietary.joinToString(",") { it.name },
                updatedAt = System.currentTimeMillis(),
            )
            return buildFullPlanResponse(nextPlan, budgetFocus = q.contains("budget") || q.contains("cheap"))
        }

        // 6. Fallback helpful overview
        val cartTotal = cart.sumOf { (SampleCatalog.getById(it.itemId)?.price ?: 0.0) * it.quantity }
        return AgentResponse(
            message = "I currently have **${activePlan.title}** active for **${activePlan.guestCount} guests** (target ${SampleCatalog.formatMoney(activePlan.budget)}). Your cart has ${cart.sumOf { it.quantity }} items totaling ${SampleCatalog.formatExactMoney(cartTotal)}.\n\nTry asking me to plan a full themed bundle, add mocktails or games, swap for cheaper alternatives, or check what essentials are missing.",
            reasoningBadge = "Local guide • ${SampleCatalog.items.size} items ready",
            quickReplies = listOf(
                "What am I missing?",
                "Swap to save money",
                "Add mocktails and ice",
                "Add games & confetti",
            ),
        )
    }

    fun buildFullPlanResponse(
        plan: PartyPlanEntity,
        budgetFocus: Boolean = false,
    ): AgentResponse {
        val guests = plan.guestCount.coerceIn(2, 60)
        val budget = plan.budget.coerceAtLeast(35.0)
        val dietary = plan.dietaryTags

        val selected = mutableListOf<ProposedLineItem>()
        val usedIds = mutableSetOf<String>()

        fun pickBest(
            category: PartyCategory,
            extraFilter: (CatalogItem) -> Boolean = { true },
            reasonPrefix: String,
        ): ProposedLineItem? {
            val candidates = SampleCatalog.items
                .filter { it.category == category && it.id !in usedIds && extraFilter(it) }
                .filter { item ->
                    if (category == PartyCategory.FOOD || category == PartyCategory.DRINKS) {
                        dietary.all { tag -> tag in item.dietaryTags }
                    } else true
                }
            if (candidates.isEmpty()) return null

            val scored = candidates.sortedByDescending { item ->
                var score = 0
                if (plan.themeId in item.themeIds) score += 20
                if (item.isEssential) score += 10
                if (budgetFocus && item.tier == PriceTier.BUDGET) score += 15
                if (!budgetFocus && item.tier == PriceTier.STANDARD) score += 8
                if (!budgetFocus && budget / guests >= 13.0 && item.tier == PriceTier.PREMIUM) score += 9
                // Penalize oversized cost per item
                val estTotal = item.price * recommendedQuantity(item, guests)
                if (estTotal > budget * 0.25) score -= 12
                score
            }

            val chosen = scored.first()
            val qty = recommendedQuantity(chosen, guests)
            usedIds.add(chosen.id)
            return ProposedLineItem(
                itemId = chosen.id,
                name = chosen.name,
                quantity = qty,
                unitPrice = chosen.price,
                category = chosen.category,
                reason = "$reasonPrefix • ${qty * chosen.servingsPerUnit} servings",
            )
        }

        // Core essentials first
        pickBest(PartyCategory.FOOD, { it.isEssential || "dip" in it.keywords || "salsa" in it.keywords }, "Crowd starter")?.let { selected.add(it) }
        pickBest(PartyCategory.FOOD, { "chips" in it.keywords || "bread" in it.keywords || "crackers" in it.keywords }, "Dipper & crunch")?.let { selected.add(it) }
        pickBest(PartyCategory.DRINKS, { "mocktail" in it.keywords || "punch" in it.keywords || "lemonade" in it.keywords || "tea" in it.keywords }, "Signature drink")?.let { selected.add(it) }
        pickBest(PartyCategory.DRINKS, { "water" in it.keywords }, "Refreshment")?.let { selected.add(it) }
        pickBest(PartyCategory.DRINKS, { "ice" in it.keywords }, "Keep drinks chilled")?.let { selected.add(it) }
        pickBest(PartyCategory.TABLEWARE, { "plates" in it.keywords }, "1+ plate per guest")?.let { selected.add(it) }
        pickBest(PartyCategory.TABLEWARE, { "napkins" in it.keywords }, "Buffered napkin pack")?.let { selected.add(it) }
        pickBest(PartyCategory.TABLEWARE, { "cups" in it.keywords }, "Drinkware")?.let { selected.add(it) }
        pickBest(PartyCategory.DECOR, { true }, "${plan.theme.label} centerpiece")?.let { selected.add(it) }
        pickBest(PartyCategory.LIGHTING, { "cleanup" in it.keywords }, "Easy cleanup")?.let { selected.add(it) }

        // Optional delighters while staying under budget
        var currentTotal = selected.sumOf { it.lineTotal }
        val optionalCandidates = listOf(
            Triple(PartyCategory.FOOD, { i: CatalogItem -> "dessert" in i.keywords || "fruit" in i.keywords }, "Sweet finish"),
            Triple(PartyCategory.FOOD, { i: CatalogItem -> "skewers" in i.keywords || "tacos" in i.keywords || "sliders" in i.keywords || "cheese" in i.keywords }, "Hearty bite"),
            Triple(PartyCategory.LIGHTING, { i: CatalogItem -> "lights" in i.keywords }, "Evening glow"),
            Triple(PartyCategory.GAMES, { i: CatalogItem -> true }, "Party energy"),
            Triple(PartyCategory.DECOR, { i: CatalogItem -> true }, "Extra flair"),
        )
        for ((cat, filter, reason) in optionalCandidates) {
            val pick = pickBest(cat, filter, reason) ?: continue
            if (currentTotal + pick.lineTotal <= budget) {
                selected.add(pick)
                currentTotal += pick.lineTotal
            }
        }

        // If still over budget, auto-downgrade pricier items using catalog alternatives
        var autoSavings = 0.0
        for (i in selected.indices) {
            if (selected.sumOf { it.lineTotal } <= budget) break
            val line = selected[i]
            val item = SampleCatalog.getById(line.itemId) ?: continue
            val cheaper = item.alternativeIds
                .mapNotNull { SampleCatalog.getById(it) }
                .filter { alt ->
                    alt.category == item.category &&
                        (alt.category !in setOf(PartyCategory.FOOD, PartyCategory.DRINKS) || dietary.all { it in alt.dietaryTags })
                }
                .map { alt -> alt to recommendedQuantity(alt, guests) }
                .filter { (alt, qty) -> alt.price * qty < line.lineTotal - 0.50 }
                .minByOrNull { (alt, qty) -> alt.price * qty }

            if (cheaper != null) {
                val (alt, qty) = cheaper
                val saved = line.lineTotal - (alt.price * qty)
                autoSavings += saved
                selected[i] = ProposedLineItem(
                    itemId = alt.id,
                    name = alt.name,
                    quantity = qty,
                    unitPrice = alt.price,
                    category = alt.category,
                    reason = "Budget pick (saved ${SampleCatalog.formatExactMoney(saved)})",
                    isSwap = true,
                    savingsVsOriginal = saved,
                )
            }
        }

        val finalTotal = selected.sumOf { it.lineTotal }
        val perGuest = finalTotal / guests
        val dietaryNote = if (dietary.isNotEmpty()) {
            " Every food & drink pick is ${dietary.joinToString(", ") { it.label }}."
        } else ""
        val budgetStatus = if (finalTotal <= budget) {
            "Under your ${SampleCatalog.formatMoney(budget)} cap by ${SampleCatalog.formatExactMoney(budget - finalTotal)}!"
        } else {
            "Just ${SampleCatalog.formatExactMoney(finalTotal - budget)} over your ${SampleCatalog.formatMoney(budget)} cap — tap 'Swap to save' to trim."
        }
        val savingsNote = if (autoSavings > 0.1) " I automatically swapped in cheaper catalog options to save ${SampleCatalog.formatExactMoney(autoSavings)}." else ""

        val proposal = AgentProposal(
            action = AgentProposalAction.REPLACE_BUNDLE,
            title = "${plan.theme.label} for $guests",
            lines = selected,
        )

        return AgentResponse(
            message = "I built a **${plan.theme.label}** shopping plan for **$guests guests** totaling **${SampleCatalog.formatExactMoney(finalTotal)}** (${SampleCatalog.formatExactMoney(perGuest)}/guest). $budgetStatus$dietaryNote$savingsNote",
            reasoningBadge = "${selected.size} picks • ${guests} guests • ${if (finalTotal <= budget) "Within budget" else "Near budget"}",
            proposal = proposal,
            updatedPlan = plan,
            quickReplies = listOf(
                if (finalTotal > budget) "Make it cheaper" else "Upgrade tableware & drinks",
                "Add games & confetti",
                "What am I missing?",
                "Add fairy lights",
            ),
        )
    }

    fun computeBudgetSwaps(cart: List<CartItemEntity>, dietary: Set<DietaryTag>): List<SwapSuggestion> {
        return cart.mapNotNull { cartEntry ->
            val current = SampleCatalog.getById(cartEntry.itemId) ?: return@mapNotNull null
            val currentCost = current.price * cartEntry.quantity
            val bestAlt = current.alternativeIds
                .mapNotNull { SampleCatalog.getById(it) }
                .filter { alt ->
                    alt.category == current.category &&
                        (alt.category !in setOf(PartyCategory.FOOD, PartyCategory.DRINKS) || dietary.all { it in alt.dietaryTags })
                }
                .map { alt ->
                    val altQty = max(1, ceil((current.servingsPerUnit * cartEntry.quantity).toDouble() / max(1, alt.servingsPerUnit)).toInt())
                    val savings = currentCost - (alt.price * altQty)
                    Triple(alt, altQty, savings)
                }
                .filter { it.third >= 1.50 }
                .maxByOrNull { it.third } ?: return@mapNotNull null

            SwapSuggestion(
                currentItemId = current.id,
                currentName = current.name,
                replacementItemId = bestAlt.first.id,
                replacementName = bestAlt.first.name,
                quantity = bestAlt.second,
                totalSavings = bestAlt.third,
                reason = "Saves ${SampleCatalog.formatExactMoney(bestAlt.third)} for similar servings",
            )
        }.sortedByDescending { it.totalSavings }
    }

    fun computeChecklistGaps(cart: List<CartItemEntity>, plan: PartyPlanEntity): List<ChecklistGap> {
        val inCartItems = cart.mapNotNull { SampleCatalog.getById(it.itemId) }
        val gaps = mutableListOf<ChecklistGap>()
        val dietary = plan.dietaryTags

        fun hasMatch(predicate: (CatalogItem) -> Boolean): Boolean = inCartItems.any(predicate)

        fun pickFallback(cat: PartyCategory, predicate: (CatalogItem) -> Boolean): CatalogItem? =
            SampleCatalog.items.firstOrNull { item ->
                item.category == cat && predicate(item) &&
                    (cat !in setOf(PartyCategory.FOOD, PartyCategory.DRINKS) || dietary.all { it in item.dietaryTags })
            } ?: SampleCatalog.items.firstOrNull { it.category == cat && predicate(it) }

        if (!hasMatch { it.category == PartyCategory.DRINKS && "ice" in it.keywords }) {
            pickFallback(PartyCategory.DRINKS) { "ice" in it.keywords }?.let {
                gaps.add(ChecklistGap(PartyCategory.DRINKS, "No ice yet — drinks stay warm fast!", it.id, recommendedQuantity(it, plan.guestCount)))
            }
        }
        if (!hasMatch { it.category == PartyCategory.TABLEWARE && "plates" in it.keywords }) {
            pickFallback(PartyCategory.TABLEWARE) { "plates" in it.keywords }?.let {
                gaps.add(ChecklistGap(PartyCategory.TABLEWARE, "Missing plates for serving food.", it.id, recommendedQuantity(it, plan.guestCount)))
            }
        }
        if (!hasMatch { it.category == PartyCategory.TABLEWARE && "napkins" in it.keywords }) {
            pickFallback(PartyCategory.TABLEWARE) { "napkins" in it.keywords }?.let {
                gaps.add(ChecklistGap(PartyCategory.TABLEWARE, "Add napkins to handle drips and spills.", it.id, recommendedQuantity(it, plan.guestCount)))
            }
        }
        if (!hasMatch { it.category == PartyCategory.TABLEWARE && "cups" in it.keywords }) {
            pickFallback(PartyCategory.TABLEWARE) { "cups" in it.keywords }?.let {
                gaps.add(ChecklistGap(PartyCategory.TABLEWARE, "You'll need cups or tumblers for guests.", it.id, recommendedQuantity(it, plan.guestCount)))
            }
        }
        if (!hasMatch { it.category == PartyCategory.FOOD && "dessert" in it.keywords }) {
            pickFallback(PartyCategory.FOOD) { "dessert" in it.keywords }?.let {
                gaps.add(ChecklistGap(PartyCategory.FOOD, "No dessert on the list yet.", it.id, recommendedQuantity(it, plan.guestCount)))
            }
        }
        if (!hasMatch { it.category == PartyCategory.DECOR }) {
            pickFallback(PartyCategory.DECOR) { plan.themeId in it.themeIds }?.let {
                gaps.add(ChecklistGap(PartyCategory.DECOR, "No decor pieces picked for ${plan.theme.label}.", it.id, 1))
            }
        }
        if (!hasMatch { it.category == PartyCategory.LIGHTING && "cleanup" in it.keywords }) {
            pickFallback(PartyCategory.LIGHTING) { "cleanup" in it.keywords }?.let {
                gaps.add(ChecklistGap(PartyCategory.LIGHTING, "Add a cleanup kit to wrap up easily.", it.id, 1))
            }
        }
        return gaps
    }

    private fun buildBudgetSwapResponse(plan: PartyPlanEntity, cart: List<CartItemEntity>): AgentResponse {
        if (cart.isEmpty()) {
            return buildFullPlanResponse(plan, budgetFocus = true)
        }
        val swaps = computeBudgetSwaps(cart, plan.dietaryTags)
        if (swaps.isEmpty()) {
            return AgentResponse(
                message = "Your cart is already using our best-value options! You can still trim total spend by reducing quantities on extra decor or dessert.",
                reasoningBadge = "Already optimized",
                quickReplies = listOf("What am I missing?", "Show cheapest plan under $100", "Add budget snacks"),
            )
        }
        val totalSaved = swaps.sumOf { it.totalSavings }
        val lines = swaps.mapNotNull { swap ->
            val alt = SampleCatalog.getById(swap.replacementItemId) ?: return@mapNotNull null
            ProposedLineItem(
                itemId = alt.id,
                name = "${alt.name}",
                quantity = swap.quantity,
                unitPrice = alt.price,
                category = alt.category,
                reason = "Replaces ${swap.currentName} (-${SampleCatalog.formatExactMoney(swap.totalSavings)})",
                isSwap = true,
                savingsVsOriginal = swap.totalSavings,
            )
        }
        return AgentResponse(
            message = "I found **${swaps.size} smart catalog swaps** that trim **${SampleCatalog.formatExactMoney(totalSaved)}** from your cart without cutting guest servings.",
            reasoningBadge = "Save ${SampleCatalog.formatExactMoney(totalSaved)} • ${swaps.size} swaps",
            proposal = AgentProposal(
                action = AgentProposalAction.SWAPS,
                title = "Cost-Saving Swaps (-${SampleCatalog.formatExactMoney(totalSaved)})",
                lines = lines,
            ),
            quickReplies = listOf("What am I missing?", "Add budget snacks", "Reset to full plan"),
        )
    }

    private fun buildUpgradeResponse(plan: PartyPlanEntity, cart: List<CartItemEntity>): AgentResponse {
        val upgradeIds = listOf("food_mezze_board", "drink_citrus_spritz", "table_palm_plates", "decor_eucalyptus", "table_dispenser")
        val lines = upgradeIds.mapNotNull { id ->
            val item = SampleCatalog.getById(id) ?: return@mapNotNull null
            val already = cart.any { it.itemId == id }
            if (already) return@mapNotNull null
            ProposedLineItem(
                itemId = id,
                name = item.name,
                quantity = 1,
                unitPrice = item.price,
                category = item.category,
                reason = "Boutique upgrade for ${plan.theme.label}",
            )
        }.take(4)

        if (lines.isEmpty()) {
            return AgentResponse(
                message = "You're already stocked with our top boutique upgrades! Your table is going to look incredible.",
                reasoningBadge = "Premium picks loaded",
                quickReplies = listOf("What am I missing?", "Add fairy lights"),
            )
        }
        return AgentResponse(
            message = "Here are **${lines.size} boutique upgrades** from the catalog to elevate your **${plan.theme.label}** presentation.",
            reasoningBadge = "${lines.size} boutique picks",
            proposal = AgentProposal(
                action = AgentProposalAction.ADD_ITEMS,
                title = "Boutique Table Upgrades",
                lines = lines,
            ),
            quickReplies = listOf("Make it cheaper", "What am I missing?", "Add fairy lights"),
        )
    }

    private fun buildChecklistAudit(plan: PartyPlanEntity, cart: List<CartItemEntity>): AgentResponse {
        val gaps = computeChecklistGaps(cart, plan)
        if (gaps.isEmpty()) {
            return AgentResponse(
                message = "Your **${plan.theme.label}** cart looks complete! You have drinks, ice, plates, napkins, cups, dessert, decor, and cleanup covered for **${plan.guestCount} guests**.",
                reasoningBadge = "All essentials covered ✓",
                quickReplies = listOf("Make it cheaper", "Upgrade tableware & drinks", "Add games & confetti"),
            )
        }
        val lines = gaps.mapNotNull { gap ->
            val item = SampleCatalog.getById(gap.recommendedItemId) ?: return@mapNotNull null
            ProposedLineItem(
                itemId = item.id,
                name = item.name,
                quantity = gap.recommendedQty,
                unitPrice = item.price,
                category = item.category,
                reason = gap.missingNote,
            )
        }
        return AgentResponse(
            message = "I checked your cart against our party essentials list for **${plan.guestCount} guests** and spotted **${gaps.size} missing items**.",
            reasoningBadge = "${gaps.size} essentials missing",
            proposal = AgentProposal(
                action = AgentProposalAction.ADD_ITEMS,
                title = "Fill Missing Essentials",
                lines = lines,
            ),
            quickReplies = listOf("Make it cheaper", "Add games & confetti", "Plan a fresh bundle"),
        )
    }

    private fun buildAddItemResponse(q: String, plan: PartyPlanEntity): AgentResponse {
        val tokens = q.split(Regex("[^a-z0-9]+")).filter { it.length >= 3 && it !in stopWords }
        val matches = SampleCatalog.items
            .map { item ->
                var score = 0
                val nameL = item.name.lowercase()
                val descL = item.description.lowercase()
                tokens.forEach { tok ->
                    if (tok in item.keywords) score += 8
                    if (nameL.contains(tok)) score += 6
                    if (descL.contains(tok)) score += 2
                    if (item.category.label.lowercase().contains(tok)) score += 4
                }
                if (plan.themeId in item.themeIds) score += 2
                item to score
            }
            .filter { it.second >= 4 }
            .sortedByDescending { it.second }
            .take(4)
            .map { (item, _) ->
                val qty = recommendedQuantity(item, plan.guestCount)
                ProposedLineItem(
                    itemId = item.id,
                    name = item.name,
                    quantity = qty,
                    unitPrice = item.price,
                    category = item.category,
                    reason = "Matched request • ${qty * item.servingsPerUnit} servings",
                )
            }

        if (matches.isEmpty()) {
            return AgentResponse(
                message = "I didn't find an exact catalog match for that item, so try browsing the Catalog tab or asking for categories like **mocktails, tacos, cake, balloons, games, plates, or fairy lights**.",
                reasoningBadge = "0 exact matches",
                quickReplies = listOf("Add mocktails and ice", "Add games & confetti", "Add fairy lights", "Add hummus and chips"),
            )
        }
        return AgentResponse(
            message = "I matched **${matches.size} items** from our sample catalog and sized each quantity for **${plan.guestCount} guests**.",
            reasoningBadge = "${matches.size} matches • ${plan.guestCount} guests",
            proposal = AgentProposal(
                action = AgentProposalAction.ADD_ITEMS,
                title = "Suggested Add-Ons",
                lines = matches,
            ),
            quickReplies = listOf("What am I missing?", "Make it cheaper", "Upgrade tableware & drinks"),
        )
    }

    private fun parseGuestCount(q: String): Int? {
        val patterns = listOf(
            Regex("""(\d{1,2})\s*(?:guests?|people|ppl|friends?|adults?|kids?)"""),
            Regex("""for\s+(\d{1,2})(?:\s|$|,|\.)"""),
        )
        for (p in patterns) {
            val match = p.find(q)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (match != null && match in 2..60) return match
        }
        return null
    }

    private fun parseBudget(q: String): Double? {
        val patterns = listOf(
            Regex("""\$\s*(\d{2,4}(?:\.\d{1,2})?)"""),
            Regex("""(?:under|budget|max|around|within)\s*\$?\s*(\d{2,4})"""),
        )
        for (p in patterns) {
            val value = p.find(q)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            if (value != null && value in 25.0..2000.0) return value
        }
        return null
    }

    private fun parseTheme(q: String): PartyTheme? = when {
        q.contains("tropical") || q.contains("fiesta") || q.contains("luau") || q.contains("mango") || q.contains("summer") -> PartyTheme.TROPICAL_FIESTA
        q.contains("rooftop") || q.contains("cocktail") || q.contains("soir") || q.contains("spritz") -> PartyTheme.ROOFTOP_DINNER
        q.contains("cozy") || q.contains("grazing") || q.contains("cheese") || q.contains("candle") || q.contains("dinner") -> PartyTheme.COZY_GRAZING
        q.contains("bbq") || q.contains("barbecue") || q.contains("backyard") || q.contains("grill") || q.contains("yard") -> PartyTheme.BACKYARD_BBQ
        q.contains("game") || q.contains("trivia") || q.contains("movie") -> PartyTheme.GAME_NIGHT
        q.contains("birthday") || q.contains("bday") || q.contains("cake") || q.contains("confetti") -> PartyTheme.BIRTHDAY_BASH
        else -> null
    }

    private fun parseDietary(q: String): Set<DietaryTag> {
        val out = mutableSetOf<DietaryTag>()
        if (q.contains("vegan") || q.contains("plant-based") || q.contains("plant based")) out.add(DietaryTag.VEGAN)
        if (q.contains("vegetarian") || q.contains("veggie only")) out.add(DietaryTag.VEGETARIAN)
        if (q.contains("gluten-free") || q.contains("gluten free") || Regex("""\bgf\b""").containsMatchIn(q)) out.add(DietaryTag.GLUTEN_FREE)
        if (q.contains("nut-free") || q.contains("nut free") || q.contains("no nuts")) out.add(DietaryTag.NUT_FREE)
        if (q.contains("dairy-free") || q.contains("dairy free") || q.contains("no dairy")) out.add(DietaryTag.DAIRY_FREE)
        if (q.contains("non-alcoholic") || q.contains("zero proof") || q.contains("mocktail") || q.contains("alcohol free")) out.add(DietaryTag.NON_ALCOHOLIC)
        return out
    }

    private fun containsCatalogKeyword(q: String): Boolean {
        val words = q.split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }
        return SampleCatalog.items.any { item ->
            words.any { it in item.keywords }
        }
    }

    private fun buildPlanTitle(theme: PartyTheme, guests: Int): String =
        "${theme.label} ($guests)"

    private val stopWords = setOf(
        "add", "some", "more", "the", "for", "and", "with", "need", "want", "please",
        "party", "plan", "can", "you", "get", "put", "buy", "bring", "include", "into", "cart",
    )
}
