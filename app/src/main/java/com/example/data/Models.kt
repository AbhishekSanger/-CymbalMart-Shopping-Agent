package com.example.data

import androidx.annotation.DrawableRes
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.R

enum class PartyCategory(val label: String, val shortLabel: String) {
    FOOD("Food & Bites", "Food"),
    DRINKS("Drinks & Ice", "Drinks"),
    TABLEWARE("Tableware", "Tableware"),
    DECOR("Decor & Balloons", "Decor"),
    GAMES("Games & Favors", "Games"),
    LIGHTING("Lighting & Cleanup", "Ambience"),
}

enum class StoreAisle(val label: String, val sortOrder: Int) {
    PRODUCE("Fresh Produce", 1),
    DELI_BAKERY("Deli & Bakery", 2),
    SNACKS("Chips & Snacks", 3),
    BEVERAGES("Beverage Aisle", 4),
    FROZEN("Ice & Frozen", 5),
    PARTY_SUPPLIES("Party Supplies", 6),
    HOME_DECOR("Candles & Home", 7),
}

enum class DietaryTag(val label: String, val shortLabel: String) {
    VEGETARIAN("Vegetarian", "Veg"),
    VEGAN("Vegan", "Vegan"),
    GLUTEN_FREE("Gluten-Free", "GF"),
    NUT_FREE("Nut-Free", "Nut-Free"),
    DAIRY_FREE("Dairy-Free", "DF"),
    NON_ALCOHOLIC("Zero-Proof", "0%"),
}

enum class PriceTier(val label: String) {
    BUDGET("Budget"),
    STANDARD("Standard"),
    PREMIUM("Boutique"),
}

enum class PartyTheme(
    val id: String,
    val label: String,
    val tagline: String,
    val defaultGuests: Int,
    val defaultBudget: Double,
    @param:DrawableRes val imageRes: Int,
) {
    ROOFTOP_DINNER(
        id = "rooftop_dinner",
        label = "Rooftop Soirée",
        tagline = "Golden-hour dips, citrus spritz & brass tapers",
        defaultGuests = 12,
        defaultBudget = 165.0,
        imageRes = R.drawable.img_hero_party,
    ),
    TROPICAL_FIESTA(
        id = "tropical_fiesta",
        label = "Tropical Fiesta",
        tagline = "Mango salsa, lime punch & bright paper fans",
        defaultGuests = 16,
        defaultBudget = 180.0,
        imageRes = R.drawable.img_theme_tropical,
    ),
    COZY_GRAZING(
        id = "cozy_grazing",
        label = "Cozy Grazing",
        tagline = "Warm candlelight, artisan board & fairy lights",
        defaultGuests = 10,
        defaultBudget = 155.0,
        imageRes = R.drawable.img_theme_cozy,
    ),
    BIRTHDAY_BASH(
        id = "birthday_bash",
        label = "Birthday Bash",
        tagline = "Confetti cake, matte balloons & terrazzo table",
        defaultGuests = 14,
        defaultBudget = 175.0,
        imageRes = R.drawable.img_theme_birthday,
    ),
    GAME_NIGHT(
        id = "game_night",
        label = "Game Night",
        tagline = "Finger foods, trivia cards & zero-mess platters",
        defaultGuests = 8,
        defaultBudget = 95.0,
        imageRes = R.drawable.img_theme_cozy,
    ),
    BACKYARD_BBQ(
        id = "backyard_bbq",
        label = "Backyard BBQ",
        tagline = "Skewers, iced tea, lanterns & lawn games",
        defaultGuests = 20,
        defaultBudget = 220.0,
        imageRes = R.drawable.img_hero_party,
    );

    companion object {
        fun fromId(id: String): PartyTheme =
            entries.firstOrNull { it.id == id } ?: BIRTHDAY_BASH
    }
}

data class CatalogItem(
    val id: String,
    val name: String,
    val description: String,
    val category: PartyCategory,
    val aisle: StoreAisle,
    val price: Double,
    val unitLabel: String,
    val servingsPerUnit: Int,
    val tier: PriceTier,
    val dietaryTags: Set<DietaryTag> = emptySet(),
    val themeIds: Set<String> = emptySet(),
    val keywords: Set<String> = emptySet(),
    val isEssential: Boolean = false,
    val alternativeIds: List<String> = emptyList(),
)

data class PartyKit(
    val id: String,
    val title: String,
    val subtitle: String,
    val theme: PartyTheme,
    val guests: Int,
    val targetBudget: Double,
    val itemQuantities: Map<String, Int>,
)

data class ProposedLineItem(
    val itemId: String,
    val name: String,
    val quantity: Int,
    val unitPrice: Double,
    val category: PartyCategory,
    val reason: String,
    val isSwap: Boolean = false,
    val savingsVsOriginal: Double = 0.0,
) {
    val lineTotal: Double get() = quantity * unitPrice
}

data class SwapSuggestion(
    val currentItemId: String,
    val currentName: String,
    val replacementItemId: String,
    val replacementName: String,
    val quantity: Int,
    val totalSavings: Double,
    val reason: String,
)

data class ChecklistGap(
    val category: PartyCategory,
    val missingNote: String,
    val recommendedItemId: String,
    val recommendedQty: Int,
)

@Entity(tableName = "cart_items")
data class CartItemEntity(
    @PrimaryKey val itemId: String,
    val quantity: Int,
    val isChecked: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "party_plans")
data class PartyPlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val themeId: String,
    val guestCount: Int,
    val budget: Double,
    val dietaryCsv: String, // comma-separated DietaryTag.name
    val isActive: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val theme: PartyTheme get() = PartyTheme.fromId(themeId)
    val dietaryTags: Set<DietaryTag>
        get() = dietaryCsv
            .split(",")
            .mapNotNull { name -> DietaryTag.entries.firstOrNull { it.name == name.trim() } }
            .toSet()
}

@Entity(tableName = "agent_messages")
data class AgentMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val isUser: Boolean,
    val text: String,
    val reasoningBadge: String? = null,
    val proposalPayload: String? = null, // serialized "itemId:qty:reason:isSwap|..."
    val quickRepliesPayload: String? = null, // serialized "reply1||reply2||..."
    val timestamp: Long = System.currentTimeMillis(),
)

enum class AgentProposalAction {
    REPLACE_BUNDLE,
    ADD_ITEMS,
    SWAPS,
}

data class AgentProposal(
    val action: AgentProposalAction,
    val title: String,
    val lines: List<ProposedLineItem>,
) {
    val totalCost: Double get() = lines.sumOf { it.lineTotal }
}
