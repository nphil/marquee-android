package com.nphil.marquee.ui.shell

import androidx.compose.runtime.Immutable
import com.nphil.marquee.R
import com.nphil.marquee.core.Destination

/** The destinations that are not tabs, and the way to open one. A phone's profile menu lists them; on a tablet Home's title does. */
@Immutable
class Places(
	/** The destinations that are available but not tabs, in the tab layout's order. */
	val others: List<Destination>,
	/** Goes to a [Destination]: to its tab, or over the page on screen, where Back returns. */
	val open: (Destination) -> Unit,
) {
	companion object {
		/** Nothing to open: a page shown on its own, as in a screenshot. */
		val None = Places(emptyList()) {}
	}
}

/** What a place is called in a menu. */
val Destination.title: String
	get() = when (this) {
		Destination.Home -> "Home"
		Destination.Movies -> "Movies"
		Destination.Shows -> "TV Shows"
		Destination.Discover -> "Discover"
		Destination.LiveTv -> "Live TV"
		Destination.Watchlist -> "Watchlist"
		Destination.MyRequests -> "My requests"
		Destination.Saved -> "Saved"
	}

/** The icon of a place in a menu and the tab bar; the filled one is for the selected tab. */
val Destination.icon: Int
	get() = when (this) {
		Destination.Home -> R.drawable.ic_home
		Destination.Movies -> R.drawable.ic_movie
		Destination.Shows -> R.drawable.ic_tv
		Destination.Discover -> R.drawable.ic_explore
		Destination.LiveTv -> R.drawable.ic_live_tv
		Destination.Watchlist -> R.drawable.ic_bookmark
		Destination.MyRequests -> R.drawable.ic_playlist_add_check
		Destination.Saved -> R.drawable.ic_mobile_arrow_down
	}
