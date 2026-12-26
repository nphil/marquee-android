package com.nphil.marquee.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nphil.marquee.core.BuiltInSubtitlePreset
import com.nphil.marquee.core.CoreJson
import com.nphil.marquee.core.MarqueeCore
import com.nphil.marquee.core.StoredSubtitleStyle
import com.nphil.marquee.core.SubtitleNameProblem
import com.nphil.marquee.core.SubtitleStyle
import com.nphil.marquee.core.SubtitleStyleAction
import com.nphil.marquee.core.builtInSubtitlePresets
import com.nphil.marquee.core.subtitlePresetProblem
import com.nphil.marquee.core.subtitleStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Each Home profile's subtitle look and the presets it saved. Core reads, changes and writes both; this keeps the text
 * it hands back. A look an earlier version stored is read on the way in and kept in Core's form at the next change.
 */
internal class SubtitleStyles(private val settings: AppSettings, private val core: MarqueeCore, scope: CoroutineScope) {
	private val builtInsOnce = scope.async(start = CoroutineStart.LAZY) { core.builtInSubtitlePresets() }

	suspend fun builtIns(): List<BuiltInSubtitlePreset> = builtInsOnce.await()

	fun style(profile: String?): Flow<SubtitleStyle> =
		settings.store.data.map { it.stored(profile) }.distinctUntilChanged().map { core.subtitleStyle(it) }

	fun look(profile: String?): Flow<SubtitleLook> = style(profile).map { it.look }.distinctUntilChanged()

	/** Does [action] and says what stood in its way, or null when it is done. */
	suspend fun act(profile: String, action: SubtitleStyleAction, id: String? = null, name: String? = null): SubtitleNameProblem? {
		var problem: SubtitleNameProblem? = null
		edit(profile) { stored -> core.subtitleStyle(stored, action, id, name).also { problem = it.problem } }
		return problem
	}

	suspend fun change(profile: String, change: (SubtitleLook) -> SubtitleLook) = edit(profile) { stored ->
		val look = change(core.subtitleStyle(stored).look)
		core.subtitleStyle(stored.copy(look = CoreJson.encodeToString(SubtitleLook.serializer(), look)))
	}

	/** Puts the presets back as they were, for Undo. The look in use stays. */
	suspend fun restore(profile: String, presets: String) = edit(profile) { core.subtitleStyle(it.copy(presets = presets)) }

	suspend fun problem(presets: String, name: String, id: String?): SubtitleNameProblem? = core.subtitlePresetProblem(presets, name, id)

	private suspend fun edit(profile: String, change: suspend (StoredSubtitleStyle) -> SubtitleStyle) {
		// Core's first call reads the client identifier from this same store, which would wait for the edit around it.
		core.configure()
		settings.store.edit { prefs -> prefs.write(profile, change(prefs.stored(profile))) }
	}
}

private fun lookKey(profile: String) = stringPreferencesKey("subtitles.$profile.look")

private fun presetsKey(profile: String) = stringPreferencesKey("subtitles.$profile.presets")

private fun Preferences.stored(profile: String?) =
	StoredSubtitleStyle(profile?.let { this[lookKey(it)] }, profile?.let { this[presetsKey(it)] })

private fun MutablePreferences.write(profile: String, style: SubtitleStyle) {
	this[lookKey(profile)] = style.storedLook
	if (style.presets.isEmpty()) remove(presetsKey(profile)) else this[presetsKey(profile)] = style.storedPresets
}
