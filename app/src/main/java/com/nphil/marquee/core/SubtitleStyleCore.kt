package com.nphil.marquee.core

import androidx.compose.runtime.Immutable
import com.nphil.marquee.data.SubtitleLook
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** A subtitle look a profile saved under a name of its own. */
@Immutable
@Serializable
internal data class SubtitlePreset(val id: String, val name: String, val look: SubtitleLook)

/** A look that comes with the app. */
@Immutable
@Serializable
internal data class BuiltInSubtitlePreset(val id: String, val title: String, val look: SubtitleLook)

/** A profile's style as the bridge keeps it, in text: the look in use and the presets. */
internal data class StoredSubtitleStyle(val look: String?, val presets: String?)

/** Core's `SubtitleStyle`: the look in use, the presets saved, and what the style page offers for them. */
@Immutable
@Serializable
internal data class SubtitleStyle(
	val look: SubtitleLook = SubtitleLook(),
	/** Newest first. */
	val presets: List<SubtitlePreset> = emptyList(),
	val selection: Selection = Selection.BuiltIn,
	/** The id of the preset [selection] is about; null when it is [Selection.Custom]. */
	val selected: String? = look.preset,
	val title: String = "",
	/** The look differs from every preset. */
	val offersSave: Boolean = false,
	val suggestedName: String = "",
	/** The preset Reset goes back to; null while nothing is changed from it. */
	val resetTitle: String? = null,
	/** Every place for a preset is taken. */
	val isFull: Boolean = false,
	/** Both parts in the form they are kept and backed up in. */
	val storedLook: String = "",
	val storedPresets: String = "",
	/** Why the action asked for was not done. */
	val problem: SubtitleNameProblem? = null,
) {
	@Serializable
	enum class Selection {
		@SerialName("builtIn") BuiltIn,
		@SerialName("saved") Saved,

		/** A saved preset was applied and a setting changed since. */
		@SerialName("changed") Changed,
		@SerialName("custom") Custom,
	}

	/** The saved preset in use, changed since or not. */
	val saved: SubtitlePreset? get() = presets.firstOrNull { it.id == selected }
}

/** Why a preset cannot have a name; [taken] is the profile's preset that already has it. */
@Immutable
@Serializable
internal data class SubtitleNameProblem(val kind: Kind, val taken: String? = null, val message: String) {
	@Serializable
	enum class Kind {
		@SerialName("empty") Empty,
		@SerialName("tooLong") TooLong,
		@SerialName("builtIn") BuiltIn,
		@SerialName("taken") Taken,
		@SerialName("full") Full,
	}
}

/** One action of the style page. */
internal enum class SubtitleStyleAction(val wire: String) {
	BuiltIn("builtIn"),
	Saved("saved"),
	Save("save"),
	Update("update"),
	Rename("rename"),
	Delete("delete"),
	Reset("reset"),
}

/** The style [stored] is, after [action] on the preset [id]. Saving over a preset names it in [id]. */
internal suspend fun MarqueeCore.subtitleStyle(
	stored: StoredSubtitleStyle, action: SubtitleStyleAction? = null, id: String? = null, name: String? = null,
): SubtitleStyle = call("subtitles.style", buildJsonObject {
	putJsonObject("stored") {
		putText("look", stored.look)
		putText("presets", stored.presets)
	}
	if (action != null) putJsonObject("action") {
		put("kind", action.wire)
		putText("id", id)
		putText("name", name)
	}
})

/** What stands in the way of [name] for a new preset, or for the preset [id] when it is renamed or replaced. */
internal suspend fun MarqueeCore.subtitlePresetProblem(presets: String, name: String, id: String?): SubtitleNameProblem? =
	call<NameReply>("subtitles.style.name", buildJsonObject {
		put("presets", presets)
		put("name", name)
		putText("id", id)
	}).problem

internal suspend fun MarqueeCore.builtInSubtitlePresets(): List<BuiltInSubtitlePreset> =
	call("subtitles.style.builtIns", buildJsonObject {})

private fun JsonObjectBuilder.putText(key: String, value: String?) {
	if (value != null) put(key, value)
}

@Serializable
private class NameReply(val problem: SubtitleNameProblem? = null)
