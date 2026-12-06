package com.nphil.marquee.data

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nphil.marquee.core.CoreJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer

/** Most presets one profile keeps. */
const val USER_PRESETS_MAX = 10

/** The longest name, in characters: the rows that show it have a fixed width. */
const val PRESET_NAME_MAX = 24

/**
 * A look a profile saved under a name. It keeps the styling only: the viewer's brightness, reveal and choice about a
 * file's own styling stay theirs, as they do when a built-in preset is picked.
 */
@Immutable
@Serializable
data class UserSubtitlePreset(val id: Int, val name: String, val look: SubtitleLook) {
	/** This preset picked over [current]. */
	fun applied(current: SubtitleLook): SubtitleLook =
		look.copy(brightness = current.brightness, reveal = current.reveal, keepFileStyle = current.keepFileStyle)

	/** Whether [current] is this preset in use; a built-in preset's name wins over a saved look that happens to match it. */
	fun isInUse(current: SubtitleLook) = !current.isPreset && look.sameStyling(current)
}

/** One edit of a profile's saved list. */
sealed interface PresetChange {
	/** Keeps [look] under [name]; the new preset goes last. */
	data class Save(val name: String, val look: SubtitleLook) : PresetChange
	data class Rename(val id: Int, val name: String) : PresetChange
	data class Update(val id: Int, val look: SubtitleLook) : PresetChange
	data class Delete(val id: Int) : PresetChange

	/** Puts a preset back where it was: the inverse of a delete, and of a rename or an update (the old name and look return). */
	data class Restore(val index: Int, val preset: UserSubtitlePreset) : PresetChange
}

/** A list after a [PresetChange], and the change that takes it back. */
class PresetEdit(val list: List<UserSubtitlePreset>, val undo: PresetChange?)

/** A typed name as it is kept: whitespace collapsed, at most [PRESET_NAME_MAX] characters. Null when nothing is left. */
fun cleanPresetName(raw: String): String? =
	raw.trim().split(Regex("\\s+")).joinToString(" ").take(PRESET_NAME_MAX).trimEnd().takeIf { it.isNotEmpty() }

/** The first "[base] n" from 1 that no saved preset already carries. */
fun List<UserSubtitlePreset>.freshName(base: String): String =
	generateSequence(1) { it + 1 }.map { "$base $it" }.first { name -> none { it.name.equals(name, ignoreCase = true) } }

private fun stored(look: SubtitleLook) = look.copy(brightness = 100, reveal = SubtitleReveal.Off, keepFileStyle = false)

/** [name] made different from every other preset's by a " 2", " 3" … suffix, inside [PRESET_NAME_MAX]. */
private fun List<UserSubtitlePreset>.unique(skip: Int?, name: String): String {
	fun taken(candidate: String) = any { it.id != skip && it.name.equals(candidate, ignoreCase = true) }
	if (!taken(name)) return name
	return generateSequence(2) { it + 1 }.map { n ->
		val suffix = " $n"
		name.take(PRESET_NAME_MAX - suffix.length).trimEnd() + suffix
	}.first { !taken(it) }
}

/** Applies [change]; null when nothing would change (a full list, an unknown id, an empty name, the same value again). */
fun List<UserSubtitlePreset>.edited(change: PresetChange): PresetEdit? = when (change) {
	is PresetChange.Save -> {
		val name = cleanPresetName(change.name)
		if (name == null || size >= USER_PRESETS_MAX) null else {
			val made = UserSubtitlePreset((maxOfOrNull { it.id } ?: 0) + 1, unique(null, name), stored(change.look))
			PresetEdit(this + made, PresetChange.Delete(made.id))
		}
	}
	is PresetChange.Rename -> {
		val held = indexOfFirst { it.id == change.id }
		val name = cleanPresetName(change.name)?.let { unique(change.id, it) }
		if (held < 0 || name == null || name == this[held].name) null
		else PresetEdit(toMutableList().also { it[held] = it[held].copy(name = name) }, PresetChange.Restore(held, this[held]))
	}
	is PresetChange.Update -> {
		val held = indexOfFirst { it.id == change.id }
		if (held < 0 || this[held].look == stored(change.look)) null
		else PresetEdit(toMutableList().also { it[held] = it[held].copy(look = stored(change.look)) }, PresetChange.Restore(held, this[held]))
	}
	is PresetChange.Delete -> {
		val held = indexOfFirst { it.id == change.id }
		if (held < 0) null else PresetEdit(toMutableList().also { it.removeAt(held) }, PresetChange.Restore(held, this[held]))
	}
	is PresetChange.Restore -> {
		val held = indexOfFirst { it.id == change.preset.id }
		when {
			held >= 0 -> if (this[held] == change.preset) null
				else PresetEdit(toMutableList().also { it[held] = change.preset }, null)
			size >= USER_PRESETS_MAX -> null
			else -> PresetEdit(toMutableList().also { it.add(change.index.coerceIn(0, size), change.preset) }, null)
		}
	}
}

/** A list as read back: at most [USER_PRESETS_MAX], names cleaned, an id used twice kept once. */
internal fun List<UserSubtitlePreset>.sanitized(): List<UserSubtitlePreset> {
	val out = ArrayList<UserSubtitlePreset>(minOf(size, USER_PRESETS_MAX))
	for (preset in this) {
		if (out.size == USER_PRESETS_MAX) break
		val name = cleanPresetName(preset.name)
		if (name == null || out.any { it.id == preset.id }) continue
		out += preset.copy(name = name, look = stored(preset.look))
	}
	return out
}

private fun presetsKey(profile: String) = stringPreferencesKey("subtitles.$profile.presets")

internal fun Preferences.subtitlePresets(profile: String?): List<UserSubtitlePreset> {
	val saved = profile?.let { this[presetsKey(it)] } ?: return emptyList()
	return try {
		CoreJson.decodeFromString(ListSerializer(UserSubtitlePreset.serializer()), saved).sanitized()
	} catch (_: SerializationException) {
		emptyList()
	}
}

internal fun MutablePreferences.setSubtitlePresets(profile: String, list: List<UserSubtitlePreset>) {
	if (list.isEmpty()) remove(presetsKey(profile))
	else this[presetsKey(profile)] = CoreJson.encodeToString(ListSerializer(UserSubtitlePreset.serializer()), list)
}

/**
 * The look [delta] places from this one through the built-in presets and then the saved ones, wrapping. The look in use
 * stands where its label puts it, or on the saved preset it matches.
 */
fun SubtitleLook.steppedPreset(saved: List<UserSubtitlePreset>, delta: Int): SubtitleLook {
	val builtIn = SubtitlePreset.entries
	val total = builtIn.size + saved.size
	val here = saved.indexOfFirst { it.isInUse(this) }.takeIf { it >= 0 }?.let { builtIn.size + it } ?: builtIn.indexOf(preset)
	val next = Math.floorMod(here + delta, total)
	return if (next < builtIn.size) applying(builtIn[next]) else saved[next - builtIn.size].applied(this)
}

/** Holds what the last edit of a profile's saved looks can be taken back with, for the page that edits them. */
@Stable
class SubtitlePresetEditor(
	private val settings: AppSettings,
	private val profile: String?,
	private val scope: CoroutineScope,
) {
	class Undo(val note: String, val change: PresetChange)

	var undo: Undo? by mutableStateOf(null)
		private set

	fun save(name: String, look: SubtitleLook) = edit(PresetChange.Save(name, look), null)
	fun rename(preset: UserSubtitlePreset, name: String) = edit(PresetChange.Rename(preset.id, name), "Renamed “${preset.name}”")
	fun update(preset: UserSubtitlePreset, look: SubtitleLook) = edit(PresetChange.Update(preset.id, look), "Updated “${preset.name}”")
	fun delete(preset: UserSubtitlePreset) = edit(PresetChange.Delete(preset.id), "Deleted “${preset.name}”")

	fun takeBack() {
		val last = undo ?: return
		undo = null
		scope.launch { profile?.let { settings.editSubtitlePresets(it, last.change) } }
	}

	private fun edit(change: PresetChange, note: String?) {
		val id = profile ?: return
		scope.launch {
			val made = settings.editSubtitlePresets(id, change) ?: return@launch
			undo = if (note != null && made.undo != null) Undo(note, made.undo) else null
		}
	}
}
