package com.nphil.marquee.ui.player

import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.nphil.marquee.data.PRESET_NAME_MAX
import com.nphil.marquee.data.SubtitlePresetEditor
import com.nphil.marquee.data.USER_PRESETS_MAX
import com.nphil.marquee.data.UserSubtitlePreset
import com.nphil.marquee.data.cleanPresetName
import com.nphil.marquee.data.freshName
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.nphil.marquee.R
import com.nphil.marquee.cast.CastProvider
import com.nphil.marquee.core.DELIVERY_BURNED_IN
import com.nphil.marquee.core.DELIVERY_IN_STREAM
import com.nphil.marquee.core.DELIVERY_SIDECAR
import com.nphil.marquee.core.SubtitlePick
import com.nphil.marquee.data.SubtitleColour
import com.nphil.marquee.data.SubtitleEdge
import com.nphil.marquee.data.SubtitleFont
import com.nphil.marquee.data.SubtitleLook
import com.nphil.marquee.data.SubtitlePreset
import com.nphil.marquee.data.SubtitleReveal
import com.nphil.marquee.playback.PlayerModel
import com.nphil.marquee.ui.components.ChoiceRow
import com.nphil.marquee.ui.components.GroupGap
import com.nphil.marquee.ui.components.GroupRow
import com.nphil.marquee.ui.settings.SettingsActionRow
import com.nphil.marquee.ui.settings.SettingsFootnote
import com.nphil.marquee.ui.settings.SettingsSwitchRow
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** How long the panel stays up with no touch on it, then it closes: a bright panel does not sit on the picture. */
internal const val PANEL_DWELL_MS = 30_000L

/** How long the panel and the controls take to fade away and back while a picture strength is dragged; with animations off, a quick fade. */
internal const val DRAG_FADE_MS = 200
internal const val QUICK_FADE_MS = 90

private val PANEL_WIDTH = 380.dp

/** The pages of the player's side panel. */
internal enum class TracksPage(val title: String) {
	Subtitles("Subtitles"),
	Audio("Audio"),
	Style("Subtitle Style"),
	Advanced("Advanced"),
	More("More"),
	Quality("Quality"),
	Enhance("Enhance Picture"),
	Speed("Playback Speed"),
	Aspect("Aspect Ratio"),
	Chapters("Chapters"),
	Sleep("Sleep Timer"),
	Info("Playback Info"),
	Episodes("Episodes"),
}

/**
 * The menus over the right of the picture: the audio and subtitle tracks, the settings of the picture and the sound,
 * and the playback info. [pages] is the trail of pages opened, the last one showing; a page opened from another has a
 * way back. A pick takes effect at once. [onTouch] hears every touch on the panel, for the dwell. The panel keeps the
 * app's theme, not the player's dark one: it is a sheet, and it is on screen only while the viewer is reading it.
 * While [dragging] a picture strength the sheet and everything on it but that slider fades out, so the picture shows
 * as it is; [onDragging] reports the drag from the Enhance Picture page.
 */
@Composable
internal fun TracksPanel(
	model: PlayerModel,
	look: SubtitleLook,
	onLook: ((SubtitleLook) -> SubtitleLook) -> Unit,
	savedPresets: List<UserSubtitlePreset>,
	presetEditor: SubtitlePresetEditor,
	pages: List<TracksPage>,
	aspect: PlayerAspect,
	onAspect: (PlayerAspect) -> Unit,
	sleep: SleepTimer,
	pip: PictureInPicture,
	dragging: Boolean,
	onDragging: (Boolean) -> Unit,
	onPush: (TracksPage) -> Unit,
	onPop: () -> Unit,
	onClose: () -> Unit,
	onTouch: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val page = pages.last()
	val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
	val resolver = LocalContext.current.contentResolver
	val reduceMotion = remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
	val dim by animateFloatAsState(if (dragging) 0f else 1f, tween(if (reduceMotion) QUICK_FADE_MS else DRAG_FADE_MS), label = "panel dim")
	Box(modifier.fillMaxHeight().widthIn(max = PANEL_WIDTH).safeDrawingPadding().padding(Space.s3)) {
		Box(Modifier.matchParentSize().graphicsLayer { alpha = dim }.background(lucent.canvas, RoundedCornerShape(Radius.sheet)))
		Column(
			Modifier.fillMaxHeight().padding(Space.s3).watchesTouch(onTouch),
			verticalArrangement = Arrangement.spacedBy(Space.s3),
		) {
			Box(Modifier.graphicsLayer { alpha = dim }) { Header(page, onBack = if (pages.size > 1) onPop else null, onClose = onClose) }
			AnimatedContent(
				page,
				Modifier.weight(1f),
				transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
				label = "panel page",
			) { shown ->
				// The episodes are a list that scrolls on its own, which a scrolling column cannot hold.
				if (shown == TracksPage.Episodes) {
					EpisodesPage(model, EpisodeLayout.Side, onClose, Modifier.fillMaxSize())
					return@AnimatedContent
				}
				Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.s3)) {
					when (shown) {
						TracksPage.Subtitles -> SubtitlesPage(model, look, savedPresets, onPush, onClose)
						TracksPage.Audio -> AudioPage(model)
						TracksPage.Style -> StylePage(look, onLook, savedPresets, presetEditor)
						TracksPage.Advanced -> AdvancedPage(model, onClose)
						TracksPage.More -> MorePage(model, pip, aspect, sleep, onPush, onClose)
						TracksPage.Quality -> QualityPage(model)
						TracksPage.Enhance -> EnhanceMenu(model, dim, onDragging)
						TracksPage.Speed -> SpeedPage(model)
						TracksPage.Aspect -> AspectPage(aspect, onAspect)
						TracksPage.Chapters -> ChaptersPage(model, onClose)
						TracksPage.Sleep -> SleepPage(model, sleep)
						TracksPage.Info -> PlaybackInfoPage(model)
						TracksPage.Episodes -> Unit
					}
				}
			}
		}
	}
}

/** Watches the touches on this without taking them: what is under it still gets them, and nothing falls through to the picture. */
internal fun Modifier.watchesTouch(onTouch: () -> Unit): Modifier = pointerInput(onTouch) {
	awaitPointerEventScope {
		while (true) {
			awaitPointerEvent(PointerEventPass.Initial)
			onTouch()
		}
	}
}

@Composable
private fun Header(page: TracksPage, onBack: (() -> Unit)?, onClose: () -> Unit) {
	Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
		if (onBack != null) {
			IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back", tint = lucent.ink) }
		}
		Text(
			page.title,
			style = MaterialTheme.typography.titleLarge,
			color = lucent.ink,
			modifier = Modifier.weight(1f).padding(start = if (onBack == null) Space.s3 else 0.dp),
		)
		IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Close", tint = lucent.ink) }
	}
}

@Composable
private fun SubtitlesPage(model: PlayerModel, look: SubtitleLook, saved: List<UserSubtitlePreset>, onPush: (TracksPage) -> Unit, onClose: () -> Unit) {
	val tracks = model.tracks
	val showing = tracks.lists.subtitles.firstOrNull { it.id == tracks.subtitleId }
	val casting = model.castReceiver != null
	if (model.castReceiver?.id?.provider == CastProvider.AirPlay) {
		SettingsFootnote("Subtitles aren’t available over AirPlay.")
		return
	}
	if (casting) {
		Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
			PickRow(0, 2, "Off", selected = showing == null) { model.pickSubtitle(SubtitlePick.Off) }
			NavRow(1, 2, "Advanced", showing?.label) { onPush(TracksPage.Advanced) }
		}
		SettingsFootnote("Text subtitles aren't shown while casting. Compatible picture subtitles can be picked in Advanced.")
		return
	}
	val automatic = tracks.lists.subtitles.firstOrNull { it.id == tracks.lists.automatic }
	val canFind = model.canFindSubtitles && !model.subtitleFinder.busy
	Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
		PickRow(0, 2, "Off", selected = showing == null) { model.pickSubtitle(SubtitlePick.Off) }
		PickRow(
			1, 2, "On",
			selected = showing != null,
			detail = (showing ?: automatic)?.label ?: if (model.canFindSubtitles) "Find English subtitles" else "None available",
			enabled = showing != null || automatic != null || canFind,
		) {
			if (showing == null) {
				if (automatic != null) model.pickSubtitle(SubtitlePick.Automatic)
				else {
					model.findSubtitles()
					onClose()
				}
			}
		}
	}
	Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
		NavRow(0, 2, "Subtitle Style", saved.firstOrNull { it.isInUse(look) }?.name ?: look.preset.title.takeIf { look.isPreset } ?: "Custom") { onPush(TracksPage.Style) }
		NavRow(1, 2, "Advanced", null) { onPush(TracksPage.Advanced) }
	}
}

@Composable
private fun AudioPage(model: PlayerModel) {
	val tracks = model.tracks
	val options = tracks.lists.audio
	Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
		options.forEachIndexed { index, option ->
			PickRow(index, options.size, option.label, selected = option.id == tracks.audioId) { model.pickAudio(option.id) }
		}
	}
}

/** Every subtitle the file has, for picking one by name. The ones this tablet cannot draw say so and cannot be picked. */
@Composable
private fun AdvancedPage(model: PlayerModel, onClose: () -> Unit) {
	val tracks = model.tracks
	val casting = model.castReceiver != null
	val options = tracks.lists.menuSubtitles
	if (options.isEmpty()) {
		Text("This title has no subtitles.", style = MaterialTheme.typography.bodyMedium, color = lucent.ink2, modifier = Modifier.padding(Space.s3))
	}
	Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
		options.forEachIndexed { index, option ->
			val shown = option.delivery == DELIVERY_SIDECAR || option.delivery == DELIVERY_IN_STREAM || option.delivery == DELIVERY_BURNED_IN
			PickRow(
				index, options.size, option.label,
				selected = option.id == tracks.subtitleId,
				detail = if (shown) null else if (casting) "Not shown while casting" else "Not shown on this tablet",
				enabled = shown,
			) { model.pickSubtitle(SubtitlePick.track(option.id)) }
		}
	}
	if (model.canFindSubtitles) {
		SettingsActionRow(
			0, 1, R.drawable.ic_search, "Find Subtitles", enabled = !model.subtitleFinder.busy,
			onClick = { model.findSubtitles(); onClose() },
		)
	}
}

@Composable
private fun StylePage(
	look: SubtitleLook,
	onLook: ((SubtitleLook) -> SubtitleLook) -> Unit,
	saved: List<UserSubtitlePreset>,
	editor: SubtitlePresetEditor,
) {
	val presets = SubtitlePreset.entries
	// Naming a preset: null while closed, a blank id for a new one, the preset's id to rename it.
	var naming by remember { mutableStateOf<NameRequest?>(null) }
	Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
		presets.forEachIndexed { index, preset ->
			PickRow(index, presets.size, preset.title, selected = look.preset == preset && look.isPreset) {
				onLook { it.applying(preset) }
			}
		}
	}
	val full = saved.size >= USER_PRESETS_MAX
	val undo = editor.undo
	Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
		val rows = saved.size + 1 + (if (undo != null) 1 else 0)
		saved.forEachIndexed { index, preset -> SavedPresetRow(index, rows, preset, preset.isInUse(look), look, onLook, editor) { naming = NameRequest(preset) } }
		if (undo != null) SettingsActionRow(saved.size, rows, R.drawable.ic_replay, "Undo: ${undo.note}", enabled = true, onClick = { editor.takeBack() })
		SettingsActionRow(rows - 1, rows, R.drawable.ic_add, "Save this look as a preset", enabled = !full, onClick = { naming = NameRequest(null) })
	}
	if (full) SettingsFootnote("$USER_PRESETS_MAX presets are saved. Delete one to save another.")
	Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
		ChoiceRow("Size", look.size, SubtitleLook.SIZES, { "$it%" }, 0, 6) { size -> onLook { it.copy(size = size) } }
		ChoiceRow("Font", look.font, SubtitleFont.entries, { it.name }, 1, 6) { font -> onLook { it.copy(font = font) } }
		ChoiceRow("Colour", look.colour, SubtitleColour.entries, { it.title }, 2, 6) { colour -> onLook { it.copy(colour = colour) } }
		ChoiceRow("Edge", look.edge, SubtitleEdge.entries, { it.title() }, 3, 6) { edge -> onLook { it.copy(edge = edge) } }
		SettingsSwitchRow(4, 6, "Bold", look.bold, enabled = true) { bold -> onLook { it.copy(bold = bold) } }
		SettingsSwitchRow(5, 6, "Background", look.box, enabled = true) { box -> onLook { it.copy(box = box) } }
	}
	ChoiceRow("Reveal as Spoken", look.reveal, SubtitleReveal.entries, { it.title }, 0, 1) { mode ->
		onLook { it.copy(reveal = mode) }
	}
	SettingsSwitchRow(0, 1, "Keep the file’s styling", look.keepFileStyle, enabled = true) { keep -> onLook { it.copy(keepFileStyle = keep) } }
	SettingsFootnote(
		"Every text subtitle takes this look, ASS and SSA included. Switch this on to draw ASS and SSA as their file styles them. Picture subtitles keep their own look.",
	)
	naming?.let { request ->
		NamePresetDialog(
			request.preset?.name ?: saved.freshName("My style"),
			taken = { name -> saved.any { it.id != request.preset?.id && it.name.equals(name, ignoreCase = true) } },
			onDismiss = { naming = null },
		) { name ->
			naming = null
			if (request.preset == null) editor.save(name, look) else editor.rename(request.preset, name)
		}
	}
}

/** Who is being named: a saved preset being renamed, or (null) the current look being saved. */
private class NameRequest(val preset: UserSubtitlePreset?)

@Composable
private fun SavedPresetRow(
	index: Int,
	count: Int,
	preset: UserSubtitlePreset,
	selected: Boolean,
	look: SubtitleLook,
	onLook: ((SubtitleLook) -> SubtitleLook) -> Unit,
	editor: SubtitlePresetEditor,
	onRename: () -> Unit,
) {
	var open by remember { mutableStateOf(false) }
	GroupRow(index, count, selected = selected, onClick = { onLook { preset.applied(it) } }) {
		Text(preset.name, style = MaterialTheme.typography.titleMedium, color = lucent.ink, modifier = Modifier.weight(1f))
		if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = "Selected", modifier = Modifier.size(20.dp), tint = lucent.ink)
		Box {
			IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "Options for ${preset.name}", tint = lucent.ink2) }
			DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
				DropdownMenuItem(text = { Text("Rename") }, onClick = { open = false; onRename() })
				DropdownMenuItem(
					text = { Text("Update to the current look") },
					enabled = !preset.look.sameStyling(look),
					onClick = { open = false; editor.update(preset, look) },
				)
				DropdownMenuItem(text = { Text("Delete") }, onClick = { open = false; editor.delete(preset) })
			}
		}
	}
}

@Composable
private fun NamePresetDialog(initial: String, taken: (String) -> Boolean, onDismiss: () -> Unit, onName: (String) -> Unit) {
	var text by remember { mutableStateOf(initial) }
	val name = cleanPresetName(text)
	AlertDialog(
		onDismissRequest = onDismiss,
		title = { Text("Name this preset") },
		text = {
			OutlinedTextField(
				text, { text = it.take(PRESET_NAME_MAX) }, singleLine = true,
				supportingText = { Text(if (name != null && taken(name)) "A preset with this name exists: a number is added." else "Up to $PRESET_NAME_MAX characters.") },
				keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
				keyboardActions = KeyboardActions(onDone = { name?.let(onName) }),
			)
		},
		confirmButton = { TextButton(onClick = { name?.let(onName) }, enabled = name != null) { Text("Save") } },
		dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
	)
}

private fun SubtitleEdge.title() = when (this) {
	SubtitleEdge.None -> "None"
	SubtitleEdge.Outline -> "Outline"
	SubtitleEdge.DropShadow -> "Drop Shadow"
	SubtitleEdge.SoftShadow -> "Soft Shadow"
	SubtitleEdge.Raised -> "Raised"
	SubtitleEdge.Depressed -> "Depressed"
}

/** A row of a list of choices: the chosen one is marked, and one that cannot be chosen is dimmed. */
@Composable
internal fun PickRow(
	index: Int,
	count: Int,
	label: String,
	selected: Boolean,
	detail: String? = null,
	enabled: Boolean = true,
	onClick: () -> Unit,
) {
	GroupRow(index, count, selected = selected, onClick = if (enabled) onClick else null) {
		Column(Modifier.weight(1f)) {
			Text(label, style = MaterialTheme.typography.titleMedium, color = if (enabled) lucent.ink else lucent.ink3)
			if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = lucent.ink2)
		}
		if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = "Selected", modifier = Modifier.size(20.dp), tint = lucent.ink)
	}
}

/** A row that opens another page, showing where it stands now. */
@Composable
internal fun NavRow(index: Int, count: Int, label: String, value: String?, @DrawableRes icon: Int? = null, onClick: () -> Unit) {
	GroupRow(index, count, onClick = onClick) {
		if (icon != null) Icon(painterResource(icon), contentDescription = null, tint = lucent.ink, modifier = Modifier.size(24.dp))
		Text(label, style = MaterialTheme.typography.titleMedium, color = lucent.ink, modifier = Modifier.weight(1f))
		if (value != null) Text(value, style = MaterialTheme.typography.bodyLarge, color = lucent.ink2)
		Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, modifier = Modifier.size(20.dp), tint = lucent.ink2)
	}
}
