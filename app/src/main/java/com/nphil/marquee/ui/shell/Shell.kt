package com.nphil.marquee.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.nphil.marquee.AppContainer
import com.nphil.marquee.R
import com.nphil.marquee.bigscreen.GlassesRemoteButton
import com.nphil.marquee.browse.BrowsePlace
import com.nphil.marquee.core.Destination
import com.nphil.marquee.core.PlexHomeUser
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.TabBarBehavior
import com.nphil.marquee.core.TabLayout
import com.nphil.marquee.diagnostics.DiagScreen
import com.nphil.marquee.link.LinkedPhone
import com.nphil.marquee.tvremote.RemoteAccess
import com.nphil.marquee.ui.Extra
import com.nphil.marquee.ui.Navigator
import com.nphil.marquee.ui.components.LocalChromeInsets
import com.nphil.marquee.ui.components.MenuEntry
import com.nphil.marquee.ui.discover.DiscoverScreen
import com.nphil.marquee.ui.discover.MyRequestsScreen
import com.nphil.marquee.ui.downloads.DownloadsScreen
import com.nphil.marquee.ui.home.EditHomeButton
import com.nphil.marquee.ui.home.HomeScreen
import com.nphil.marquee.ui.library.LibraryScreen
import com.nphil.marquee.ui.link.LinkEntryIcon
import com.nphil.marquee.ui.live.LiveGuideDestination
import com.nphil.marquee.ui.player.LocalDockAnchor
import com.nphil.marquee.ui.player.LocalDockRoom
import com.nphil.marquee.ui.settings.SettingsScreen
import com.nphil.marquee.ui.theme.ThemeChoice
import com.nphil.marquee.ui.theme.lucent
import com.nphil.marquee.ui.tvremote.RemoteEntryButton
import com.nphil.marquee.ui.tvremote.RemoteMiniBar
import com.nphil.marquee.ui.watchlist.WatchlistScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private fun Destination.sidebarEntry() = SidebarDestination(name, title, tabIcon(false), tabIcon(true))

/** What the person chose for the sidebar before; [expanded] and [width] are null while they have not chosen. */
private class RememberedSidebar(val expanded: Boolean?, val width: Float?, val iconsOnly: Boolean)

/** What the root page shows: a tab or Settings, or a [place] opened over it. Equal values are the same screen. */
private data class Showing(val page: String, val place: Destination?) {
	val key: String get() = "$page/${place?.name}"
}

/** What the frame knows and the pages in it need. */
private class ShellState(
	val tabs: List<Destination>,
	val places: Places,
	val showing: Showing,
	val wide: Boolean,
	val controllable: LinkedPhone?,
	val remoteButton: Boolean,
	val profile: PlexHomeUser?,
	val select: (String) -> Unit,
	val closePlace: () -> Unit,
)

private val LocalShell = compositionLocalOf<ShellState?> { null }

/**
 * The signed-in app around its pages: the tabs in a bottom bar on a phone, in the sidebar on a tablet. They stay while a
 * title or a person is open in [content] and go only for a trailer, which fills the screen; [top] is the page on top.
 * The sidebar starts as a rail with a name under each icon, and keeps the width the person chose after that.
 */
@Composable
internal fun ShellFrame(container: AppContainer, navigator: Navigator, top: NavKey?, content: @Composable () -> Unit) {
	val preferences = container.browse.preferences
	val remembered by produceState<RememberedSidebar?>(null, preferences) {
		value = RememberedSidebar(preferences.sidebarExpanded.first(), preferences.sidebarWidth.first(), preferences.sidebarIconsOnly.first())
	}
	val saved by preferences.tabLayout.collectAsStateWithLifecycle(initialValue = null as TabLayout?)
	val sidebar = remembered
	val layout = saved
	if (sidebar == null || layout == null) {
		Box(Modifier.fillMaxSize().background(lucent.canvas))
		return
	}
	BoxWithConstraints(Modifier.fillMaxSize()) {
		val seerr by container.seerr.enabled.collectAsStateWithLifecycle()
		val link = container.link.state.collectAsStateWithLifecycle()
		val controllable by remember(link) { derivedStateOf { link.value.controllable } }
		val session by container.session.state.collectAsStateWithLifecycle()
		val remote by container.tvRemote.state.collectAsStateWithLifecycle()
		// The remote's entry is its button by the profile or its mini bar, never both; a connected display's remote takes its place.
		val remoteEntry = remote.enabled && !container.glasses.isConnected
		val available = remember(seerr) { TabLayout.available(seerr) }
		val limit = tabLimit(maxWidth.value)
		val tabs = remember(layout, available, limit) { layout.tabs(available, limit) }
		val others = remember(layout, tabs, available) { placesOutsideTabs(layout, tabs, available) }
		var savedPage by rememberSaveable { mutableStateOf(Destination.Home.name) }
		var savedPlace by rememberSaveable { mutableStateOf<String?>(null) }
		val opened = openedPlace(savedPlace, others)
		val select: (String) -> Unit = remember(navigator) {
			{ key ->
				navigator.closePages()
				savedPage = key
				savedPlace = null
			}
		}
		val places = remember(others, tabs, available, select) {
			Places(others) { destination ->
				when (val route = routePlace(destination, tabs, available)) {
					is PlaceRoute.Switch -> select(route.destination.name)
					is PlaceRoute.Open -> {
						navigator.closePages()
						savedPlace = route.destination.name
					}
					PlaceRoute.Ignore -> Unit
				}
			}
		}
		LaunchedEffect(container, navigator) {
			val settings = {
				navigator.toRoot()
				select(SETTINGS_KEY)
			}
			launch { container.glasses.settingsRequests.collect { settings() } }
			launch { container.backup.opens.collect { settings() } }
		}
		// A place that stopped being one (the layout was edited) must not come back if the layout is edited again.
		LaunchedEffect(opened) { if (opened == null) savedPlace = null }
		val state = ShellState(
			tabs = tabs,
			places = places,
			showing = Showing(selectedPage(savedPage, tabs), opened),
			wide = maxWidth >= WIDE_WIDTH_DP.dp,
			controllable = controllable,
			remoteButton = remoteEntry && remote.access == RemoteAccess.ProfileButton,
			profile = session.user,
			select = select,
			closePlace = { savedPlace = null },
		)
		// The player's bar has its room inside the frame, under the pages, so they leave none of their own.
		val room = LocalDockRoom.current
		CompositionLocalProvider(LocalShell provides state) {
			if (top is Extra) {
				content()
			} else {
				val pages: @Composable (Modifier, WindowInsets) -> Unit = { modifier, kept ->
					// The Mini Bar rides above the pages' foot. A minimised playback's bar sits in the room kept under that, so both stay tappable.
					Column(modifier) {
						Box(Modifier.weight(1f).fillMaxWidth()) {
							CompositionLocalProvider(LocalDockRoom provides 0.dp, LocalChromeInsets provides kept, content = content)
						}
						if (remoteEntry && remote.access == RemoteAccess.MiniBar) RemoteMiniBar(container.tvRemote, remote)
					}
				}
				if (state.wide) SidebarFrame(container, state, sidebar, room, pages) else BarFrame(container, state, top, room, pages)
			}
		}
	}
}

@Composable
private fun BarFrame(
	container: AppContainer,
	state: ShellState,
	top: NavKey?,
	room: Dp,
	pages: @Composable (Modifier, WindowInsets) -> Unit,
) {
	val behavior by container.browse.preferences.tabBarBehavior.collectAsStateWithLifecycle(initialValue = TabBarBehavior.Always)
	val anchor = LocalDockAnchor.current
	DisposableEffect(anchor) { onDispose { anchor.pages = null } }
	val settle = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
	val scroll = remember { BarScroll(settle) }
	val hide = behavior == TabBarBehavior.HideOnScroll
	SideEffect { scroll.enabled = hide }
	// The player's bar rides with the tab bar as it slides away, but stops above the system's navigation bar.
	val navigation = WindowInsets.navigationBars.getBottom(LocalDensity.current)
	SideEffect { anchor.hidden = { scroll.hidden.coerceAtMost(scroll.limit - navigation).coerceAtLeast(0f) } }
	// A page that arrives, and a bar that must stay put, always find the bar shown.
	LaunchedEffect(state.showing, top, hide) { scroll.show() }
	Scaffold(
		bottomBar = {
			NavigationBar(
				Modifier.layout { measurable, constraints ->
					val bar = measurable.measure(constraints)
					scroll.limit = bar.height.toFloat()
					// The slot shrinks with the hidden part, so the page grows into it as the bar slides away.
					layout(bar.width, bar.height - scroll.hidden.roundToInt()) { bar.place(0, 0) }
				},
			) {
				NameScale {
					val named = namesFit(state.tabs)
					for (item in state.tabs) {
						val on = state.showing.page == item.name
						NavigationBarItem(
							selected = on,
							onClick = { state.select(item.name) },
							icon = { Icon(painterResource(item.tabIcon(on)), contentDescription = item.title.takeIf { !named }) },
							label = if (named) ({ Text(item.title, maxLines = 1, softWrap = false) }) else null,
						)
					}
				}
			}
		},
		containerColor = lucent.canvas,
		contentWindowInsets = WindowInsets(0, 0, 0, 0),
	) { padding ->
		// Where the pages and their room end is kept with the tab bar up; the bar adds the slide itself, so it keeps pace with no lag.
		pages(
			Modifier.padding(padding).fillMaxSize()
				.onGloballyPositioned { anchor.pages = it.boundsInWindow().translate(0f, -scroll.hidden) }
				.padding(bottom = room)
				.consumeWindowInsets(padding).nestedScroll(scroll),
			WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),
		)
	}
}

/** Whether every tab's name fits whole under its icon. Where one does not, the icons stand alone and the names are only spoken. */
@Composable
private fun namesFit(tabs: List<Destination>): Boolean {
	val measurer = rememberTextMeasurer()
	val style = MaterialTheme.typography.labelMedium
	val density = LocalDensity.current
	val room = LocalConfiguration.current.screenWidthDp.dp / tabs.size
	return remember(tabs, style, density, room) {
		with(density) { tabs.all { measurer.measure(it.title, style, softWrap = false, maxLines = 1).size.width <= (room - BarGap).toPx() } }
	}
}

/** What Material's bar keeps free between two tabs. */
private val BarGap = 8.dp

@Composable
private fun BoxWithConstraintsScope.SidebarFrame(
	container: AppContainer,
	state: ShellState,
	remembered: RememberedSidebar,
	room: Dp,
	pages: @Composable (Modifier, WindowInsets) -> Unit,
) {
	val anchor = LocalDockAnchor.current
	DisposableEffect(anchor) { onDispose { anchor.pages = null } }
	SideEffect { anchor.hidden = { 0f } }
	val glasses = container.glasses
	val bigScreen = if (glasses.isConnected) remember(glasses.remoteTitle, glasses.symbol) { BigScreenEntry(glasses.remoteTitle, glasses.symbol, glasses::showRemote) } else null
	val sizing = rememberSaveable(saver = SidebarSize.Saver) { SidebarSize(remembered.expanded ?: false, remembered.width ?: OPEN_DP, remembered.iconsOnly) }
	val scope = rememberCoroutineScope()
	val density = LocalDensity.current
	val direction = LocalLayoutDirection.current
	val startInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Start)
	val shellWidth = constraints.maxWidth
	val startInset = startInsets.getLeft(density, direction) + startInsets.getRight(density, direction)
	SideEffect { sizing.fit(shellWidth, density.density, startInset.toFloat()) }
	// While the player shows, the page ends above the navigation bar, where the player's bar goes, and leaves room for the bar.
	val docked = room > 0.dp
	val navigation = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
	val clear = if (docked) with(density) { navigation.getBottom(this).toDp() } else 0.dp
	val kept = if (docked) startInsets.union(navigation) else startInsets
	Row(Modifier.fillMaxSize().background(lucent.canvas)) {
		MarqueeSidebar(
			destinations = state.tabs.map { it.sidebarEntry() },
			selected = state.showing.page,
			onSelect = state.select,
			sizing = sizing,
			onResize = {
				scope.launch {
					container.browse.preferences.setSidebarExpanded(sizing.expanded)
					container.browse.preferences.setSidebarWidth(sizing.open)
					container.browse.preferences.setSidebarIconsOnly(sizing.iconsOnly)
				}
			},
			settingsProfile = state.profile,
			bigScreen = bigScreen,
			onLink = state.controllable?.let { phone -> { container.link.control(phone.id) } },
			linkLabel = "Control ${state.controllable?.name.orEmpty()}",
			remoteButton = if (state.remoteButton) ({ RemoteEntryButton(container.tvRemote) }) else null,
		)
		pages(
			Modifier.weight(1f).fillMaxHeight().padding(bottom = clear).onGloballyPositioned { anchor.pages = it.boundsInWindow() }.padding(bottom = room).clipToBounds().layout { child, available ->
				// Slide the wide page behind the trailing clip. Reflow posters once, when the sidebar lands, not at each step.
				val width = if (sizing.moving) {
					val full = shellWidth - startInsets.getLeft(this, layoutDirection) - startInsets.getRight(this, layoutDirection)
					(full - ICONS_DP.dp.roundToPx()).coerceAtLeast(available.maxWidth)
				} else {
					available.maxWidth
				}
				val page = child.measure(available.copy(minWidth = width, maxWidth = width))
				layout(available.maxWidth, page.height) { page.placeRelative(0, 0) }
			}.consumeWindowInsets(kept),
			kept,
		)
	}
}

/** The page under every other: the tab [ShellFrame] says is chosen, Settings, or a place opened over a tab. */
@Composable
internal fun ShellPages(container: AppContainer, choice: ThemeChoice, onTheme: ((ThemeChoice) -> ThemeChoice) -> Unit) {
	val shell = LocalShell.current
	val place by container.browse.source.place.collectAsStateWithLifecycle()
	val where = place
	if (shell == null || where == null) {
		Box(Modifier.fillMaxSize().background(lucent.canvas))
		return
	}
	val showing = shell.showing
	LaunchedEffect(showing) {
		DiagScreen.tab(showing.place?.title ?: if (showing.page == SETTINGS_KEY) "Settings" else Destination.valueOf(showing.page).title)
	}
	BackHandler(enabled = showing.page != Destination.Home.name) { shell.select(Destination.Home.name) }
	BackHandler(enabled = showing.place != null) { shell.closePlace() }
	val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
	// Each screen keeps its scroll position and chosen options while another one is shown over it.
	val saveable = rememberSaveableStateHolder()
	Crossfade(targetState = showing, modifier = Modifier.fillMaxSize(), animationSpec = effects, label = "page") { shown ->
		saveable.SaveableStateProvider(shown.key) { Page(container, shell, shown, where, choice, onTheme) }
	}
}

@Composable
private fun Page(
	container: AppContainer,
	shell: ShellState,
	shown: Showing,
	place: BrowsePlace,
	choice: ThemeChoice,
	onTheme: ((ThemeChoice) -> ThemeChoice) -> Unit,
) {
	val places = shell.places
	if (shown.place == null && shown.page == SETTINGS_KEY) {
		SettingsScreen(container.session, container.themes, choice, onTheme, onDownloads = { places.open(Destination.Saved) })
		return
	}
	val env = container.browse
	val back = if (shown.place != null) shell.closePlace else null
	val signOut = { container.session.signOut(); Unit }
	when (shown.place ?: Destination.valueOf(shown.page)) {
		Destination.Home -> HomeScreen(
			env = env,
			place = place,
			watchlistShelf = Destination.Watchlist !in shell.tabs,
			onOpenWatchlist = { places.open(Destination.Watchlist) },
			onSignIn = signOut,
			places = places,
			titlePlaces = if (shell.wide) places.others else emptyList(),
			barActions = { edit -> if (shell.wide) EditHomeButton(edit) else HomeActions(container, shell, edit) },
		)
		Destination.Movies -> LibraryScreen(container, place, SeerrKind.Movie, onSignIn = signOut, onBack = back)
		Destination.Shows -> LibraryScreen(container, place, SeerrKind.Tv, onSignIn = signOut, onBack = back)
		Destination.Discover -> DiscoverScreen(
			container,
			onRequests = { places.open(Destination.MyRequests) },
			onSetUp = { shell.select(SETTINGS_KEY) },
			onBack = back,
		)
		Destination.LiveTv -> LiveGuideDestination(container, place, onBack = back)
		Destination.Watchlist -> WatchlistScreen(env, place, onSignIn = signOut, onBack = back)
		Destination.MyRequests -> MyRequestsScreen(container, onBack = back)
		Destination.Saved -> DownloadsScreen(container.downloads, onBack = back)
	}
}

/** What a phone's Home has left of Search, Refine and Moods. A remote keeps a button of its own; the bar has room for one, so a linked phone goes in the menu beside another. */
@Composable
private fun HomeActions(container: AppContainer, shell: ShellState, onEditHome: () -> Unit) {
	val glasses = container.glasses
	val phone = shell.controllable
	val linkInMenu = phone != null && (glasses.isConnected || shell.remoteButton)
	if (glasses.isConnected) GlassesRemoteButton(glasses)
	if (phone != null && !linkInMenu) LinkEntryIcon(phone.name, onClick = { container.link.control(phone.id) })
	if (shell.remoteButton) RemoteEntryButton(container.tvRemote)
	ProfileMenuButton(
		profile = shell.profile,
		places = shell.places,
		onEditHome = onEditHome,
		onSettings = { shell.select(SETTINGS_KEY) },
		extra = if (linkInMenu) {
			{ close ->
				MenuEntry("Control ${phone.name}", R.drawable.ic_smartphone, onClick = {
					close()
					container.link.control(phone.id)
				})
			}
		} else {
			null
		},
	)
}
