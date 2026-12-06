package com.nphil.marquee.data

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitlePresetsTest {
	private val big = SubtitleLook().copy(size = 130, bold = true)
	private val small = SubtitleLook().copy(size = 80)

	private fun List<UserSubtitlePreset>.save(name: String, look: SubtitleLook = big) = edited(PresetChange.Save(name, look))!!.list

	@Test
	fun namesAreUniqueIgnoringCaseAndFitTheLimit() {
		val list = emptyList<UserSubtitlePreset>().save("Movie night").save("movie NIGHT")
		assertEquals(listOf("Movie night", "movie NIGHT 2"), list.map { it.name })
		val long = list.save("x".repeat(40))
		assertEquals(PRESET_NAME_MAX, long.last().name.length)
		assertEquals("x".repeat(22) + " 2", long.save("x".repeat(40)).last().name)
		assertNull(list.edited(PresetChange.Save("   ", big)))
	}

	@Test
	fun aProfileKeepsTenAndSavingAnEleventhChangesNothing() {
		var list = emptyList<UserSubtitlePreset>()
		repeat(USER_PRESETS_MAX) { list = list.save("Look ${it + 1}") }
		assertNull(list.edited(PresetChange.Save("One more", big)))
		assertEquals(USER_PRESETS_MAX, list.map { it.id }.toSet().size)
	}

	@Test
	fun savingKeepsTheStylingButNotTheViewersBrightnessRevealOrFileChoice() {
		val saved = emptyList<UserSubtitlePreset>().save("Mine", big.copy(brightness = 55, reveal = SubtitleReveal.Word, keepFileStyle = true)).single()
		assertEquals(100, saved.look.brightness)
		assertEquals(SubtitleReveal.Off, saved.look.reveal)
		assertFalse(saved.look.keepFileStyle)
		val picked = saved.applied(SubtitleLook(brightness = 70, reveal = SubtitleReveal.Line, keepFileStyle = true))
		assertEquals(Triple(70, SubtitleReveal.Line, true), Triple(picked.brightness, picked.reveal, picked.keepFileStyle))
		assertEquals(130, picked.size)
	}

	@Test
	fun aSavedPresetIsInUseOnlyWhileTheLookMatchesAndNoBuiltInOwnsIt() {
		val saved = emptyList<UserSubtitlePreset>().save("Mine").single()
		assertTrue(saved.isInUse(saved.applied(SubtitleLook())))
		assertFalse(saved.isInUse(saved.applied(SubtitleLook()).copy(size = 90)))
		assertFalse(saved.isInUse(SubtitleLook.of(SubtitlePreset.AppleTV)))
	}

	@Test
	fun renameUpdateAndDeleteEachComeBackWithUndoInTheSamePlace() {
		val list = emptyList<UserSubtitlePreset>().save("A").save("B", small).save("C")
		val b = list[1]
		for (change in listOf(PresetChange.Rename(b.id, "Bee"), PresetChange.Update(b.id, big), PresetChange.Delete(b.id))) {
			val edit = list.edited(change)!!
			assertNotEquals(list, edit.list)
			assertEquals(list, edit.list.edited(edit.undo!!)!!.list)
		}
	}

	@Test
	fun undoingASaveRemovesItAndAnIdIsNotReusedWhileALaterOneStands() {
		val two = emptyList<UserSubtitlePreset>().save("A")
		val three = two.edited(PresetChange.Save("B", small))!!
		assertEquals(two, three.list.edited(three.undo!!)!!.list)
		val gap = three.list.edited(PresetChange.Delete(three.list[0].id))!!.list.save("C")
		assertEquals(gap.map { it.id }.toSet().size, gap.size)
	}

	@Test
	fun editsThatChangeNothingReturnNull() {
		val list = emptyList<UserSubtitlePreset>().save("A")
		assertNull(list.edited(PresetChange.Rename(list[0].id, "A")))
		assertNull(list.edited(PresetChange.Update(list[0].id, big.copy(brightness = 55))))
		assertNull(list.edited(PresetChange.Delete(99)))
	}

	@Test
	fun savedPresetsRoundTripPerProfileAndAnUnreadableValueIsNone() {
		val prefs = mutablePreferencesOf()
		val list = emptyList<UserSubtitlePreset>().save("A").save("B", small)
		prefs.setSubtitlePresets("p1", list)
		assertEquals(list, prefs.subtitlePresets("p1"))
		assertTrue(prefs.subtitlePresets("p2").isEmpty())
		prefs[stringPreferencesKey("subtitles.p3.presets")] = "{not json"
		assertTrue(prefs.subtitlePresets("p3").isEmpty())
	}

	@Test
	fun theLookStepsThroughTheBuiltInsAndThenTheSavedPresets() {
		val saved = emptyList<UserSubtitlePreset>().save("A").save("B", small)
		val builtIn = SubtitlePreset.entries
		var look = SubtitleLook.of(builtIn.last())
		look = look.steppedPreset(saved, 1)
		assertTrue(saved[0].isInUse(look))
		look = look.steppedPreset(saved, 1)
		assertTrue(saved[1].isInUse(look))
		assertEquals(SubtitleLook.of(builtIn.first()), look.steppedPreset(saved, 1))
		assertTrue(saved[1].isInUse(SubtitleLook.of(builtIn.first()).steppedPreset(saved, -1)))
	}

	@Test
	fun aFilesOwnStylingIsOnlyReplacedByALookThatChangedSomething() {
		assertEquals(CueStyling.File, SubtitleLook().stylingOf(script = true, picture = false))
		assertEquals(CueStyling.Look, SubtitleLook().stylingOf(script = false, picture = false))
		assertEquals(CueStyling.Look, big.stylingOf(script = true, picture = false))
		assertEquals(CueStyling.File, big.copy(keepFileStyle = true).stylingOf(script = true, picture = false))
		assertEquals(CueStyling.File, SubtitleLook().copy(brightness = 55, reveal = SubtitleReveal.Word).stylingOf(script = true, picture = false))
		for (look in listOf(SubtitleLook(), big, big.copy(keepFileStyle = true))) {
			assertEquals(CueStyling.Picture, look.stylingOf(script = true, picture = true))
			assertEquals(CueStyling.Picture, look.stylingOf(script = false, picture = true))
		}
	}
}
