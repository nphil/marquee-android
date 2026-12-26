package com.nphil.marquee.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nphil.marquee.AppContainer
import com.nphil.marquee.R
import com.nphil.marquee.container
import com.nphil.marquee.core.NzbGetLink
import com.nphil.marquee.core.ServiceCheck
import com.nphil.marquee.core.nzbgetAddress
import com.nphil.marquee.core.nzbgetStatus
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
 * Settings › Integrations › NZBGet: the switch, the address and login, and whether it answers. While the switch is off
 * nothing asks the server anything.
 */
@Composable
internal fun NzbGetPage(contentPadding: PaddingValues) {
	val container = LocalContext.current.container
	val model = viewModel(key = "nzbget") { NzbGetEditor(container) }
	if (!model.loaded) return
	var editingAddress by remember { mutableStateOf(false) }
	val focus = LocalFocusManager.current
	LazyColumn(
		modifier = Modifier.fillMaxSize().imePadding(),
		contentPadding = contentPadding,
		verticalArrangement = Arrangement.spacedBy(GroupGap),
	) {
		item(key = "switch") {
			SettingsSwitchRow(0, 1, "NZBGet", checked = model.on, enabled = true) {
				focus.clearFocus()
				model.turn(it)
			}
		}
		item(key = "about") {
			SettingsFootnote(
				"Shows how fast a title is downloading. How far it is comes from Radarr and Sonarr.",
				Modifier.padding(top = Space.s2, bottom = Space.s4),
			)
		}
		item(key = "fields") {
			Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
				SettingsFieldRow(
					0, 3, "Address", model.address, "https://nzbget.local", onChange = model::editAddress,
					onFocus = { editingAddress = it }, keyboardType = KeyboardType.Uri,
				)
				SettingsFieldRow(1, 3, "User Name", model.username, "Optional", onChange = model::editUsername)
				SettingsFieldRow(
					2, 3, "Password", model.password, "Optional", onChange = model::editPassword,
					imeAction = ImeAction.Done, secret = true, onDone = { focus.clearFocus(); model.look() },
				)
			}
		}
		item(key = "note") {
			val inset = Modifier.padding(top = Space.s2, bottom = Space.s4)
			val problem = model.parsed?.problem?.takeUnless { model.address.isBlank() || editingAddress }
			val error = model.saveProblem ?: problem?.let(::serviceAddressProblem)
			if (error != null) {
				ErrorLine(error, inset.padding(horizontal = Space.s4).semantics { liveRegion = LiveRegionMode.Polite })
			} else {
				SettingsFootnote("The login is NZBGet's control user name and password. It stays on this device.", inset)
			}
		}
		if (model.asks) {
			item(key = "test") {
				SettingsActionRow(0, 1, R.drawable.ic_wifi, "Test Connection", enabled = !model.asking, busy = model.asking, onClick = { focus.clearFocus(); model.look() })
			}
			item(key = "status") {
				val inset = Modifier.padding(top = Space.s2, bottom = Space.s4).semantics { liveRegion = LiveRegionMode.Polite }
				val failure = model.status?.problem?.let { connectionProblem(it) }
				if (failure != null) ErrorLine(failure, inset.padding(horizontal = Space.s4)) else SettingsFootnote(model.status?.version?.let { "Connected · NZBGet $it" } ?: if (model.asking) "Checking NZBGet…" else "Not tested yet.", inset)
			}
		}
	}
}

private fun connectionProblem(problem: String): String = when (problem) {
	"badLogin" -> "NZBGet refused the login. The address answers, but the user name or password is wrong."
	"notNZBGet" -> "That is not NZBGet. The address answers, but not like NZBGet. Check the address and its port."
	else -> "Can't reach NZBGet. Check the address, and that this device is on the same network."
}

private class NzbGetEditor(private val container: AppContainer) : ViewModel() {
	private val store = container.nzbget
	var loaded by mutableStateOf(false)
		private set
	var address by mutableStateOf("")
		private set
	var username by mutableStateOf("")
		private set
	var password by mutableStateOf("")
		private set
	var on by mutableStateOf(false)
		private set
	var parsed by mutableStateOf<ServiceCheck?>(null)
		private set

	/** What NZBGet last said about this address and login. */
	var status by mutableStateOf<ServiceCheck?>(null)
		private set
	var asking by mutableStateOf(false)
		private set
	var saveProblem by mutableStateOf<String?>(null)
		private set
	private var edit: Job? = null
	private var ask: Job? = null

	/** On with a whole address, so there is something to ask. */
	val asks: Boolean get() = on && parsed?.address != null

	init {
		viewModelScope.launch {
			store.active()
			store.link.value?.let { link ->
				address = link.address
				username = link.username
				password = link.password
				parsed = ServiceCheck(address = link.address)
			}
			on = store.on.value
			loaded = true
			look()
		}
	}

	fun editAddress(value: String) { address = value; changed() }
	fun editUsername(value: String) { username = value; changed() }
	fun editPassword(value: String) { password = value; changed() }

	/** A draft with a whole address is kept at once; NZBGet is asked once typing stops. An empty address forgets it. */
	private fun changed() {
		edit?.cancel()
		quiet()
		saveProblem = null
		val draft = NzbGetLink(address, username.trim(), password)
		edit = viewModelScope.launch {
			if (draft.address.isBlank()) {
				parsed = null
				guarded { store.save(null) }
				return@launch
			}
			val value = guarded { container.core.nzbgetAddress(draft) } ?: return@launch
			parsed = value
			val whole = value.address ?: return@launch
			guarded { store.save(draft.copy(address = whole)) } ?: return@launch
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

	/** Asks NZBGet for its version. */
	fun look() {
		quiet()
		if (!asks) return
		asking = true
		ask = viewModelScope.launch {
			status = guarded { store.active()?.let { container.core.nzbgetStatus(it) } ?: ServiceCheck() }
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
		Diag.warning(DiagCategory.Integration, "nzbget.settings.failed", "error" to e.javaClass.simpleName)
		saveProblem = "That didn't work. Try again."
		null
	}

	private companion object {
		const val TYPING_MS = 600L
	}
}
