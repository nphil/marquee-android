package com.nphil.marquee.ui.subtitles

import android.view.WindowManager
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.nphil.marquee.core.SubtitleNameProblem
import com.nphil.marquee.ui.components.GroupGap
import com.nphil.marquee.ui.player.PickRow
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** A window less high than this leaves room above its keyboard for the field alone, with the buttons beside it. */
private val SHORT_WINDOW = 480.dp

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
	val message = check?.problem?.message.orEmpty()
	val nameField: @Composable (Modifier, @Composable (() -> Unit)?) -> Unit = { modifier, below ->
		NameField(field, below, takesFocus = !choosing, modifier, onDone = finish) { field = it }
	}
	val replaceList: @Composable () -> Unit = {
		if (choosing) {
			Text("Replace", style = MaterialTheme.typography.titleMedium, color = lucent.ink2, modifier = Modifier.padding(start = Space.s1))
			Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
				style.presets.forEachIndexed { index, preset ->
					PickRow(index, style.presets.size, preset.name, selected = replaced == preset.id) { replaced = preset.id }
				}
			}
		}
	}
	val confirm: @Composable () -> Unit = {
		DialogButton(if (taken != null || replaced != null) "Replace" else "Save", finish, Modifier.testTag("style.name.save"), enabled = ready)
	}
	val cancel: @Composable () -> Unit = { DialogButton("Cancel", onClose) }
	val title = if (naming.renames == null) "Save Preset" else "Rename Preset"
	val isShort = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < SHORT_WINDOW
	NameWindow(title, if (isShort) 560.dp else 400.dp, onClose) {
		if (isShort) {
			Column(Modifier.padding(Space.s4), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
				Row(horizontalArrangement = Arrangement.spacedBy(Space.s1), verticalAlignment = Alignment.Top) {
					nameField(Modifier.weight(1f), null)
					// The field's outline starts below the room for its label.
					Row(Modifier.padding(top = Space.s2)) {
						cancel()
						confirm()
					}
				}
				// The message has the whole width, where it stays one line. The buttons stay when the list scrolls.
				if (message.isNotEmpty() || choosing) {
					Column(
						Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
						verticalArrangement = Arrangement.spacedBy(Space.s2),
					) {
						Message(message, Modifier.padding(horizontal = Space.s1))
						replaceList()
					}
				}
			}
		} else {
			Column(Modifier.padding(Space.s6), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
				Text(title, style = MaterialTheme.typography.headlineSmall, color = lucent.ink)
				Column(
					Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
					verticalArrangement = Arrangement.spacedBy(Space.s2),
				) {
					nameField(Modifier.fillMaxWidth()) { Message(message) }
					replaceList()
				}
				Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
					cancel()
					confirm()
				}
			}
		}
	}
}

/**
 * A dialog in a window as large as the screen. One only as large as its content is moved by the system for the
 * keyboard while it also makes room for it, which squeezes the name field.
 */
@Composable
private fun NameWindow(title: String, width: Dp, onClose: () -> Unit, content: @Composable () -> Unit) {
	Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
		val window = (LocalView.current.parent as? DialogWindowProvider)?.window
		LaunchedEffect(window) { window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT) }
		Box(
			Modifier.fillMaxSize().pointerInput(onClose) { detectTapGestures { onClose() } }
				.safeDrawingPadding().padding(horizontal = Space.s6, vertical = Space.s2),
			contentAlignment = Alignment.Center,
		) {
			Surface(
				Modifier.widthIn(max = width).fillMaxWidth().semantics { paneTitle = title }
					// A tap beside the controls is not one beside the dialog.
					.pointerInput(Unit) { detectTapGestures {} },
				shape = AlertDialogDefaults.shape,
				color = AlertDialogDefaults.containerColor,
				content = content,
			)
		}
	}
}

@Composable
private fun NameField(
	value: TextFieldValue, below: @Composable (() -> Unit)?, takesFocus: Boolean, modifier: Modifier, onDone: () -> Unit,
	onChange: (TextFieldValue) -> Unit,
) {
	val focus = remember { FocusRequester() }
	val isFront = LocalWindowInfo.current.isWindowFocused
	// The keyboard only comes for a window that has the focus, which a new dialog does not have yet.
	LaunchedEffect(isFront) { if (isFront && takesFocus) focus.requestFocus() }
	OutlinedTextField(
		value = value,
		onValueChange = onChange,
		modifier = modifier.focusRequester(focus).testTag("style.name"),
		label = { Text("Name") },
		supportingText = below,
		singleLine = true,
		keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
		// Done also puts the keyboard away, which uncovers the presets to replace.
		keyboardActions = KeyboardActions(onDone = {
			onDone()
			defaultKeyboardAction(ImeAction.Done)
		}),
	)
}

@Composable
private fun Message(text: String, modifier: Modifier = Modifier) {
	Text(text, modifier.testTag("style.name.message"), color = lucent.ink2, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun DialogButton(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
	TextButton(onClick, modifier, enabled, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.secondary)) { Text(title) }
}
