package com.nphil.marquee.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/** The part of the window's insets that the bar or the sidebar around a page keeps clear already. */
internal val LocalChromeInsets = compositionLocalOf<WindowInsets> { WindowInsets(0, 0, 0, 0) }

/** What is left of these insets for a page to keep clear itself. A page that pads by hand asks here, since only modifiers see what was consumed. */
@Composable
internal fun WindowInsets.forPage(): PaddingValues = exclude(LocalChromeInsets.current).asPaddingValues()
