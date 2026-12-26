package com.nphil.marquee.ui.subtitles

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nphil.marquee.AppContainer
import com.nphil.marquee.R
import com.nphil.marquee.core.BuiltInSubtitlePreset
import com.nphil.marquee.core.SubtitleStyle
import com.nphil.marquee.data.SubtitleAnchor
import com.nphil.marquee.data.SubtitleBackground
import com.nphil.marquee.data.SubtitleBoxColour
import com.nphil.marquee.data.SubtitleColour
import com.nphil.marquee.data.SubtitleEdge
import com.nphil.marquee.data.SubtitleFont
import com.nphil.marquee.data.SubtitleLook
import com.nphil.marquee.data.SubtitleReveal
import com.nphil.marquee.ui.components.BrowseList
import com.nphil.marquee.ui.components.ChoiceRow
import com.nphil.marquee.ui.components.GroupGap
import com.nphil.marquee.ui.components.PillButton
import com.nphil.marquee.ui.components.ToastBar
import com.nphil.marquee.ui.player.SUBTITLE_PICTURE
import com.nphil.marquee.ui.player.SubtitleFonts
import com.nphil.marquee.ui.player.SubtitleLine
import com.nphil.marquee.ui.settings.AppearanceSwitch
import com.nphil.marquee.ui.settings.Heading
import com.nphil.marquee.ui.settings.SettingsActionRow
import com.nphil.marquee.ui.settings.SettingsFootnote
import com.nphil.marquee.ui.settings.SettingsSwitchRow
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** A page less high than this has the sample picture beside the settings instead of above them. */
private val SHORT_PAGE = 480.dp

/** The most of the page's height the sample picture takes. */
private const val PREVIEW_SHARE = 0.4f

/** Settings, Subtitle Style (DESIGN §8.7): a sample picture that stays in view, and the page the player has too. */
@Composable
internal fun SubtitleStylePage(container: AppContainer, profile: String?, contentPadding: PaddingValues) {
	val editor = rememberSubtitleStyleEditor(container, profile)
	BoxWithConstraints(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
		val bottom = contentPadding.calculateBottomPadding()
		if (maxHeight < SHORT_PAGE) {
			Row(Modifier.fillMaxSize()) {
				Box(Modifier.weight(0.45f).fillMaxHeight().padding(start = Space.inset, bottom = bottom), contentAlignment = Alignment.TopCenter) {
					SubtitlePreview(editor, Modifier.fillMaxWidth())
				}
				SubtitleStyleControls(editor, Modifier.weight(0.55f).fillMaxHeight(), Space.inset, bottom, hasPreview = true)
			}
		} else {
			val height = maxHeight * PREVIEW_SHARE
			Column(Modifier.fillMaxSize()) {
				Box(Modifier.fillMaxWidth().padding(horizontal = Space.inset), contentAlignment = Alignment.TopCenter) {
					SubtitlePreview(editor, Modifier.heightIn(max = height))
				}
				SubtitleStyleControls(editor, Modifier.weight(1f).fillMaxWidth(), Space.inset, bottom, hasPreview = true)
			}
		}
	}
}

/**
 * The presets and every setting of the look, with what can be saved at the foot. The foot is outside the list, so
 * nothing in it moves when it comes. [inset] is the room beside the rows and [bottom] what the page keeps clear below;
 * [onTouch] hears that the person is still busy with a name, which is typed in a window of its own.
 */
@Composable
internal fun SubtitleStyleControls(
	editor: SubtitleStyleEditor, modifier: Modifier, inset: Dp, bottom: Dp, hasPreview: Boolean = false, onTouch: () -> Unit = {},
) {
	val builtIns by produceState(emptyList<BuiltInSubtitlePreset>(), editor) { value = editor.builtIns() }
	val toast by editor.toasts.current.collectAsStateWithLifecycle()
	val style = editor.style
	val hasFoot = toast != null || style.offersSave || style.selection == SubtitleStyle.Selection.Changed
	val list = rememberLazyListState()
	LaunchedEffect(editor.saves) { if (editor.saves > 0) list.animateScrollToItem(0) }
	Column(modifier) {
		BrowseList(
			state = list,
			modifier = Modifier.weight(1f).fillMaxWidth().testTag("style.list"),
			contentPadding = PaddingValues(top = Space.s2, bottom = if (hasFoot) Space.s4 else bottom + Space.s4),
		) {
			// One item: a list keeps its first item in place, so a shelf of its own would come in above, out of sight.
			item(key = "presets") {
				Column {
					if (style.presets.isNotEmpty()) {
						Title("Your Presets", inset)
						SavedPresetShelf(editor, inset)
					}
					Title(if (style.presets.isEmpty()) "Presets" else "Built In", inset)
					BuiltInPresetShelf(builtIns, editor, inset)
				}
			}
			styleRows(editor.style.look, editor::set, inset)
			if (hasPreview) item(key = "preview") {
				StyleGroup(
					"Preview", inset,
					{ i, n -> ChoiceRow("Sample Text", editor.sample, SubtitleSample.entries, { it.title }, i, n) { editor.sample = it } },
					{ i, n -> ChoiceRow("Sample Scene", editor.scene, SubtitleScene.entries, { it.title }, i, n) { editor.scene = it } },
				)
			}
			style.resetTitle?.let { title ->
				item(key = "reset") {
					Box(Modifier.padding(start = inset, end = inset, top = Space.s6)) {
						SettingsActionRow(0, 1, R.drawable.ic_restart_alt, "Reset to $title", enabled = true, onClick = editor::reset)
					}
				}
			}
		}
		if (hasFoot) Foot(inset, bottom) {
			val saved = style.saved
			val shown = toast
			when {
				shown != null -> ToastBar(shown, onUndo = editor.toasts::undo)
				style.selection == SubtitleStyle.Selection.Changed && saved != null ->
					ChangedButtons(saved.name, style.offersSave, update = { editor.update(saved) }) { editor.naming = SubtitleNaming(style.suggestedName) }
				else -> PillButton("Save as Preset", onClick = { editor.naming = SubtitleNaming(style.suggestedName) }, modifier = Modifier.testTag("style.save"))
			}
		}
	}
	editor.naming?.let { naming ->
		SubtitleNameDialog(naming, editor, onTouch, onClose = { editor.naming = null })
	}
}

/** Update and Save as New side by side, or one above the other when a long name or large text needs the width. */
@Composable
private fun ChangedButtons(name: String, savesNew: Boolean, update: () -> Unit, saveNew: () -> Unit) {
	Layout(
		content = {
			PillButton("Update “$name”", update, Modifier.testTag("style.update"))
			if (savesNew) {
				FilledTonalButton(onClick = saveNew, modifier = Modifier.heightIn(min = Size.target).testTag("style.saveNew")) {
					Text("Save as New", style = MaterialTheme.typography.labelLarge)
				}
			}
		},
	) { buttons, constraints ->
		val gap = Space.s2.roundToPx()
		val share = (constraints.maxWidth - gap * (buttons.size - 1)) / buttons.size
		val fits = buttons.all { it.maxIntrinsicWidth(Constraints.Infinity) <= share }
		val width = if (fits) share else constraints.maxWidth
		val placed = buttons.map { it.measure(Constraints(minWidth = width, maxWidth = width)) }
		val height = if (fits) placed.maxOf { it.height } else placed.sumOf { it.height } + gap * (placed.size - 1)
		layout(constraints.maxWidth, height) {
			var next = 0
			for (button in placed) {
				if (fits) button.placeRelative(next, 0) else button.placeRelative(0, next)
				next += gap + if (fits) button.width else button.height
			}
		}
	}
}

@Composable
private fun Foot(inset: Dp, bottom: Dp, content: @Composable () -> Unit) {
	val edge = lucent.edge
	Box(
		Modifier
			.fillMaxWidth()
			.drawBehind { drawLine(edge, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
			.padding(start = inset, end = inset, top = Space.s2, bottom = bottom + Space.s2),
		contentAlignment = Alignment.Center,
	) { content() }
}

/** A 16:9 picture that scales the subtitle as the player does. A tap shows the next sample. */
@Composable
private fun SubtitlePreview(editor: SubtitleStyleEditor, modifier: Modifier) {
	val look = editor.style.look
	val sample = editor.sample
	val top = look.anchor == SubtitleAnchor.Top
	BoxWithConstraints(
		modifier
			.aspectRatio(16f / 9f)
			.clip(RoundedCornerShape(Radius.tile))
			.background(editor.scene.picture)
			.clickable { editor.sample = sample.next }
			.clearAndSetSemantics { },
	) {
		val height = with(LocalDensity.current) { maxHeight.toPx() }
		Box(
			Modifier.fillMaxSize().padding(horizontal = maxWidth * 0.06f, vertical = maxHeight * (look.edgeDistance / SUBTITLE_PICTURE)),
			contentAlignment = if (top) Alignment.TopCenter else Alignment.BottomCenter,
		) { SubtitleLine(sample.text, look, height) }
		Text(
			"Sample ${sample.ordinal + 1} of ${SubtitleSample.entries.size} · ${sample.title}",
			style = MaterialTheme.typography.labelSmall,
			color = Color.White,
			modifier = Modifier
				.align(if (top) Alignment.BottomStart else Alignment.TopStart)
				.absolutePadding(Space.s2, Space.s2, Space.s2, Space.s2)
				.background(Color.Black.copy(alpha = 0.5f), CircleShape)
				.padding(horizontal = Space.s2, vertical = Space.s1),
		)
	}
}

@Composable
private fun Title(text: String, inset: Dp) {
	Box(Modifier.padding(horizontal = inset)) { Heading(text) }
}

@Composable
private fun StyleGroup(title: String, inset: Dp, vararg rows: @Composable (Int, Int) -> Unit, note: String? = null) {
	Column(Modifier.fillMaxWidth()) {
		Title(title, inset)
		Column(Modifier.padding(horizontal = inset), verticalArrangement = Arrangement.spacedBy(GroupGap)) {
			rows.forEachIndexed { index, row -> row(index, rows.size) }
		}
		if (note != null) SettingsFootnote(note, Modifier.padding(start = inset, end = inset, top = Space.s2))
	}
}

private val percent: (Int) -> String = { "$it%" }
private val pixels: (Int) -> String = { "$it px" }

private fun LazyListScope.styleRows(look: SubtitleLook, set: ((SubtitleLook) -> SubtitleLook) -> Unit, inset: Dp) {
	item(key = "text") {
		StyleGroup(
			"Text", inset,
			{ i, n -> FontRow(look, set, i, n) },
			{ i, n -> ChoiceRow("Size", look.size, SubtitleLook.SIZES, percent, i, n) { size -> set { it.copy(size = size) } } },
			{ i, n -> ChoiceRow("Colour", look.colour, SubtitleColour.entries, { it.title }, i, n) { colour -> set { it.copy(colour = colour) } } },
			{ i, n -> SettingsSwitchRow(i, n, "Bold", look.isBold, enabled = true) { bold -> set { it.copy(isBold = bold) } } },
		)
	}
	item(key = "outline") {
		val rows = buildList<@Composable (Int, Int) -> Unit> {
			add { i, n -> ChoiceRow("Edge Style", look.edge, SubtitleEdge.entries, { it.title }, i, n) { edge -> set { it.copy(edge = edge) } } }
			if (look.edge != SubtitleEdge.None) add { i, n ->
				ChoiceRow("Edge Width", look.edgeWidth, SubtitleLook.EDGE_WIDTHS, pixels, i, n) { width -> set { it.copy(edgeWidth = width) } }
			}
		}
		StyleGroup("Outline", inset, *rows.toTypedArray())
	}
	item(key = "background") {
		val rows = buildList<@Composable (Int, Int) -> Unit> {
			add { i, n ->
				ChoiceRow("Background", look.background, SubtitleBackground.entries, { it.title }, i, n) { box -> set { it.copy(background = box) } }
			}
			if (look.background != SubtitleBackground.None) {
				add { i, n ->
					ChoiceRow("Colour", look.backgroundColour, SubtitleBoxColour.entries, { it.title }, i, n) { colour -> set { it.copy(backgroundColour = colour) } }
				}
				add { i, n ->
					ChoiceRow("Opacity", look.backgroundOpacity, SubtitleLook.OPACITIES, percent, i, n) { opacity -> set { it.copy(backgroundOpacity = opacity) } }
				}
				add { i, n ->
					ChoiceRow("Rounded Corners", look.cornerRadius, SubtitleLook.CORNER_RADII, { if (it == 0) "Square" else pixels(it) }, i, n) { radius ->
						set { it.copy(cornerRadius = radius) }
					}
				}
				add { i, n -> ChoiceRow("Padding", look.padding, SubtitleLook.PADDINGS, pixels, i, n) { padding -> set { it.copy(padding = padding) } } }
			}
		}
		StyleGroup("Background", inset, *rows.toTypedArray())
	}
	item(key = "position") {
		StyleGroup(
			"Position", inset,
			{ i, n -> ChoiceRow("Position", look.anchor, SubtitleAnchor.entries, { it.title }, i, n) { anchor -> set { it.copy(anchor = anchor) } } },
			{ i, n ->
				ChoiceRow("Edge Distance", look.edgeDistance, SubtitleLook.EDGE_DISTANCES, pixels, i, n) { distance -> set { it.copy(edgeDistance = distance) } }
			},
			{ i, n ->
				ChoiceRow("Line Spacing", look.lineSpacing, SubtitleLook.LINE_SPACINGS, percent, i, n) { spacing -> set { it.copy(lineSpacing = spacing) } }
			},
			note = "Distances are pixels of a 1080-line picture and scale with the video’s height.",
		)
	}
	item(key = "more") {
		StyleGroup(
			"More", inset,
			{ i, n -> ChoiceRow("Opacity", look.opacity, SubtitleLook.OPACITIES, percent, i, n) { opacity -> set { it.copy(opacity = opacity) } } },
			{ i, n ->
				AppearanceSwitch(i, n, "Soften Brightness", "Keeps the text just under full brightness", look.blendsWithVideo) { on ->
					set { it.copy(blendsWithVideo = on) }
				}
			},
			{ i, n -> ChoiceRow("Reveal as Spoken", look.reveal, SubtitleReveal.entries, { it.title }, i, n) { reveal -> set { it.copy(reveal = reveal) } } },
			{ i, n ->
				ChoiceRow("File Styling", look.keepsFileStyling, listOf(true, false), { if (it) "Keep" else "My Look" }, i, n) { keep ->
					set { it.copy(keepsFileStyling = keep) }
				}
			},
			note = "Keep uses a styled file’s own colours. My Look uses the colours selected here; meaningful italics and bold remain.",
		)
	}
}

/** The fonts, each named in itself. Avenir Next is listed only where a preset from an iPhone has it. */
@Composable
private fun FontRow(look: SubtitleLook, set: ((SubtitleLook) -> SubtitleLook) -> Unit, index: Int, count: Int) {
	val assets = LocalContext.current.assets
	val fonts = remember(look.font) { SubtitleFont.entries.filter { it != SubtitleFont.AvenirNext || it == look.font } }
	ChoiceRow(
		"Font", look.font, fonts, { it.title }, index, count,
		optionStyle = { TextStyle(fontFamily = FontFamily(SubtitleFonts.typeface(assets, it, bold = false))) },
	) { font -> set { it.copy(font = font) } }
}
