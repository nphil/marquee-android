package com.nphil.marquee.ui.person

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nphil.marquee.AppContainer
import com.nphil.marquee.core.CoreException
import com.nphil.marquee.core.PersonPage
import com.nphil.marquee.core.PersonSubject
import com.nphil.marquee.core.SeerrReply
import com.nphil.marquee.core.personClose
import com.nphil.marquee.core.personGallery
import com.nphil.marquee.core.personNext
import com.nphil.marquee.core.personOpen
import com.nphil.marquee.core.personReload
import com.nphil.marquee.diagnostics.Diag
import com.nphil.marquee.diagnostics.DiagCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One performer page: what Core knows of [subject], from the picture that was tapped to the last photo found. */
internal class PersonModel(private val container: AppContainer, private val subject: PersonSubject, private val scope: CoroutineScope) {
	/** [failed] says the page could not be opened at all; what was tapped is still shown. */
	data class State(val page: PersonPage, val failed: Boolean = false)

	private val mutable = MutableStateFlow(State(PersonPage(name = subject.name, portrait = subject.portrait, isLoading = true)))
	val state: StateFlow<State> = mutable.asStateFlow()

	/** Facts, a biography and other titles come from Requests' service; without it their places are not kept. */
	val expectsStory: Boolean = container.seerr.enabled.value

	private var id: String? = null
	private var work: Job = follow()

	private fun follow(): Job = scope.launch {
		var opened: String? = null
		try {
			val page = container.seerr.whenOn("person") { link ->
				SeerrReply(container.session.onServer { server, remembered -> container.core.personOpen(server, remembered, subject, link) })
			}
			opened = page
			id = page
			var seen = 0
			while (true) {
				val next = container.core.personNext(page, seen)
				seen = next.revision
				mutable.value = State(next)
			}
		} catch (e: CoreException) {
			Diag.warning(DiagCategory.Ui, "person.failed", "kind" to e.kind.name, "status" to e.status)
			mutable.value = mutable.value.let { State(it.page.copy(isLoading = false), failed = true) }
		} finally {
			id = null
			// The page's own scope may be ending, and the asking must end with it.
			if (opened != null) container.scope.launch { quietly { container.core.personClose(opened) } }
		}
	}

	fun reload() {
		val open = id
		if (open == null) {
			if (work.isActive) return
			mutable.value = State(mutable.value.page.copy(isLoading = true))
			work = follow()
		} else {
			scope.launch { quietly { container.core.personReload(open) } }
		}
	}

	fun setGalleryOpen(open: Boolean) {
		val page = id ?: return
		scope.launch { quietly { container.core.personGallery(page, open) } }
	}

	fun close() = work.cancel()

	/** The page may have ended between the tap and the call; there is then nothing left to do. */
	private suspend fun quietly(block: suspend () -> Unit) {
		try {
			block()
		} catch (e: CoreException) {
			Diag.warning(DiagCategory.Ui, "person.call.failed", "kind" to e.kind.name)
		}
	}
}

/** Keeps a page's model for as long as the page is on the back stack. */
internal class PersonPageHolder(container: AppContainer, subject: PersonSubject) : ViewModel() {
	val model = PersonModel(container, subject, viewModelScope)
}
