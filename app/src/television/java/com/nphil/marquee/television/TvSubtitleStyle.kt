package com.nphil.marquee.television

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.text.Cue
import com.nphil.marquee.AppContainer
import com.nphil.marquee.data.*
import com.nphil.marquee.ui.components.tvFieldNavigation
import com.nphil.marquee.ui.player.TvCaptions
import com.nphil.marquee.ui.theme.lucent
import kotlinx.coroutines.launch

private val alphaSteps = listOf(25, 50, 65, 75, 80, 90, 100)
private val insetSteps = listOf(-4, 0, 4, 8, 12, 16, 20)
private val brightnessSteps = listOf(55, 70, 85, 100)
private val edgeSteps = (1..8).toList()
private val spacingSteps = (70..200 step 5).toList()
private val boxSteps = (0..40 step 2).toList()
private fun <T> List<T>.step(value: T, delta: Int): T = this[Math.floorMod(indexOf(value) + delta, size)]
private enum class Setting(val label: String) {
    Preset("Preset"), Presets("Saved presets"), Size("Size"), Font("Font"), Bold("Bold"), Colour("Colour"), Opacity("Text opacity"), Brightness("Text brightness"),
    Edge("Edge"), EdgeWidth("Edge width"), Box("Background"), BoxColour("Background colour"), BoxOpacity("Background opacity"),
    Radius("Background corners"), Padding("Background padding"), Anchor("Position"), Inset("Distance from edge"), Spacing("Line spacing"),
    Soften("Soften bright text"), Reveal("Reveal as spoken"), KeepFile("Keep the file’s styling"), Reset("Restore preset");
    fun value(s: SubtitleLook, saved: List<UserSubtitlePreset>): String = with(s) { when (this@Setting) {
        Preset -> saved.firstOrNull { it.isInUse(s) }?.name ?: if (isPreset) preset.title else "${preset.title} · Custom"
        Presets -> if (saved.isEmpty()) "None saved" else "${saved.size} of $USER_PRESETS_MAX"
        KeepFile -> onOff(keepFileStyle)
        Size -> "$size%"; Font -> font.name; Bold -> onOff(bold); Colour -> colour.title; Opacity -> "$opacity%"
        Brightness -> "$brightness%"; EdgeWidth -> "$edgeWidth"; Radius -> "$boxRadius"; Padding -> "$boxPadding"; Spacing -> "$lineSpacing%"; Reset -> preset.title
        Edge -> when (edge) { SubtitleEdge.DropShadow -> "Drop shadow"; SubtitleEdge.SoftShadow -> "Soft shadow"; else -> edge.name }
        Box -> if (!box) "None" else if (windowBox) "Window" else "Line"; BoxColour -> backingColour.name; BoxOpacity -> "$boxOpacity%"; Anchor -> if (atTop) "Top" else "Bottom"; Inset -> if (inset == 0) "Standard" else "${if (inset > 0) "+" else ""}$inset%"; Soften -> onOff(softens); Reveal -> reveal.title
    } }
    fun change(s: SubtitleLook, d: Int, saved: List<UserSubtitlePreset>): SubtitleLook = with(s) { when (this@Setting) {
        Preset -> steppedPreset(saved, d)
        Presets -> s
        KeepFile -> copy(keepFileStyle = !keepFileStyle)
        Reset -> applying(preset)
        Brightness -> copy(brightness = brightnessSteps.step(brightness, d)); EdgeWidth -> copy(edgeWidth = edgeSteps.step(edgeWidth, d))
        Radius -> copy(boxRadius = boxSteps.step(boxRadius, d)); Padding -> copy(boxPadding = boxSteps.step(boxPadding, d)); Spacing -> copy(lineSpacing = spacingSteps.step(lineSpacing, d))
        Size -> copy(size = SubtitleLook.SIZES.step(size, d)); Font -> copy(font = SubtitleFont.entries.step(font, d)); Bold -> copy(bold = !bold)
        Colour -> copy(colour = SubtitleColour.entries.step(colour, d)); Opacity -> copy(opacity = alphaSteps.step(opacity, d)); Edge -> copy(edge = SubtitleEdge.entries.step(edge, d))
        Box -> { val next = Math.floorMod((if (!box) 0 else if (windowBox) 2 else 1) + d, 3); copy(box = next != 0, windowBox = next == 2) }
        BoxColour -> copy(backingColour = SubtitleBacking.entries.step(backingColour, d)); BoxOpacity -> copy(boxOpacity = alphaSteps.step(boxOpacity, d))
        Anchor -> copy(atTop = !atTop); Inset -> copy(inset = insetSteps.step(inset, d)); Soften -> copy(softens = !softens); Reveal -> copy(reveal = SubtitleReveal.entries.step(reveal, d))
    } }
    private fun onOff(v: Boolean) = if (v) "On" else "Off"
}

/** The page's levels: the look's own rows, the presets list, one saved preset's actions, and the name box. */
private sealed interface Level {
    data object Look : Level
    data object Presets : Level
    data class Actions(val id: Int) : Level
    data class Naming(val id: Int?) : Level
}

/** One row of the page: [look] is what the preview shows while it has focus; [side] answers Left and Right. */
private class Entry(
    val key: String,
    val label: String,
    val value: String? = null,
    val look: SubtitleLook? = null,
    val dim: Boolean = false,
    val header: Boolean = false,
    val side: ((Int) -> Unit)? = null,
    val click: () -> Unit = {},
)

@Composable internal fun TvSubtitleStyle(container: AppContainer) {
    val session by container.session.state.collectAsStateWithLifecycle()
    val profile = session.user?.uuid
    val look by remember(profile) { container.settings.subtitleLook(profile) }.collectAsStateWithLifecycle(SubtitleLook())
    val saved by remember(profile) { container.settings.subtitlePresets(profile) }.collectAsStateWithLifecycle(emptyList())
    val editor = remember(profile) { SubtitlePresetEditor(container.settings, profile, container.scope) }
    var level by remember { mutableStateOf<Level>(Level.Look) }
    var focused by remember { mutableStateOf<SubtitleLook?>(null) }
    val cues = remember { listOf(Cue.Builder().setText("Did you hear that, too?\nI thought we were alone.").build()) }
    val target = (level as? Level.Actions)?.let { open -> saved.firstOrNull { it.id == open.id } }
    // A preset that is gone (taken away from another screen) leaves its own actions for the list.
    val shown = if (level is Level.Actions && target == null) Level.Presets else level
    BackHandler(shown != Level.Look) {
        level = when (val here = shown) {
            is Level.Naming -> if (here.id == null) Level.Presets else Level.Actions(here.id)
            is Level.Actions -> Level.Presets
            else -> Level.Look
        }
    }
    fun change(next: (SubtitleLook) -> SubtitleLook) { if (profile != null) container.scope.launch { container.settings.updateSubtitleLook(profile, next) } }
    val rows = remember(look.box, look.edge) { Setting.entries.filterNot {
        (!look.box && it in setOf(Setting.BoxColour, Setting.BoxOpacity, Setting.Radius, Setting.Padding)) ||
            (look.edge == SubtitleEdge.None && it == Setting.EdgeWidth)
    } }
    val entries: List<Entry> = when (shown) {
        Level.Look -> rows.map { row ->
            Entry(row.name, row.label, row.value(look, saved), side = { d -> change { row.change(it, d, saved) } },
                click = { if (row == Setting.Presets) level = Level.Presets else change { row.change(it, 1, saved) } })
        }
        Level.Presets -> buildList {
            add(Entry("h.builtin", "Built-in", header = true))
            for (preset in SubtitlePreset.entries) {
                add(Entry("b.${preset.name}", preset.title, if (look.isPreset && look.preset == preset) "In use" else null, look = look.applying(preset),
                    click = { change { it.applying(preset) } }))
            }
            add(Entry("h.yours", "Yours", header = true))
            editor.undo?.let { undo -> add(Entry("undo", "Undo", undo.note, click = { editor.takeBack() })) }
            for (preset in saved) add(Entry("u.${preset.id}", preset.name, if (preset.isInUse(look)) "In use" else "›", look = preset.applied(look),
                side = { d -> if (d > 0) level = Level.Actions(preset.id) }, click = { change { preset.applied(it) } }))
            val full = saved.size >= USER_PRESETS_MAX
            add(Entry("save", "Save this look as a preset", if (full) "Full: $USER_PRESETS_MAX of $USER_PRESETS_MAX" else null, dim = full,
                click = { if (!full) level = Level.Naming(null) }))
        }
        is Level.Actions -> {
            val preset = requireNotNull(target)
            val current = preset.look.sameStyling(look)
            listOf(
                Entry("rename", "Rename", click = { level = Level.Naming(preset.id) }),
                Entry("update", "Update to the current look", if (current) "Already the current look" else null, dim = current,
                    click = { if (!current) { editor.update(preset, look); level = Level.Presets } }),
                Entry("delete", "Delete", click = { editor.delete(preset); level = Level.Presets }),
            )
        }
        is Level.Naming -> emptyList()
    }
    val first = remember { FocusRequester() }
    val firstFocusable = entries.indexOfFirst { !it.header }
    val shape = RoundedCornerShape(12.dp)
    val title = when (shown) {
        Level.Look -> "Subtitle Style"
        Level.Presets -> "Presets"
        is Level.Actions -> target?.name.orEmpty()
        is Level.Naming -> if (shown.id == null) "Name this preset" else "Rename preset"
    }
    Row(Modifier.fillMaxSize().background(lucent.canvas).padding(32.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = lucent.ink, style = MaterialTheme.typography.headlineLarge, maxLines = 1)
            key(shown::class, (shown as? Level.Actions)?.id) {
                var initialFocus by remember { mutableStateOf(true) }
                if (shown is Level.Naming) {
                    val editing = shown.id?.let { id -> saved.firstOrNull { it.id == id } }
                    NameBox(
                        initial = editing?.name ?: saved.freshName("My style"), selectAll = editing == null, first = first,
                        taken = { name -> saved.any { it.id != shown.id && it.name.equals(name, ignoreCase = true) } },
                        onDone = { name ->
                            if (editing == null) editor.save(name, look) else editor.rename(editing, name)
                            level = if (editing == null) Level.Presets else Level.Actions(editing.id)
                        },
                        onCancel = { level = if (editing == null) Level.Presets else Level.Actions(editing.id) },
                    )
                } else LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(entries.size, key = { entries[it].key }) { i ->
                        val entry = entries[i]
                        if (entry.header) {
                            Text(entry.label, Modifier.padding(top = 8.dp, start = 4.dp), color = lucent.accentText, style = MaterialTheme.typography.labelLarge)
                            return@items
                        }
                        var active by remember { mutableStateOf(false) }
                        Row(Modifier.fillMaxWidth().then(if (i == firstFocusable) Modifier.focusRequester(first) else Modifier)
                            .onFocusChanged { active = it.isFocused; if (it.isFocused) focused = entry.look else if (focused == entry.look) focused = null }
                            .onPreviewKeyEvent { event ->
                                val side = entry.side ?: return@onPreviewKeyEvent false
                                val delta = when (event.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> return@onPreviewKeyEvent false }
                                if (event.type == KeyEventType.KeyDown) side(delta)
                                true
                            }.clip(shape).background(if (active) lucent.glassRaised else lucent.sheet)
                            .then(if (active) Modifier.border(2.dp, lucent.accent, shape) else Modifier)
                            .clickable { entry.click() }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(entry.label, Modifier.weight(1f), color = if (entry.dim) lucent.ink3 else lucent.ink)
                            if (entry.value != null) Text(entry.value, color = if (active) lucent.accentText else lucent.ink2)
                        }
                        if (i == firstFocusable && initialFocus) LaunchedEffect(Unit) { first.requestFocus(); initialFocus = false }
                    }
                }
            }
        }
        Column(Modifier.weight(1f).align(Alignment.CenterVertically), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Text subtitle preview", color = lucent.accentText, style = MaterialTheme.typography.titleMedium)
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(shape).background(Brush.linearGradient(listOf(lucent.accent, lucent.glassRaised, lucent.canvas)))) {
                TvCaptions(cues, focused ?: look, false, Modifier.fillMaxSize())
            }
            Text(
                if (look.restylesFiles) "Saved for this profile. ASS/SSA subtitles take this look too. Picture subtitles keep their own."
                else if (look.keepFileStyle) "Saved for this profile. ASS/SSA subtitles are drawn as their file sets them. Picture subtitles keep their own."
                else "Saved for this profile. Pick any other look and ASS/SSA subtitles take it too. Picture subtitles keep their own.",
                color = lucent.ink2,
            )
        }
    }
}

/** The name being typed for a saved preset, with its Save and Cancel rows. OK on the keyboard's Done saves too. */
@Composable private fun NameBox(
    initial: String,
    selectAll: Boolean,
    first: FocusRequester,
    taken: (String) -> Boolean,
    onDone: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var text by remember { mutableStateOf(TextFieldValue(initial, if (selectAll) TextRange(0, initial.length) else TextRange(initial.length))) }
    val name = cleanPresetName(text.text)
    val shape = RoundedCornerShape(12.dp)
    var active by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicTextField(
            text, { text = it },
            Modifier.fillMaxWidth().focusRequester(first).tvFieldNavigation().onFocusChanged { active = it.isFocused }
                .clip(shape).background(if (active) lucent.glassRaised else lucent.sheet)
                .then(if (active) Modifier.border(2.dp, lucent.accent, shape) else Modifier).padding(horizontal = 12.dp, vertical = 12.dp),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = lucent.ink),
            cursorBrush = SolidColor(lucent.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (name != null) onDone(name) }),
        )
        Text(
            if (name != null && taken(name)) "A preset with this name exists: a number is added." else "Up to $PRESET_NAME_MAX characters.",
            Modifier.padding(start = 4.dp), color = lucent.ink2, style = MaterialTheme.typography.bodyMedium,
        )
        NameAction("Save", name != null) { name?.let(onDone) }
        NameAction("Cancel", true, onCancel)
    }
    LaunchedEffect(Unit) { first.requestFocus() }
}

@Composable private fun NameAction(label: String, enabled: Boolean, run: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    var on by remember { mutableStateOf(false) }
    Text(label, Modifier.fillMaxWidth().onFocusChanged { on = it.isFocused }.clip(shape)
        .background(if (on) lucent.glassRaised else lucent.sheet).then(if (on) Modifier.border(2.dp, lucent.accent, shape) else Modifier)
        .clickable(enabled = enabled) { run() }.padding(horizontal = 12.dp, vertical = 8.dp), color = if (enabled) lucent.ink else lucent.ink3)
}
