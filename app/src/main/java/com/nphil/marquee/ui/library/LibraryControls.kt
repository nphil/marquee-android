package com.nphil.marquee.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.nphil.marquee.R
import com.nphil.marquee.browse.LibrarySegment
import com.nphil.marquee.core.LibrarySection
import com.nphil.marquee.ui.components.AppMenu
import com.nphil.marquee.ui.components.MenuChoice
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** The tags of the library pages' controls, for tests that drive them. */
object LibraryTags {
	const val Grid = "library.grid"
}

/** The page's name. With more than one library of its kind it is the library's own and opens a menu of them. */
@Composable
internal fun LibraryTitle(title: String, libraries: List<LibrarySection>, chosen: String?, onChoose: (String) -> Unit) {
	if (libraries.size < 2) {
		Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
		return
	}
	var open by remember { mutableStateOf(false) }
	Box {
		Row(
			modifier = Modifier
				.clip(RoundedCornerShape(Radius.control))
				.clickable(role = Role.Button, onClickLabel = "Choose library") { open = true }
				.heightIn(min = Size.target)
				.padding(end = Space.s2)
				.semantics { heading() },
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.s1),
		) {
			Text(libraries.firstOrNull { it.key == chosen }?.title ?: title, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
			Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null, tint = lucent.ink2)
		}
		AppMenu(open, { open = false }) {
			for (library in libraries) {
				MenuChoice(library.title, chosen = library.key == chosen, onClick = {
					open = false
					onChoose(library.key)
				})
			}
		}
	}
}

/** All, Collections and Recommended as one choice of three. */
@Composable
internal fun SegmentControl(selected: LibrarySegment, onSelect: (LibrarySegment) -> Unit, modifier: Modifier = Modifier) {
	val segments = LibrarySegment.entries
	SingleChoiceSegmentedButtonRow(modifier) {
		segments.forEachIndexed { index, segment ->
			SegmentedButton(
				selected = segment == selected,
				onClick = { onSelect(segment) },
				shape = SegmentedButtonDefaults.itemShape(index, segments.size),
				modifier = Modifier.heightIn(min = Size.target),
				contentPadding = PaddingValues(horizontal = Space.s1),
				icon = {},
				label = { Text(segment.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
			)
		}
	}
}
