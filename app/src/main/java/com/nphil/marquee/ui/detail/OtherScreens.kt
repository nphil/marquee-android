package com.nphil.marquee.ui.detail

import androidx.compose.runtime.Composable
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.playback.ExtraPlayer
import com.nphil.marquee.ui.Navigator

/** A trailer or other extra, full screen. */
@Composable
fun ExtraScreen(item: PlexItem, navigator: Navigator) {
	ExtraPlayer(item, onClose = navigator::back)
}
