package com.nphil.marquee.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.delay

/**
 * Panel care: a still picture left alone for two minutes dims to a fifth, controls included. The touch or key that
 * brings it back does nothing else.
 */
@Stable
internal class IdleDim {
	var dimmed by mutableStateOf(false)
		private set
	private var touches by mutableIntStateOf(0)

	/** Restarts the two minutes. True when the screen was dim, so this touch only wakes it. */
	fun touched(): Boolean {
		val woke = dimmed
		dimmed = false
		touches++
		return woke
	}

	@Composable
	fun Watch(still: Boolean) {
		LaunchedEffect(still, touches) {
			dimmed = false
			if (!still) return@LaunchedEffect
			delay(DWELL_MS)
			dimmed = true
		}
	}

	private companion object {
		const val DWELL_MS = 120_000L
	}
}

@Composable
internal fun rememberIdleDim(still: Boolean): IdleDim = remember { IdleDim() }.also { it.Watch(still) }

/** The shade itself, over everything the player draws. While it is up it takes the touch. */
@Composable
internal fun IdleShade(dim: IdleDim) {
	AnimatedVisibility(dim.dimmed, enter = fadeIn(tween(1_000)), exit = fadeOut(tween(150))) {
		Box(
			Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)).clearAndSetSemantics {}.pointerInput(dim) {
				awaitEachGesture {
					awaitFirstDown(requireUnconsumed = false).consume()
					dim.touched()
					do {
						val event = awaitPointerEvent()
						event.changes.forEach { it.consume() }
					} while (event.changes.any { it.pressed })
				}
			},
		)
	}
}
