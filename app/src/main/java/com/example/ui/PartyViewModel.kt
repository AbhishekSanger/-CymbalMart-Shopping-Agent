package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.agent.PartyAgentEngine
import com.example.agent.ProposalCodec
import com.example.data.AgentMessageEntity
import com.example.data.AgentProposal
import com.example.data.AgentProposalAction
import com.example.data.AppDatabase
import com.example.data.CartItemEntity
import com.example.data.CatalogItem
import com.example.data.ChecklistGap
import com.example.data.DietaryTag
import com.example.data.PartyCategory
import com.example.data.PartyKit
import com.example.data.PartyPlanEntity
import com.example.data.PartyRepository
import com.example.data.PartyTheme
import com.example.data.SampleCatalog
import com.example.data.SwapSuggestion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class AppTab(val label: String) {
    AGENT("Agent"),
    PLAN("Plan"),
    CATALOG("Catalog"),
    CART("Cart"),
}

enum class CatalogSort(val label: String) {
    FEATURED("Featured"),
    PRICE_LOW("Lowest $"),
    SERVINGS("Most Servings"),
}

enum class CartGrouping(val label: String) {
    AISLE("By Aisle"),
    CATEGORY("By Category"),
}

data class CartDisplayRow(
    val entity: CartItemEntity,
    val item: CatalogItem,
) {
    val lineTotal: Double get() = item.price * entity.quantity
}

data class PartyUiState(
    val activeTab: AppTab = AppTab.AGENT,
    val activePlan: PartyPlanEntity = PartyPlanEntity(
        title = "Summer Rooftop Soirée",
        themeId = PartyTheme.ROOFTOP_DINNER.id,
        guestCount = 12,
        budget = 165.0,
        dietaryCsv = DietaryTag.NON_ALCOHOLIC.name,
        isActive = true,
    ),
    val savedPlans: List<PartyPlanEntity> = emptyList(),
    val messages: List<AgentMessageEntity> = emptyList(),
    val isAgentThinking: Boolean = false,
    val cartEntities: List<CartItemEntity> = emptyList(),
    val cartRows: List<CartDisplayRow> = emptyList(),
    val cartSubtotal: Double = 0.0,
    val cartItemCount: Int = 0,
    val cartCheckedCount: Int = 0,
    val categoryTotals: Map<PartyCategory, Double> = emptyMap(),
    val budgetSwaps: List<SwapSuggestion> = emptyList(),
    val checklistGaps: List<ChecklistGap> = emptyList(),
    val searchQuery: String = "",
    val selectedCategory: PartyCategory? = null,
    val selectedDietaryFilters: Set<DietaryTag> = emptySet(),
    val catalogSort: CatalogSort = CatalogSort.FEATURED,
    val cartGrouping: CartGrouping = CartGrouping.AISLE,
    val selectedDetailItem: CatalogItem? = null,
) {
    val cartQtyById: Map<String, Int> get() = cartRows.associate { it.item.id to it.entity.quantity }
    val perGuestCost: Double get() = if (activePlan.guestCount > 0) cartSubtotal / activePlan.guestCount else 0.0
    val budgetRemaining: Double get() = activePlan.budget - cartSubtotal
    val isOverBudget: Boolean get() = cartSubtotal > activePlan.budget + 0.01

    val filteredCatalog: List<CatalogItem>
        get() {
            val q = searchQuery.trim().lowercase()
            val filtered = SampleCatalog.items.filter { item ->
                val matchesCat = selectedCategory == null || item.category == selectedCategory
                val matchesDiet = selectedDietaryFilters.all { tag -> tag in item.dietaryTags }
                val matchesQuery = q.isEmpty() ||
                    item.name.lowercase().contains(q) ||
                    item.description.lowercase().contains(q) ||
                    item.keywords.any { it.contains(q) } ||
                    item.aisle.label.lowercase().contains(q)
                matchesCat && matchesDiet && matchesQuery
            }
            return when (catalogSort) {
                CatalogSort.FEATURED -> filtered.sortedByDescending { item ->
                    (if (activePlan.themeId in item.themeIds) 10 else 0) + (if (item.isEssential) 5 else 0)
                }
                CatalogSort.PRICE_LOW -> filtered.sortedBy { it.price }
                CatalogSort.SERVINGS -> filtered.sortedByDescending { it.servingsPerUnit }
            }
        }
}

private data class LocalUiFilterState(
    val activeTab: AppTab = AppTab.AGENT,
    val isAgentThinking: Boolean = false,
    val searchQuery: String = "",
    val selectedCategory: PartyCategory? = null,
    val selectedDietaryFilters: Set<DietaryTag> = emptySet(),
    val catalogSort: CatalogSort = CatalogSort.FEATURED,
    val cartGrouping: CartGrouping = CartGrouping.AISLE,
    val selectedDetailItem: CatalogItem? = null,
)

class PartyViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = PartyRepository(AppDatabase.getInstance(application))
    private val localState = MutableStateFlow(LocalUiFilterState())

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    val uiState: StateFlow<PartyUiState> = combine(
        repository.activePlanFlow,
        repository.plansFlow,
        repository.messagesFlow,
        repository.cartFlow,
        localState,
    ) { activePlan, allPlans, messages, cart, ui ->
        val plan = activePlan ?: PartyPlanEntity(
            title = "Summer Rooftop Soirée",
            themeId = PartyTheme.ROOFTOP_DINNER.id,
            guestCount = 12,
            budget = 165.0,
            dietaryCsv = DietaryTag.NON_ALCOHOLIC.name,
            isActive = true,
        )
        val rows = cart.mapNotNull { entity ->
            SampleCatalog.getById(entity.itemId)?.let { item -> CartDisplayRow(entity, item) }
        }
        val subtotal = rows.sumOf { it.lineTotal }
        val categoryTotals = rows.groupBy { it.item.category }
            .mapValues { (_, list) -> list.sumOf { it.lineTotal } }

        PartyUiState(
            activeTab = ui.activeTab,
            activePlan = plan,
            savedPlans = allPlans,
            messages = messages,
            isAgentThinking = ui.isAgentThinking,
            cartEntities = cart,
            cartRows = rows,
            cartSubtotal = subtotal,
            cartItemCount = rows.sumOf { it.entity.quantity },
            cartCheckedCount = rows.count { it.entity.isChecked },
            categoryTotals = categoryTotals,
            budgetSwaps = PartyAgentEngine.computeBudgetSwaps(cart, plan.dietaryTags),
            checklistGaps = PartyAgentEngine.computeChecklistGaps(cart, plan),
            searchQuery = ui.searchQuery,
            selectedCategory = ui.selectedCategory,
            selectedDietaryFilters = ui.selectedDietaryFilters,
            catalogSort = ui.catalogSort,
            cartGrouping = ui.cartGrouping,
            selectedDetailItem = ui.selectedDetailItem,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = PartyUiState(),
    )

    init {
        viewModelScope.launch {
            repository.seedDefaultsIfEmpty { plan ->
                PartyAgentEngine.createWelcomeMessage(plan)
            }
        }
    }

    fun selectTab(tab: AppTab) {
        localState.value = localState.value.copy(activeTab = tab)
    }

    fun sendAgentMessage(rawText: String) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return
        val snapshot = uiState.value

        viewModelScope.launch {
            localState.value = localState.value.copy(isAgentThinking = true, activeTab = AppTab.AGENT)
            repository.addMessage(AgentMessageEntity(isUser = true, text = trimmed))
            delay(280) // Brief tactile pacing so the response feels conversational
            val response = PartyAgentEngine.processQuery(
                input = trimmed,
                activePlan = snapshot.activePlan,
                cart = snapshot.cartEntities,
            )
            response.updatedPlan?.let { updated ->
                repository.saveAndActivatePlan(updated)
            }
            repository.addMessage(
                AgentMessageEntity(
                    isUser = false,
                    text = response.message,
                    reasoningBadge = response.reasoningBadge,
                    proposalPayload = response.proposal?.let { ProposalCodec.encode(it) },
                    quickRepliesPayload = ProposalCodec.encodeQuickReplies(response.quickReplies),
                )
            )
            localState.value = localState.value.copy(isAgentThinking = false)
        }
    }

    fun applyProposal(proposal: AgentProposal) {
        viewModelScope.launch {
            when (proposal.action) {
                AgentProposalAction.REPLACE_BUNDLE -> {
                    val map = proposal.lines.associate { it.itemId to it.quantity }
                    repository.replaceCart(map)
                    _snackbarEvents.tryEmit("Loaded ${proposal.lines.size} items into your cart")
                }
                AgentProposalAction.ADD_ITEMS -> {
                    val map = proposal.lines.associate { it.itemId to it.quantity }
                    repository.addBatchToCart(map)
                    _snackbarEvents.tryEmit("Added ${proposal.lines.size} items to your cart")
                }
                AgentProposalAction.SWAPS -> {
                    val swaps = uiState.value.budgetSwaps
                    if (swaps.isNotEmpty()) {
                        swaps.forEach { swap ->
                            repository.applySwap(swap.currentItemId, swap.replacementItemId, swap.quantity)
                        }
                        val saved = swaps.sumOf { it.totalSavings }
                        _snackbarEvents.tryEmit("Applied ${swaps.size} swaps • saved ${SampleCatalog.formatExactMoney(saved)}")
                    } else {
                        val map = proposal.lines.associate { it.itemId to it.quantity }
                        repository.addBatchToCart(map)
                        _snackbarEvents.tryEmit("Added swapped items to cart")
                    }
                }
            }
        }
    }

    fun applySwap(swap: SwapSuggestion) {
        viewModelScope.launch {
            repository.applySwap(swap.currentItemId, swap.replacementItemId, swap.quantity)
            _snackbarEvents.tryEmit("Swapped to ${swap.replacementName} (-${SampleCatalog.formatExactMoney(swap.totalSavings)})")
        }
    }

    fun addSingleItem(itemId: String, qty: Int = 1) {
        val item = SampleCatalog.getById(itemId) ?: return
        viewModelScope.launch {
            repository.incrementCartItem(itemId, qty)
            _snackbarEvents.tryEmit("Added ${item.name} to cart")
        }
    }

    fun updateCartQuantity(itemId: String, delta: Int) {
        viewModelScope.launch {
            repository.incrementCartItem(itemId, delta)
        }
    }

    fun toggleCartChecked(itemId: String, checked: Boolean) {
        viewModelScope.launch {
            repository.toggleCartChecked(itemId, checked)
        }
    }

    fun clearCart() {
        viewModelScope.launch {
            repository.clearCart()
            _snackbarEvents.tryEmit("Cart cleared")
        }
    }

    fun updatePlanParameters(
        theme: PartyTheme? = null,
        guests: Int? = null,
        budget: Double? = null,
        toggleDietary: DietaryTag? = null,
        title: String? = null,
    ) {
        val current = uiState.value.activePlan
        val nextTheme = theme ?: current.theme
        val nextGuests = (guests ?: current.guestCount).coerceIn(2, 60)
        val nextBudget = (budget ?: current.budget).coerceIn(40.0, 1000.0)
        val nextDietary = if (toggleDietary != null) {
            val mutable = current.dietaryTags.toMutableSet()
            if (toggleDietary in mutable) mutable.remove(toggleDietary) else mutable.add(toggleDietary)
            mutable
        } else {
            current.dietaryTags
        }
        val nextTitle = title ?: if (theme != null && theme != current.theme) {
            "${nextTheme.label} ($nextGuests)"
        } else {
            current.title
        }
        viewModelScope.launch {
            repository.saveAndActivatePlan(
                current.copy(
                    title = nextTitle,
                    themeId = nextTheme.id,
                    guestCount = nextGuests,
                    budget = nextBudget,
                    dietaryCsv = nextDietary.joinToString(",") { it.name },
                )
            )
        }
    }

    fun saveNewPlanCopy(title: String) {
        val current = uiState.value.activePlan
        viewModelScope.launch {
            repository.saveAndActivatePlan(
                PartyPlanEntity(
                    title = title.ifBlank { "${current.theme.label} (${current.guestCount})" },
                    themeId = current.themeId,
                    guestCount = current.guestCount,
                    budget = current.budget,
                    dietaryCsv = current.dietaryCsv,
                    isActive = true,
                )
            )
            _snackbarEvents.tryEmit("Saved party blueprint")
        }
    }

    fun activatePlan(planId: Long) {
        viewModelScope.launch {
            repository.activatePlan(planId)
            _snackbarEvents.tryEmit("Switched active party plan")
        }
    }

    fun deletePlan(planId: Long) {
        viewModelScope.launch {
            repository.deletePlan(planId)
        }
    }

    fun loadCuratedKit(kit: PartyKit) {
        viewModelScope.launch {
            repository.saveAndActivatePlan(
                PartyPlanEntity(
                    id = uiState.value.activePlan.id,
                    title = kit.title,
                    themeId = kit.theme.id,
                    guestCount = kit.guests,
                    budget = kit.targetBudget,
                    dietaryCsv = uiState.value.activePlan.dietaryCsv,
                    isActive = true,
                )
            )
            repository.replaceCart(kit.itemQuantities)
            _snackbarEvents.tryEmit("Loaded ${kit.title} (${kit.itemQuantities.size} items)")
            localState.value = localState.value.copy(activeTab = AppTab.CART)
        }
    }

    fun runAgentOptimizationFromPlan() {
        val plan = uiState.value.activePlan
        val dietText = if (plan.dietaryTags.isNotEmpty()) {
            " with ${plan.dietaryTags.joinToString(", ") { it.label }} options"
        } else ""
        sendAgentMessage("Plan a ${plan.theme.label} party for ${plan.guestCount} guests under ${SampleCatalog.formatMoney(plan.budget)}$dietText")
    }

    fun resetConversation() {
        viewModelScope.launch {
            repository.resetConversation()
            val plan = repository.getActivePlan() ?: uiState.value.activePlan
            repository.addMessage(PartyAgentEngine.createWelcomeMessage(plan))
            _snackbarEvents.tryEmit("Started a fresh planning chat")
        }
    }

    fun setSearchQuery(query: String) {
        localState.value = localState.value.copy(searchQuery = query)
    }

    fun selectCategory(category: PartyCategory?) {
        localState.value = localState.value.copy(
            selectedCategory = if (localState.value.selectedCategory == category) null else category
        )
    }

    fun toggleCatalogDietary(tag: DietaryTag) {
        val current = localState.value.selectedDietaryFilters.toMutableSet()
        if (tag in current) current.remove(tag) else current.add(tag)
        localState.value = localState.value.copy(selectedDietaryFilters = current)
    }

    fun clearCatalogFilters() {
        localState.value = localState.value.copy(
            searchQuery = "",
            selectedCategory = null,
            selectedDietaryFilters = emptySet(),
        )
    }

    fun setCatalogSort(sort: CatalogSort) {
        localState.value = localState.value.copy(catalogSort = sort)
    }

    fun setCartGrouping(grouping: CartGrouping) {
        localState.value = localState.value.copy(cartGrouping = grouping)
    }

    fun openItemDetail(item: CatalogItem?) {
        localState.value = localState.value.copy(selectedDetailItem = item)
    }

    fun buildShareableShoppingList(): String {
        val state = uiState.value
        val sb = StringBuilder()
        sb.appendLine("🎉 ${state.activePlan.title} Shopping List")
        sb.appendLine("${state.activePlan.guestCount} guests • Target ${SampleCatalog.formatMoney(state.activePlan.budget)}")
        sb.appendLine()
        val grouped = state.cartRows.groupBy { it.item.aisle }.toSortedMap(compareBy { it.sortOrder })
        grouped.forEach { (aisle, rows) ->
            sb.appendLine("— ${aisle.label} —")
            rows.forEach { row ->
                val mark = if (row.entity.isChecked) "[x]" else "[ ]"
                sb.appendLine("$mark ${row.entity.quantity}× ${row.item.name} (${SampleCatalog.formatExactMoney(row.lineTotal)})")
            }
            sb.appendLine()
        }
        sb.appendLine("Estimated Subtotal: ${SampleCatalog.formatExactMoney(state.cartSubtotal)}")
        sb.appendLine("Per Guest: ${SampleCatalog.formatExactMoney(state.perGuestCost)}")
        return sb.toString().trim()
    }
}
