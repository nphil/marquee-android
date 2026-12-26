package com.nphil.marquee.ui.subtitles

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nphil.marquee.AppContainer
import com.nphil.marquee.core.BuiltInSubtitlePreset
import com.nphil.marquee.core.SubtitleNameProblem
import com.nphil.marquee.core.SubtitlePreset
import com.nphil.marquee.core.SubtitleStyle
import com.nphil.marquee.core.SubtitleStyleAction
import com.nphil.marquee.data.SubtitleLook
import com.nphil.marquee.ui.components.ToastCenter
import kotlinx.coroutines.launch

/** What the name dialog is open for: a new preset when [renames] is null, with a name to start from. */
internal class SubtitleNaming(val name: String, val renames: String? = null)

/** What one open Subtitle Style page works with: the profile's style as it is now and every change to it. */
@Stable
internal class SubtitleStyleEditor(private val container: AppContainer, private val profile: String?, current: State<SubtitleStyle>) {
	private val styles = container.subtitleStyles
	val style: SubtitleStyle by current

	/** Undo stands at the foot of the page itself, beside what it is about. */
	val toasts = ToastCenter(container.scope)
	var naming by mutableStateOf<SubtitleNaming?>(null)
	/** Counts the presets saved, to show each new one among the others. */
	var saves by mutableIntStateOf(0)
		private set
	var sample by mutableStateOf(SubtitleSample.Accents)
	var scene by mutableStateOf(SubtitleScene.Daylight)

	suspend fun builtIns(): List<BuiltInSubtitlePreset> = styles.builtIns()

	fun set(change: (SubtitleLook) -> SubtitleLook) = run { styles.change(it, change) }

	fun apply(preset: BuiltInSubtitlePreset) = act(SubtitleStyleAction.BuiltIn, preset.id)

	fun apply(preset: SubtitlePreset) = act(SubtitleStyleAction.Saved, preset.id)

	fun reset() = act(SubtitleStyleAction.Reset)

	fun update(preset: SubtitlePreset) = undoable("Updated “${preset.name}”") { act(SubtitleStyleAction.Update, preset.id) }

	fun delete(preset: SubtitlePreset) = undoable("Deleted “${preset.name}”") { act(SubtitleStyleAction.Delete, preset.id) }

	fun rename(id: String, name: String) = act(SubtitleStyleAction.Rename, id, name)

	/** Saves the look as [name], in the place of the preset [replacing] when there is one. */
	fun save(name: String, replacing: String?) {
		saves++
		val old = style.presets.firstOrNull { it.id == replacing } ?: return act(SubtitleStyleAction.Save, name = name)
		undoable("Replaced “${old.name}”") { act(SubtitleStyleAction.Save, old.id, name) }
	}

	suspend fun problem(name: String, id: String?): SubtitleNameProblem? = styles.problem(style.storedPresets, name, id)

	/** Undo puts the presets back as they were, and leaves the look on screen alone. */
	private fun undoable(message: String, change: () -> Unit) {
		val before = style.storedPresets
		change()
		toasts.show(message, undo = { run { styles.restore(it, before) } })
	}

	private fun act(action: SubtitleStyleAction, id: String? = null, name: String? = null) = run { styles.act(it, action, id, name) }

	/** Runs in the app's own scope, so a change made just before the page closes is still kept. */
	private fun run(change: suspend (String) -> Unit) {
		val profile = profile ?: return
		container.scope.launch { change(profile) }
	}
}

@Composable
internal fun rememberSubtitleStyleEditor(container: AppContainer, profile: String?): SubtitleStyleEditor {
	val style = remember(container, profile) { container.subtitleStyles.style(profile) }.collectAsStateWithLifecycle(SubtitleStyle())
	return remember(container, profile, style) { SubtitleStyleEditor(container, profile, style) }
}
