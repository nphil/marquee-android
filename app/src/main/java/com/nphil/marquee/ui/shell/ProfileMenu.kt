package com.nphil.marquee.ui.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.nphil.marquee.R
import com.nphil.marquee.core.PlexHomeUser
import com.nphil.marquee.ui.components.AppMenu
import com.nphil.marquee.ui.components.MenuEntry
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.lucent

/** The profile on a phone's Home: the places the bar has no room for, the rows of Home, and Settings. */
@Composable
internal fun ProfileMenuButton(
	profile: PlexHomeUser?,
	places: Places,
	onEditHome: () -> Unit,
	onSettings: () -> Unit,
	extra: (@Composable (close: () -> Unit) -> Unit)? = null,
) {
	var open by remember { mutableStateOf(false) }
	val close = { open = false }
	Box {
		Box(
			Modifier
				.size(Size.target)
				.clip(CircleShape)
				.clickable(role = Role.Button) { open = true }
				.semantics { contentDescription = "Your places and Settings" },
			contentAlignment = Alignment.Center,
		) {
			SettingsAvatar(profile)
		}
		AppMenu(open, close) {
			for (place in places.others) {
				MenuEntry(place.title, place.icon, onClick = {
					close()
					places.open(place)
				})
			}
			extra?.invoke(close)
			if (places.others.isNotEmpty()) HorizontalDivider(color = lucent.edge)
			MenuEntry("Edit Home", R.drawable.ic_edit, onClick = {
				close()
				onEditHome()
			})
			MenuEntry("Settings", R.drawable.ic_settings, onClick = {
				close()
				onSettings()
			})
		}
	}
}
