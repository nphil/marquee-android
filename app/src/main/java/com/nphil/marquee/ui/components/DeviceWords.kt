package com.nphil.marquee.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

/** "tablet" or "phone", for text about the device in hand. */
@Composable
internal fun deviceWord(): String = if (LocalConfiguration.current.smallestScreenWidthDp >= TABLET_DP) "tablet" else "phone"

private const val TABLET_DP = 600
