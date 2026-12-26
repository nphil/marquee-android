package com.nphil.marquee.playback

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import com.nphil.marquee.AppContainer
import com.nphil.marquee.R
import com.nphil.marquee.container
import com.nphil.marquee.core.PlexPart
import com.nphil.marquee.core.TrailerPick
import com.nphil.marquee.core.TrailerSource
import com.nphil.marquee.diagnostics.Diag
import com.nphil.marquee.diagnostics.DiagCategory
import com.nphil.marquee.ui.theme.Space
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.seconds

/** The client trailers are fetched over: the app's own, unless a test points them at a fake server that client cannot reach. */
internal val LocalPlaybackHttp = staticCompositionLocalOf<OkHttpClient?> { null }

/** How long a source has to show its first picture before the next one is tried. Core's `TrailerFinder.patience`. */
private val Patience = 8.seconds

/**
 * The trailer playing over a title's hero art, on the library's pages and those of titles to request alike; the caller
 * sizes it to the hero (16:9). It starts after [TrailerAutoplay.dwell] while [TrailerAutoplay.decide] allows, plays once
 * with the tablet's sound rules, fades in when its first picture is on screen, filling the hero with any black bars baked
 * into the trailer cropped away ([TrailerPicture]), and out, with its sound stopped at once, when any condition closes or
 * the trailer nears its end.
 * Core says what plays ([Trailers.next]); a source with no picture within [Patience] makes way for the next. While it is
 * on screen a button mutes it and a tap opens it full screen, from the same spot and back to it. It is a preview: no
 * watch state, and of the server's files only one the tablet plays untouched ([DirectPlay]). [visible] is true while the
 * page is on top and the hero is on screen.
 */
@Composable
fun TrailerPreview(plan: TrailerPlan, visible: Boolean, modifier: Modifier = Modifier, muteTop: Dp = Space.s3) {
	val context = LocalContext.current
	val container = context.container
	val coordinator = container.playback
	val prefs by rememberPlaybackPrefs()
	val signals = rememberPlaybackSignals()
	val trailers = container.trailers
	val onTop by rememberUpdatedState(visible)
	val latest by rememberUpdatedState(plan)
	val http = LocalPlaybackHttp.current ?: container.http
	val factory = remember(http) { PlaybackFactory(context, http) }

	val conditions by remember {
		derivedStateOf {
			TrailerAutoplay.Conditions(
				enabled = prefs?.playsTrailers == true,
				powerSaver = signals.powerSaver,
				reduceMotion = signals.reduceMotion,
				metered = signals.metered,
				appActive = signals.appActive,
				heroVisible = onTop,
				playerOpen = coordinator.playerOpen,
				// A theme tune that is heard keeps the sound, as another app's audio does.
				otherAudioPlaying = signals.otherAudio || coordinator.themeHeard,
			)
		}
	}
	val verdict = TrailerAutoplay.decide(conditions, trailers.muteChoice)
	// What holds a trailer back is otherwise invisible: nothing is logged until it starts.
	LaunchedEffect(conditions) {
		Diag.info(
			DiagCategory.Player, "trailer.conditions",
			"verdict" to verdict::class.simpleName,
			"enabled" to conditions.enabled,
			"powerSaver" to conditions.powerSaver,
			"reduceMotion" to conditions.reduceMotion,
			"metered" to conditions.metered,
			"appActive" to conditions.appActive,
			"heroVisible" to conditions.heroVisible,
			"playerOpen" to conditions.playerOpen,
		)
	}
	// It played to its end or failed: this page does not start it again.
	var finished by remember(plan.title) { mutableStateOf(false) }
	var run by remember { mutableStateOf<TrailerRun?>(null) }
	// Set while the trailer is full screen. It keeps this page's trailer going, and any other sound of the app quiet.
	var screen by remember { mutableStateOf<PlaybackCoordinator.Hold?>(null) }
	val fullScreen = screen != null && !finished
	val active = (verdict != TrailerAutoplay.Verdict.Hold || fullScreen) && !finished
	val wantsSound = active && !fullScreen && verdict == TrailerAutoplay.Verdict.Play(muted = false)
	val current = run
	val soundOn = fullScreen || (wantsSound && current?.focus?.held == true)

	// The page is in view from here, whatever it still has to load.
	var dwelt by remember { mutableStateOf(false) }
	LaunchedEffect(active, plan.title) {
		dwelt = false
		if (!active) return@LaunchedEffect
		delay(TrailerAutoplay.dwell)
		dwelt = true
	}
	val starts = active && dwelt && plan.settled
	LaunchedEffect(starts, plan.title) {
		if (!starts) {
			val ending = run ?: return@LaunchedEffect
			ending.silence()
			try {
				delay(TrailerFade.MILLIS + 50L)
			} finally {
				ending.release()
				if (run === ending) run = null
			}
			return@LaunchedEffect
		}
		run?.release()
		run = null
		val plans = latest
		val part = plans.library?.let { withContext(Dispatchers.Default) { DirectPlay.part(it.media, DeviceDecoders.installed) } }
		while (true) {
			val pick = trailers.next(plans, library = part != null) ?: break
			val from = pick.source ?: break
			val source = factory.trailer(container, pick, part)
			if (source != null) {
				val player = factory.create(emptyMap(), PlaybackFactory.Kind.Trailer)
				val started = TrailerRun(player, TrailerFocus(context)) { finished = true }
				run = started
				player.setMediaSource(source)
				player.prepare()
				player.playWhenReady = true
				if (started.showsPicture()) {
					Diag.info(DiagCategory.Player, "trailer.start", "source" to from.name)
					return@LaunchedEffect
				}
				run = null
				started.release()
			}
			Diag.info(DiagCategory.Player, "trailer.dropped", "source" to from.name)
			trailers.drop(plans.title, from)
		}
	}
	// The focus is asked for only while the trailer is to have sound, and the sound follows the focus.
	LaunchedEffect(current, wantsSound) {
		if (wantsSound) current?.focus?.request() else current?.focus?.abandon()
	}
	LaunchedEffect(current, soundOn) { current?.setSound(soundOn) }
	DisposableEffect(current, soundOn, fullScreen) {
		// The tablet's own sound is not another app's: the signals subtract it. Full screen counts its own.
		val hold = if (current != null && soundOn && !fullScreen) coordinator.holdAudio() else null
		onDispose { hold?.release() }
	}
	// The wish and not the focus: back from full screen the theme tune would otherwise start in the gap between the two.
	val sounding = current != null && (fullScreen || wantsSound) && current.playing
	LaunchedEffect(sounding) { coordinator.trailerSounding = sounding }
	DisposableEffect(Unit) {
		onDispose {
			coordinator.trailerSounding = false
			screen?.release()
			run?.release()
		}
	}

	fun leaveFullScreen() {
		screen?.release()
		screen = null
	}
	LaunchedEffect(finished) { if (finished) leaveFullScreen() }
	if (current == null) return
	var shown by remember(current) { mutableStateOf(false) }
	Box(modifier) {
		Box(
			Modifier.matchParentSize().then(
				if (shown) {
					Modifier.clickable(interactionSource = null, indication = null, onClickLabel = "Play full screen", role = Role.Button) {
						if (screen == null) screen = coordinator.holdPlayerOpen()
					}
				} else {
					Modifier
				},
			),
		) {
			TrailerPicture(current.player, current.rendered, current.stopped, Modifier.matchParentSize(), away = fullScreen) { shown = it }
		}
		AnimatedVisibility(shown, Modifier.align(Alignment.TopEnd).padding(top = muteTop, end = Space.s3), enter = fadeIn(), exit = fadeOut()) {
			FilledTonalIconButton(
				onClick = {
					trailers.muteChoice = soundOn
					// A focus another app took is asked for again.
					if (!soundOn) current.focus.renew()
				},
			) {
				Icon(
					painterResource(if (soundOn) R.drawable.ic_volume_up else R.drawable.ic_volume_off),
					contentDescription = if (soundOn) "Mute trailer" else "Unmute trailer",
				)
			}
		}
	}
	if (fullScreen) {
		DisposableEffect(current) {
			current.fullScreen(true)
			onDispose { current.fullScreen(false) }
		}
		TrailerScreen(current.player, plan.title.name, onClose = ::leaveFullScreen)
	}
}

/** What the player opens for [pick]; null when the server's own file cannot be reached. */
@OptIn(UnstableApi::class)
private suspend fun PlaybackFactory.trailer(container: AppContainer, pick: TrailerPick, part: PlexPart?): MediaSource? {
	if (pick.source == TrailerSource.Library) {
		val file = container.playbackSource(part?.key ?: return null) ?: return null
		return media(file.url, file.headers)
	}
	val video = media(pick.video ?: return null)
	return pick.audio?.let { MergingMediaSource(video, media(it)) } ?: video
}

/** An address of another host gets no headers: the token is the server's. */
@OptIn(UnstableApi::class)
private fun PlaybackFactory.media(url: String, headers: Map<String, String> = emptyMap()): MediaSource =
	source(headers, url, hls = Util.inferContentType(url.toUri()) == C.CONTENT_TYPE_HLS)

/** One trailer's player and what it reports: whether its first picture has been drawn, whether it was stopped, whether it is playing. */
@Stable
private class TrailerRun(val player: ExoPlayer, val focus: TrailerFocus, onEnded: () -> Unit) {
	/** Whether the player got as far as a picture; a failure before that is the source's, not the trailer's end. */
	private val picture = CompletableDeferred<Boolean>()

	/** The player has drawn its first picture; [TrailerPicture] decides when that shows. */
	var rendered by mutableStateOf(false)
		private set

	/** Stopped by [silence]: the picture fades out, and the art beneath shows again, before [release]. */
	var stopped by mutableStateOf(false)
		private set
	var playing by mutableStateOf(false)
		private set

	private var released = false
	private var soundOn = true

	init {
		setSound(false)
		player.addListener(
			object : Player.Listener {
				override fun onRenderedFirstFrame() {
					rendered = true
					picture.complete(true)
				}

				override fun onIsPlayingChanged(isPlaying: Boolean) {
					playing = isPlaying
				}

				override fun onPlaybackStateChanged(state: Int) {
					if (state == Player.STATE_ENDED && !picture.complete(false)) onEnded()
				}

				override fun onPlayerError(error: PlaybackException) {
					Diag.warning(DiagCategory.Player, "trailer.failed", "code" to error.errorCodeName)
					if (!picture.complete(false)) onEnded()
				}
			},
		)
	}

	/** Waits for the first picture, in real time; false when none came or the source failed. */
	suspend fun showsPicture(): Boolean = withContext(Dispatchers.Default) { withTimeoutOrNull(Patience) { picture.await() } } == true

	/** Full screen the trailer is what is being watched: it asks other apps for the sound itself, and goes on playing on the page after. */
	fun fullScreen(on: Boolean) {
		if (released) return
		player.setAudioAttributes(player.audioAttributes, on)
		player.setHandleAudioBecomingNoisy(on)
		if (!on && !stopped) player.play()
	}

	/** Without an audio track nothing is decoded or sent to the speakers, so a muted trailer is not counted as sounding. */
	fun setSound(on: Boolean) {
		if (released || on == soundOn) return
		soundOn = on
		player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !on).build()
	}

	/** Stops the sound now; the picture fades out before [release]. */
	fun silence() {
		if (released) return
		stopped = true
		player.pause()
	}

	fun release() {
		if (released) return
		released = true
		focus.abandon()
		player.release()
	}
}
