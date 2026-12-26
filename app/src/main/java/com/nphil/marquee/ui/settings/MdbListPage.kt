package com.nphil.marquee.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nphil.marquee.AppContainer
import com.nphil.marquee.R
import com.nphil.marquee.container
import com.nphil.marquee.core.MdbListAccount
import com.nphil.marquee.core.mdblistAccount
import com.nphil.marquee.diagnostics.Diag
import com.nphil.marquee.diagnostics.DiagCategory
import com.nphil.marquee.ui.components.ErrorLine
import com.nphil.marquee.ui.components.GroupGap
import com.nphil.marquee.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Settings › Integrations › MDBList: the switch, the key, and what the key has used today. While the switch is off
 * nothing asks MDBList anything.
 */
@Composable
internal fun MdbListPage(contentPadding: PaddingValues) {
	val container = LocalContext.current.container
	val model = viewModel(key = "mdblist") { MdbListEditor(container) }
	if (!model.loaded) return
	var editing by remember { mutableStateOf(false) }
	val focus = LocalFocusManager.current
	LazyColumn(
		modifier = Modifier.fillMaxSize().imePadding(),
		contentPadding = contentPadding,
		verticalArrangement = Arrangement.spacedBy(GroupGap),
	) {
		item(key = "switch") {
			SettingsSwitchRow(0, 1, "MDBList", checked = model.on, enabled = true) {
				focus.clearFocus()
				model.turn(it)
			}
		}
		item(key = "about") {
			SettingsFootnote(
				"Adds IMDb, Critics, Audience and Metacritic scores to titles in Discover, and to Rating in Refine.",
				Modifier.padding(top = Space.s2, bottom = Space.s4),
			)
		}
		item(key = "fields") {
			SettingsFieldRow(
				0, 1, "API Key", model.key, "Required", onChange = model::edit, onFocus = { editing = it },
				imeAction = ImeAction.Done, secret = true, onDone = { focus.clearFocus(); model.look() },
			)
		}
		item(key = "note") {
			val inset = Modifier.padding(top = Space.s2, bottom = Space.s4)
			val error = model.saveProblem
				?: "That is not an MDBList key. A key is letters and digits only.".takeIf { !editing && model.key.isNotBlank() && !model.whole }
			if (error != null) {
				ErrorLine(error, inset.padding(horizontal = Space.s4).semantics { liveRegion = LiveRegionMode.Polite })
			} else {
				SettingsFootnote("The key is free at mdblist.com, under Preferences. It stays on this device.", inset)
			}
		}
		if (model.asks) {
			item(key = "test") {
				SettingsActionRow(0, 1, R.drawable.ic_wifi, "Test Connection", enabled = !model.asking, busy = model.asking, onClick = { focus.clearFocus(); model.look() })
			}
			item(key = "status") {
				val inset = Modifier.padding(top = Space.s2, bottom = Space.s4).semantics { liveRegion = LiveRegionMode.Polite }
				val failure = model.status?.problem?.let { model.status?.message ?: "MDBList didn't answer. Try again in a moment." }
				if (failure != null) ErrorLine(failure, inset.padding(horizontal = Space.s4)) else SettingsFootnote(model.status?.let(::connected) ?: if (model.asking) "Checking the key…" else "Not tested yet.", inset)
			}
		}
	}
}

private fun connected(account: MdbListAccount): String {
	val name = account.name?.takeIf { it.isNotEmpty() }?.let { " as $it" }.orEmpty()
	return "Connected$name · ${account.callsToday ?: 0} of ${account.dailyLimit ?: 0} calls used today"
}

private class MdbListEditor(private val container: AppContainer) : ViewModel() {
	private val store = container.mdblist
	var loaded by mutableStateOf(false)
		private set
	var key by mutableStateOf("")
		private set
	var on by mutableStateOf(false)
		private set

	/** What MDBList last said about this key. */
	var status by mutableStateOf<MdbListAccount?>(null)
		private set
	var asking by mutableStateOf(false)
		private set
	var saveProblem by mutableStateOf<String?>(null)
		private set
	private var edit: Job? = null
	private var ask: Job? = null

	/** The typed text can be a key; MDBList's are letters and digits. */
	val whole: Boolean get() = key.trim().let { text -> text.isNotEmpty() && text.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } }
	val asks: Boolean get() = on && whole

	init {
		viewModelScope.launch {
			store.active()
			key = store.key.value.orEmpty()
			on = store.on.value
			loaded = true
			look()
		}
	}

	/** A whole key is kept at once and checked once typing stops; an empty one is forgotten with the scores it brought. */
	fun edit(value: String) {
		key = value
		edit?.cancel()
		quiet()
		saveProblem = null
		val draft = value.trim()
		if (draft.isNotEmpty() && !whole) return
		edit = viewModelScope.launch {
			guarded { store.save(draft.ifEmpty { null }) } ?: return@launch
			delay(TYPING_MS)
			look()
		}
	}

	fun turn(wanted: Boolean) {
		on = wanted
		quiet()
		viewModelScope.launch {
			if (guarded { store.turn(wanted) } == null) on = store.on.value
			look()
		}
	}

	/** Asks MDBList whose key it is and how many of the day's calls are used. */
	fun look() {
		quiet()
		if (!asks) return
		asking = true
		ask = viewModelScope.launch {
			status = guarded { store.active()?.let { container.core.mdblistAccount(it) } ?: MdbListAccount() }
			asking = false
		}
	}

	private fun quiet() {
		ask?.cancel()
		asking = false
		status = null
	}

	private suspend fun <T : Any> guarded(work: suspend () -> T): T? = try {
		work()
	} catch (e: CancellationException) {
		throw e
	} catch (e: Exception) {
		Diag.warning(DiagCategory.Integration, "mdblist.settings.failed", "error" to e.javaClass.simpleName)
		saveProblem = "That didn't work. Try again."
		null
	}

	private companion object {
		const val TYPING_MS = 600L
	}
}
