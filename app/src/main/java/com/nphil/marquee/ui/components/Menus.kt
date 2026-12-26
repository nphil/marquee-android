package com.nphil.marquee.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.nphil.marquee.R
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.lucent

/** A menu in the app's own look: the same sheet and edge as a long press's menu. */
@Composable
internal fun AppMenu(
	expanded: Boolean,
	onDismiss: () -> Unit,
	modifier: Modifier = Modifier,
	offset: DpOffset = DpOffset.Zero,
	scroll: ScrollState = rememberScrollState(),
	content: @Composable ColumnScope.() -> Unit,
) {
	DropdownMenu(
		expanded = expanded,
		onDismissRequest = onDismiss,
		modifier = modifier,
		offset = offset,
		scrollState = scroll,
		shape = RoundedCornerShape(Radius.row),
		containerColor = lucent.panel,
		tonalElevation = 0.dp,
		border = BorderStroke(1.dp, lucent.edge),
		content = content,
	)
}

/** One choice of a menu, with a check when it is the one chosen. */
@Composable
internal fun MenuChoice(
	text: String, chosen: Boolean, onClick: () -> Unit, @DrawableRes icon: Int? = null, modifier: Modifier = Modifier,
) {
	DropdownMenuItem(
		text = { Text(text, style = MaterialTheme.typography.bodyLarge, color = lucent.ink) },
		onClick = onClick,
		modifier = modifier.semantics { selected = chosen },
		leadingIcon = icon?.let { { Icon(painterResource(it), contentDescription = null, tint = lucent.ink2) } },
		trailingIcon = if (chosen) {
			{ Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = lucent.accentText) }
		} else {
			null
		},
	)
}

/** One place or action of a menu: it opens or happens when tapped, so no check goes beside it. */
@Composable
internal fun MenuEntry(text: String, @DrawableRes icon: Int, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
	DropdownMenuItem(
		text = { Text(text, style = MaterialTheme.typography.bodyLarge, color = if (enabled) lucent.ink else lucent.ink3) },
		onClick = onClick,
		modifier = modifier,
		enabled = enabled,
		leadingIcon = { Icon(painterResource(icon), contentDescription = null, tint = if (enabled) lucent.ink2 else lucent.ink3) },
	)
}
