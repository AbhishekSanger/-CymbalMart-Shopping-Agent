package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.AppTab
import com.example.ui.PartyUiState
import com.example.ui.PartyViewModel
import com.example.ui.components.ItemDetailSheet
import com.example.ui.screens.AgentScreen
import com.example.ui.screens.CartScreen
import com.example.ui.screens.CatalogScreen
import com.example.ui.screens.PlanScreen
import com.example.ui.theme.ConfettiTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ConfettiTheme {
                ConfettiApp()
            }
        }
    }
}

private fun AppTab.icon(selected: Boolean): ImageVector = when (this) {
    AppTab.AGENT -> if (selected) Icons.Rounded.AutoAwesome else Icons.Outlined.AutoAwesome
    AppTab.PLAN -> if (selected) Icons.Rounded.DashboardCustomize else Icons.Outlined.DashboardCustomize
    AppTab.CATALOG -> if (selected) Icons.Rounded.Storefront else Icons.Outlined.Storefront
    AppTab.CART -> if (selected) Icons.Rounded.ShoppingBag else Icons.Outlined.ShoppingBag
}

@Composable
fun ConfettiApp(viewModel: PartyViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Back from secondary tabs returns gracefully to the Agent home screen
    BackHandler(enabled = state.activeTab != AppTab.AGENT) {
        viewModel.selectTab(AppTab.AGENT)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 3.dp,
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = state.activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        cartCount = state.cartItemCount,
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = state.activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        cartCount = state.cartItemCount,
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    ConfettiTabContent(
                        state = state,
                        viewModel = viewModel,
                    )
                }
            }
        }
    }

    val detailItem = state.selectedDetailItem
    if (detailItem != null) {
        ItemDetailSheet(
            item = detailItem,
            guestCount = state.activePlan.guestCount,
            cartQty = state.cartQtyById[detailItem.id] ?: 0,
            onDismiss = { viewModel.openItemDetail(null) },
            onAddRecommended = { qty -> viewModel.addSingleItem(detailItem.id, qty) },
            onOpenAlternative = { alt -> viewModel.openItemDetail(alt) },
        )
    }
}

@Composable
private fun TabIconWithBadge(
    tab: AppTab,
    selected: Boolean,
    cartCount: Int,
) {
    if (tab == AppTab.CART && cartCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Text(if (cartCount > 99) "99+" else cartCount.toString())
                }
            }
        ) {
            Icon(
                imageVector = tab.icon(selected),
                contentDescription = "${tab.label}, $cartCount items",
            )
        }
    } else {
        Icon(
            imageVector = tab.icon(selected),
            contentDescription = tab.label,
        )
    }
}

@Composable
private fun ConfettiTabContent(
    state: PartyUiState,
    viewModel: PartyViewModel,
) {
    Crossfade(
        targetState = state.activeTab,
        animationSpec = tween(durationMillis = 180),
        label = "tab_crossfade",
    ) { tab ->
        when (tab) {
            AppTab.AGENT -> AgentScreen(
                state = state,
                onSendMessage = viewModel::sendAgentMessage,
                onApplyProposal = viewModel::applyProposal,
                onAddSingleItem = viewModel::addSingleItem,
                onOpenItemDetail = viewModel::openItemDetail,
                onOpenPlanTab = { viewModel.selectTab(AppTab.PLAN) },
                onResetChat = viewModel::resetConversation,
            )
            AppTab.PLAN -> PlanScreen(
                state = state,
                onUpdatePlan = { theme, guests, budget, diet ->
                    viewModel.updatePlanParameters(
                        theme = theme,
                        guests = guests,
                        budget = budget,
                        toggleDietary = diet,
                    )
                },
                onRunAgentOptimization = viewModel::runAgentOptimizationFromPlan,
                onLoadKit = viewModel::loadCuratedKit,
                onSavePlanCopy = viewModel::saveNewPlanCopy,
                onActivatePlan = viewModel::activatePlan,
                onDeletePlan = viewModel::deletePlan,
            )
            AppTab.CATALOG -> CatalogScreen(
                state = state,
                onSearchChange = viewModel::setSearchQuery,
                onSelectCategory = viewModel::selectCategory,
                onToggleDietary = viewModel::toggleCatalogDietary,
                onSelectSort = viewModel::setCatalogSort,
                onClearFilters = viewModel::clearCatalogFilters,
                onAddOrUpdateQty = viewModel::updateCartQuantity,
                onOpenDetail = viewModel::openItemDetail,
            )
            AppTab.CART -> CartScreen(
                state = state,
                onSetGrouping = viewModel::setCartGrouping,
                onToggleChecked = viewModel::toggleCartChecked,
                onUpdateQty = viewModel::updateCartQuantity,
                onApplySwap = viewModel::applySwap,
                onAddMissingItem = viewModel::addSingleItem,
                onOpenDetail = viewModel::openItemDetail,
                onClearCart = viewModel::clearCart,
                onGoToAgent = { viewModel.selectTab(AppTab.AGENT) },
                onGoToCatalog = { viewModel.selectTab(AppTab.CATALOG) },
                shareTextProvider = viewModel::buildShareableShoppingList,
            )
        }
    }
}
