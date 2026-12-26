package com.nphil.marquee.ui.subtitles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import com.nphil.marquee.core.SubtitleNameProblem
import com.nphil.marquee.ui.components.GroupGap
import com.nphil.marquee.ui.player.PickRow
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** What Core says of a name; [name] and [replaced] are what it was asked about, so an old answer is not taken for a new one. */
private class NameCheck(val name: String, val replaced: String?, val problem: SubtitleNameProblem?)

/**
 * Names a preset. A name that is taken offers to replace that preset, and with every place taken the presets are
 * listed to choose the one to replace.
 */
@Composable
internal fun SubtitleNameDialog(naming: SubtitleNaming, editor: SubtitleStyleEditor, onTouch: () -> Unit, onClose: () -> Unit) {
	val style = editor.style
	val choosing = naming.renames == null && style.isFull
	var field by remember(naming) { mutableStateOf(TextFieldValue(naming.name, TextRange(0, naming.name.length))) }
	var replaced by remember(naming) { mutableStateOf<String?>(null) }
	var check by remember(naming) { mutableStateOf<NameCheck?>(null) }
	val name = field.text
	LaunchedEffect(name, replaced, style.storedPresets) {
		onTouch()
		check = NameCheck(name, replaced, editor.problem(name, naming.renames ?: replaced))
	}
	val taken = check?.problem?.takeIf { it.kind == SubtitleNameProblem.Kind.Taken && naming.renames == null }?.taken
	val ready = check?.let { it.name == name && it.replaced == replaced && (it.problem == null || taken != null) } == true
	val finish = {
		if (ready) {
			if (naming.renames != null) editor.rename(naming.renames, name) else editor.save(name, taken ?: replaced)
			onClose()
		}
	}
	val focus = remember { FocusRequester() }
	LaunchedEffect(Unit) { if (!choosing) focus.requestFocus() }
	AlertDialog(
		onDismissRequest = onClose,
		title = { Text(if (naming.renames == null) "Save Preset" else "Rename Preset") },
		text = {
			Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
				OutlinedTextField(
					value = field,
					onValueChange = { field = it },
					modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("style.name"),
					label = { Text("Name") },
					supportingText = { Text(check?.problem?.message.orEmpty(), color = lucent.ink2, modifier = Modifier.testTag("style.name.message")) },
					singleLine = true,
					keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
					keyboardActions = KeyboardActions(onDone = { finish() }),
				)
				if (choosing) {
					Text("Replace", style = MaterialTheme.typography.titleMedium, color = lucent.ink2, modifier = Modifier.padding(start = Space.s1))
					Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
						style.presets.forEachIndexed { index, preset ->
							PickRow(index, style.presets.size, preset.name, selected = replaced == preset.id) { replaced = preset.id }
						}
					}
				}
			}
		},
		confirmButton = {
			TextButton(
				onClick = finish,
				enabled = ready,
				modifier = Modifier.testTag("style.name.save"),
				colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.secondary),
			) { Text(if (taken != null || replaced != null) "Replace" else "Save") }
		},
		dismissButton = {
			TextButton(onClick = onClose, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.secondary)) { Text("Cancel") }
		},
		titleContentColor = lucent.ink,
		textContentColor = lucent.ink2,
	)
}
