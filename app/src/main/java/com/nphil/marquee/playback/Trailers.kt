package com.nphil.marquee.playback

import android.content.Context
import android.net.ConnectivityManager
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nphil.marquee.AppContainer
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.SeerrLink
import com.nphil.marquee.core.TrailerItemRef
import com.nphil.marquee.core.TrailerPick
import com.nphil.marquee.core.TrailerSource
import com.nphil.marquee.core.TrailerTitle
import com.nphil.marquee.core.TrailerVideo
import com.nphil.marquee.core.trailerDrop
import com.nphil.marquee.core.trailerNext
import com.nphil.marquee.core.trailerPrepare
import com.nphil.marquee.diagnostics.Diag
import com.nphil.marquee.diagnostics.DiagCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What a title page may play over its art: which title, the server's own trailer, and where TMDB's list of videos comes from. */
@Immutable
data class TrailerPlan(
	val title: TrailerTitle,
	/** The trailer the server keeps beside the title. */
	val library: PlexItem? = null,
	/** What TMDB lists, where the page was told. */
	val videos: List<TrailerVideo> = emptyList(),
	/** The server's item to ask Seerr about, once YouTube's turn comes and [videos] is empty. */
	val itemKey: String? = null,
	/** False while the page does not know yet whether the server keeps a trailer. */
	val settled: Boolean = true,
)

/**
 * Trailers for the whole app. Core decides where the next one comes from and remembers what it was told; this hands it
 * the account, the server and Seerr, and holds the mute choice every page shares.
 */
@Stable
internal class Trailers(private val container: AppContainer, private val context: Context) {
	/** What the viewer last chose with a trailer's mute button, for every trailer until the app is closed. */
	var muteChoice by mutableStateOf<Boolean?>(null)

	/** Asks Plex for a title's trailer ahead of the page's own details, when trailers may play at all. */
	fun prepare(title: TrailerTitle) {
		container.scope.launch {
			if (!container.playbackPrefsFlow().first().playsTrailers || held()) return@launch
			quietly("prepare") { container.core.trailerPrepare(title, container.session.accountToken) }
		}
	}

	/** What to play next; null when there is nothing left. [library] says the server's own trailer can be played. */
	suspend fun next(plan: TrailerPlan, library: Boolean): TrailerPick? = quietly("next") {
		val token = container.session.accountToken
		suspend fun ask(item: TrailerItemRef?, seerr: SeerrLink?) =
			container.core.trailerNext(plan.title, token, library, plan.videos, item, seerr)
		container.yattee.ready()
		val state = container.session.state.value
		val server = state.server
		// Seerr is of use only to YouTube, and only for a title it can be asked about.
		val pick = if (container.yattee.active && plan.itemKey != null && server != null) {
			val item = TrailerItemRef(server, state.addresses[server.id], plan.itemKey)
			container.seerr.whenOn("trailers") { link -> ask(item.takeIf { link != null }, link) }
		} else {
			ask(null, null).value
		}
		pick.takeIf { it.source != null }
	}

	/** Leaves [source] out for this title for a while: it showed no picture. */
	suspend fun drop(title: TrailerTitle, source: TrailerSource) {
		quietly("drop") { container.core.trailerDrop(title, source) }
	}

	/** The tablet's own reasons to play no trailer, read once: nothing is asked for ahead of time then either. */
	private fun held(): Boolean =
		context.getSystemService(PowerManager::class.java).isPowerSaveMode ||
			context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered ||
			Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

	private suspend fun <T> quietly(what: String, block: suspend () -> T): T? = try {
		block()
	} catch (e: CancellationException) {
		throw e
	} catch (e: Exception) {
		Diag.warning(DiagCategory.Player, "trailer.$what.failed", "error" to e.javaClass.simpleName)
		null
	}
}
