package com.nphil.marquee.browse

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nphil.marquee.core.Destination
import com.nphil.marquee.core.TabBarBehavior
import com.nphil.marquee.core.TabLayout
import com.nphil.marquee.data.BrowsePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** This layout with the row at [from] put where [to] is. */
fun TabLayout.movedRow(from: Int, to: Int): TabLayout {
	if (from !in order.indices || to !in order.indices || from == to) return this
	return reordered(order.toMutableList().also { it.add(to, it.removeAt(from)) })
}

/** Where [destination] opens from while it is not a tab, or what it needs while it is [available] no longer. */
fun tabNote(destination: Destination, available: Boolean): String {
	if (!available) return "Needs Seerr, set up in Settings."
	return when (destination) {
		Destination.Home -> "Always a tab."
		Destination.Watchlist -> "Otherwise a row on Home and in Home's menu."
		Destination.MyRequests -> "Otherwise on Discover."
		Destination.Saved -> "Otherwise in Home's menu and Settings."
		else -> "Otherwise in Home's menu."
	}
}

/** What the Tab Bar page draws: the layout, what the phone's bar does on scroll, and the destinations that can be tabs now. */
@Immutable
data class TabBarUi(val layout: TabLayout, val behavior: TabBarBehavior, val available: Set<Destination>) {
	/** The tabs a bar with room for [limit] of them shows. */
	fun tabs(limit: Int): List<Destination> = layout.tabs(available, limit)
}

/** Settings › Tab Bar: each change is saved at once, and the shell follows it. */
class TabBarModel(
	private val preferences: BrowsePreferences,
	seerrEnabled: Flow<Boolean>,
) : ViewModel() {
	/** Null until the saved layout is read. */
	val ui: StateFlow<TabBarUi?> = combine(preferences.tabLayout, preferences.tabBarBehavior, seerrEnabled) { layout, behavior, seerr ->
		TabBarUi(layout, behavior, TabLayout.available(seerr))
	}.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

	fun setTab(destination: Destination, on: Boolean, limit: Int) = edit { it.layout.withTab(destination, on, it.available, limit) }

	fun move(from: Int, to: Int) = edit { it.layout.movedRow(from, to) }

	fun setBehavior(behavior: TabBarBehavior) {
		viewModelScope.launch { preferences.setTabBarBehavior(behavior) }
	}

	private fun edit(change: (TabBarUi) -> TabLayout) {
		val current = ui.value ?: return
		val edited = change(current)
		if (edited == current.layout) return
		viewModelScope.launch { preferences.setTabLayout(edited) }
	}
}
