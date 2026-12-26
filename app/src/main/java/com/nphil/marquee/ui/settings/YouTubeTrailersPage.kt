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
import com.nphil.marquee.R
import com.nphil.marquee.container
import com.nphil.marquee.core.YatteeAddress
import com.nphil.marquee.core.YatteeCheck
import com.nphil.marquee.core.YatteeLink
import com.nphil.marquee.core.YatteeWords
import com.nphil.marquee.core.yatteeAddress
import com.nphil.marquee.core.yatteeCheck
import com.nphil.marquee.core.yatteeWords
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
 * Settings › Integrations › YouTube trailers: the switch, the Yattee server's address and login, and whether it answers.
 * The words come from Core. While the switch is off nothing on this page asks the server anything.
 */
@Composable
internal fun YouTubeTrailersPage(contentPadding: PaddingValues) {
	val container = LocalContext.current.container
	val model = viewModel(key = "yattee") { YatteeEditor(container) }
	val words = model.words ?: return
	// The field being typed in: a problem shows once its field is left.
	var editing by remember { mutableStateOf<String?>(null) }
	val focus = LocalFocusManager.current
	LifecycleResumeEffect(model) {
		model.look()
		onPauseOrDispose {}
	}
	fun editing(field: String): (Boolean) -> Unit = { focused ->
		if (focused) editing = field else if (editing == field) editing = null
	}
	val problem = model.parsed?.takeIf { it.problem != null }?.takeUnless {
		when (it.problem) {
			UserName -> model.username.isBlank() || editing == UserName
			Password -> model.password.isEmpty() || editing == Password
			else -> model.address.isBlank() || editing == Address
		}
	}
	LazyColumn(
		modifier = Modifier.fillMaxSize().imePadding(),
		contentPadding = contentPadding,
		verticalArrangement = Arrangement.spacedBy(GroupGap),
	) {
		item(key = "switch") {
			SettingsSwitchRow(0, 1, words.name, checked = model.on, enabled = true) {
				focus.clearFocus()
				model.turn(it)
			}
		}
		item(key = "row") { SettingsFootnote(words.row, Modifier.padding(top = Space.s2, bottom = Space.s4)) }
		item(key = "fields") {
			Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
				SettingsFieldRow(
					0, 3, "Address", model.address, "https://yattee.example.com", onChange = model::editAddress,
					onFocus = editing(Address), keyboardType = KeyboardType.Uri,
				)
				SettingsFieldRow(1, 3, "User Name", model.username, "Required", onChange = model::editUsername, onFocus = editing(UserName))
				SettingsFieldRow(
					2, 3, "Password", model.password, "Required", onChange = model::editPassword, onFocus = editing(Password),
					imeAction = ImeAction.Done, secret = true,
				)
			}
		}
		item(key = "problem") {
			val error = model.saveProblem ?: problem?.message
			if (error != null) {
				ErrorLine(error, Modifier.padding(top = Space.s2, bottom = Space.s4).padding(horizontal = Space.s4).semantics { liveRegion = LiveRegionMode.Polite })
			}
		}
		if (model.asks) item(key = "status") {
			val status = model.status
			Column(Modifier.padding(top = Space.s4), verticalArrangement = Arrangement.spacedBy(GroupGap)) {
				GroupRow(0, 2) {
					Text("Server", style = MaterialTheme.typography.titleMedium, color = lucent.ink)
					Text(
						if (status == null) words.checking else status.problem ?: words.connected,
						style = MaterialTheme.typography.bodyLarge,
						color = if (status?.problem != null) lucent.danger else lucent.ink2,
						textAlign = TextAlign.End,
						modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
					)
				}
				SettingsActionRow(1, 2, R.drawable.ic_wifi, "Test Connection", enabled = status != null, busy = status == null, onClick = { focus.clearFocus(); model.look() })
			}
		}
		item(key = "note") { SettingsFootnote(words.note, Modifier.padding(top = Space.s2)) }
	}
}

// Core's names for the field a problem is in; any other is the address.
private const val Address = "address"
private const val UserName = "username"
private const val Password = "password"

private class YatteeEditor(private val container: AppContainer) : ViewModel() {
	private val store = container.yattee
	var words by mutableStateOf<YatteeWords?>(null)
		private set
	var address by mutableStateOf("")
		private set
	var username by mutableStateOf("")
		private set
	var password by mutableStateOf("")
		private set
	var parsed by mutableStateOf<YatteeAddress?>(null)
		private set
	var on by mutableStateOf(false)
		private set

	/** What the server last said; null while it is being asked. */
	var status by mutableStateOf<YatteeCheck?>(null)
		private set
	var saveProblem by mutableStateOf<String?>(null)
		private set
	private var edit: Job? = null
	private var ask: Job? = null

	/** On with a whole server and login, so there is something to say about it. */
	val asks: Boolean get() = on && parsed?.address != null

	init {
		viewModelScope.launch {
			store.ready()
			store.link.value?.let { link ->
				address = link.address
				username = link.username
				password = link.password
				parsed = YatteeAddress(address = link.address)
			}
			on = store.on.value
			words = container.core.yatteeWords()
			look()
		}
	}

	fun editAddress(value: String) { address = value; changed() }
	fun editUsername(value: String) { username = value; changed() }
	fun editPassword(value: String) { password = value; changed() }

	/** A draft that reads as a server and login is kept at once; the server is asked once typing stops. */
	private fun changed() {
		edit?.cancel()
		ask?.cancel()
		status = null
		saveProblem = null
		val draft = YatteeLink(address, username.trim(), password)
		edit = viewModelScope.launch {
			if (draft.address.isBlank() && draft.username.isEmpty() && draft.password.isEmpty()) {
				parsed = null
				guarded { store.save(null) }
				return@launch
			}
			val value = guarded { container.core.yatteeAddress(draft.address, draft.username, draft.password) } ?: return@launch
			parsed = value
			val whole = value.address ?: return@launch
			guarded { store.save(draft.copy(address = whole)) } ?: return@launch
			delay(TYPING_MS)
			look()
		}
	}

	fun turn(wanted: Boolean) {
		on = wanted
		status = null
		ask?.cancel()
		ask = viewModelScope.launch {
			if (guarded { store.turn(wanted) } == null) on = store.on.value
			if (asks) status = guarded { container.core.yatteeCheck() }
		}
	}

	/** Asks the server whether it takes the login. */
	fun look() {
		if (!asks || !store.active) return
		status = null
		ask?.cancel()
		ask = viewModelScope.launch { status = guarded { container.core.yatteeCheck() } }
	}

	private suspend fun <T : Any> guarded(work: suspend () -> T): T? = try {
		work()
	} catch (e: CancellationException) {
		throw e
	} catch (e: Exception) {
		Diag.warning(DiagCategory.Integration, "yattee.settings.failed", "error" to e.javaClass.simpleName)
		saveProblem = "That didn't work. Try again."
		null
	}

	private companion object {
		const val TYPING_MS = 600L
	}
}
