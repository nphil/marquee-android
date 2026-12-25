package com.nphil.marquee.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nphil.marquee.AppContainer
import com.nphil.marquee.container
import com.nphil.marquee.core.MRayAddress
import com.nphil.marquee.core.MRayConnection
import com.nphil.marquee.core.MRayLink
import com.nphil.marquee.core.MRayWords
import com.nphil.marquee.core.mrayAddress
import com.nphil.marquee.core.mrayStatus
import com.nphil.marquee.core.mrayWords
import com.nphil.marquee.diagnostics.Diag
import com.nphil.marquee.diagnostics.DiagCategory
import com.nphil.marquee.ui.components.ErrorLine
import com.nphil.marquee.ui.components.GroupGap
import com.nphil.marquee.ui.components.GroupRow
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Settings › Integrations › M-Ray: the switch, the server's address and access token, and how the server stands. The
 * words come from Core. While the switch is off nothing on this page asks the server anything.
 */
@Composable
internal fun MRayPage(contentPadding: PaddingValues) {
	val container = LocalContext.current.container
	val model = viewModel(key = "mray") { MRayEditor(container) }
	val words = model.words ?: return
	val on = model.on
	var editingAddress by remember { mutableStateOf(false) }
	var editingToken by remember { mutableStateOf(false) }
	val focus = LocalFocusManager.current
	LifecycleResumeEffect(model) {
		model.look()
		onPauseOrDispose {}
	}
	// A problem shows once its field is left, not while it is being typed.
	val fieldProblem = model.parsed?.problem?.let { problem ->
		if (problem == "token") problem.takeUnless { model.token.isBlank() || editingToken }
		else problem.takeUnless { model.address.isBlank() || editingAddress }
	}
	LazyColumn(
		modifier = Modifier.fillMaxSize().imePadding(),
		contentPadding = contentPadding,
		verticalArrangement = Arrangement.spacedBy(GroupGap),
	) {
		item(key = "switch") {
			SettingsSwitchRow(0, 1, words.name, checked = on, enabled = on || model.ready) {
				focus.clearFocus()
				model.turn(it)
			}
		}
		item(key = "row") { SettingsFootnote(words.row, Modifier.padding(top = Space.s2, bottom = Space.s4)) }
		item(key = "fields") {
			Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
				SettingsFieldRow(
					0, 2, "Address", model.address, "https://mray.example", onChange = model::editAddress,
					onFocus = { editingAddress = it }, keyboardType = KeyboardType.Uri,
				)
				SettingsFieldRow(
					1, 2, "Token", model.token, "From the M-Ray server", onChange = model::editToken, onFocus = { editingToken = it },
					imeAction = ImeAction.Done, secret = true,
				)
			}
		}
		item(key = "problem") {
			val error = model.saveProblem ?: fieldProblem?.let(::addressProblem)
			if (error != null) {
				ErrorLine(error, Modifier.padding(top = Space.s2, bottom = Space.s4).padding(horizontal = Space.s4).semantics { liveRegion = LiveRegionMode.Polite })
			}
		}
		if (on) item(key = "status") {
			val status = model.status
			val connected = status != null && status.problem == null
			val rows = 1 + (if (connected && status.amazon != null) 1 else 0) + (if (connected && status.amazonUsage != null) 1 else 0)
			Column(Modifier.padding(top = Space.s4).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(GroupGap)) {
				FactRow(0, rows, "Server", if (status == null) words.checking else status.problem ?: words.connected, problem = status?.problem != null)
				if (connected) {
					status.amazon?.let { FactRow(1, rows, "Amazon Recognition", it) }
					status.amazonUsage?.let { usage -> UsageRow(rows - 1, rows, usage) }
				}
			}
		}
		item(key = "note") { SettingsFootnote(words.offNote, Modifier.padding(top = Space.s2)) }
	}
}

@Composable
private fun FactRow(index: Int, count: Int, label: String, value: String, problem: Boolean = false) {
	GroupRow(index, count) {
		Text(label, style = MaterialTheme.typography.titleMedium, color = lucent.ink)
		Text(
			value,
			style = MaterialTheme.typography.bodyLarge,
			color = if (problem) lucent.danger else lucent.ink2,
			textAlign = TextAlign.End,
			modifier = Modifier.weight(1f),
		)
	}
}

/** Core's whole sentence, so it has the row to itself. */
@Composable
private fun UsageRow(index: Int, count: Int, usage: String) {
	GroupRow(index, count) { Text(usage, style = MaterialTheme.typography.bodyLarge, color = lucent.ink2, modifier = Modifier.weight(1f)) }
}

private fun addressProblem(problem: String): String = when (problem) {
	"scheme" -> "The address starts with http:// or https://."
	"plaintext" -> "Outside the home network the address must start with https://."
	"token" -> "The token has characters a token cannot have."
	else -> "That is not a server address."
}

private class MRayEditor(private val container: AppContainer) : ViewModel() {
	private val store = container.mray
	var words by mutableStateOf<MRayWords?>(null)
		private set
	var address by mutableStateOf("")
		private set
	var token by mutableStateOf("")
		private set
	var parsed by mutableStateOf<MRayAddress?>(null)
		private set
	var on by mutableStateOf(false)
		private set

	/** What the server last said; null while it is being asked. */
	var status by mutableStateOf<MRayConnection?>(null)
		private set
	var saveProblem by mutableStateOf<String?>(null)
		private set
	private var edit: Job? = null
	private var ask: Job? = null

	/** There is a server to turn on. */
	val ready: Boolean get() = parsed?.address != null

	init {
		viewModelScope.launch {
			store.current()?.let { link ->
				address = link.address
				token = link.token
				parsed = MRayAddress(address = link.address)
			}
			words = container.core.mrayWords()
			store.on.collect { active ->
				if (active && !on && ask?.isActive != true) {
					on = true
					look()
				} else {
					on = active
				}
			}
		}
	}

	fun editAddress(value: String) { address = value; changed() }
	fun editToken(value: String) { token = value; changed() }

	/** A draft that reads as a server is kept at once; the server is asked once typing stops. */
	private fun changed() {
		edit?.cancel()
		parsed = null
		saveProblem = null
		val draft = address
		val secret = token.trim()
		edit = viewModelScope.launch {
			if (draft.isBlank() && secret.isEmpty()) {
				keep(null)
				return@launch
			}
			val value = guarded { container.core.mrayAddress(draft, secret) } ?: return@launch
			parsed = value
			if (value.address == null || !keep(MRayLink(value.address, secret))) return@launch
			delay(TYPING_MS)
			look()
		}
	}

	fun turn(wanted: Boolean) {
		val saving = edit
		on = wanted
		status = null
		ask?.cancel()
		ask = viewModelScope.launch {
			saving?.join()
			if (wanted) {
				val answer = guarded { store.turnOn() }
				status = answer
				if (answer == null) on = store.on.value
			} else {
				guarded { store.turnOff() }
			}
		}
	}

	/** Asks the server how it stands. Core answers without a request while M-Ray is off. */
	fun look() {
		if (!on || !store.on.value) return
		status = null
		ask?.cancel()
		ask = viewModelScope.launch { status = guarded { container.core.mrayStatus() } }
	}

	private suspend fun keep(link: MRayLink?): Boolean = guarded { store.save(link); true } ?: false

	private suspend fun <T : Any> guarded(work: suspend () -> T?): T? = try {
		work()
	} catch (e: CancellationException) {
		throw e
	} catch (e: Exception) {
		Diag.warning(DiagCategory.Integration, "mray.settings.failed", "error" to e.javaClass.simpleName)
		saveProblem = "That didn't work. Try again."
		null
	}

	private companion object {
		const val TYPING_MS = 600L
	}
}
