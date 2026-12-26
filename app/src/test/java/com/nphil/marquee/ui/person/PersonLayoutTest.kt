package com.nphil.marquee.ui.person

import androidx.compose.ui.geometry.Rect
import com.nphil.marquee.core.PersonPhoto
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonLayoutTest {
	private fun metrics(width: Float, height: Float, font: Float = 1f) = PersonMetrics(width, height, PersonInsets(32f, 0f, 0f, 20f), font)

	@Test
	fun anUprightPhoneShowsOneWholeRowUnderThePortrait() {
		val m = metrics(411f, 891f)
		for (text in listOf(120f, 200f, 260f)) {
			val row = 240f
			val portrait = m.stackedPortrait(text, row)
			val end = portrait - PersonMetrics.PORTRAIT_OVERLAP + text + PersonMetrics.SHELF_GAP + row
			assertTrue("portrait $portrait", portrait in 300f..460f)
			if (portrait > 300f) assertTrue("the row ends at $end", end <= m.height - m.safe.bottom)
		}
	}

	private val photos = listOf(0.67f, 1.78f, 0.67f, 0.67f, 1.78f, 1f, 0.67f, 0.67f)
	private val area = Rect(0f, 56f, 1280f, 640f)
	private val stage = PhotoStage(photos, area, Rect(0f, 0f, 1280f, 800f), sideways = true, peek = { 120f }, gap = 16f, left = 24f, right = 24f)

	@Test
	fun aWideRowStartsAndEndsAtTheEdgesAndAlwaysShowsThePhotoItIsOn() {
		assertEquals(24f, stage.place(0, 0f).left, 0.5f)
		assertEquals(1256f, stage.place(photos.lastIndex, photos.lastIndex.toFloat()).right, 0.5f)
		for (i in photos.indices) {
			val rect = stage.place(i, i.toFloat())
			assertTrue("photo $i at $rect", rect.left >= 0f && rect.right <= area.width)
			if (i > 0) assertTrue("photo $i brings nothing on", stage.place(i, i.toFloat()).left < stage.place(i, i - 1f).left)
		}
	}

	@Test
	fun everyThumbnailCanBeReachedAndTheCurrentOneIsInView() {
		val strip = PhotoStrip(photos, listOf(0, 1, 5), listOf(30f, 30f, 30f), 72f, 1f, 300f, 0f, 24f)
		for (i in photos.indices) {
			strip.lay(i.toFloat())
			assertTrue(strip.x[i] >= 0f && strip.x[i] + strip.width[i] <= 300f)
			assertEquals(i, strip.at(strip.x[i] + strip.width[i] / 2))
			assertEquals(72f, strip.tall[i], 0.01f)
			for (n in 1 until photos.size) assertTrue(strip.x[n] >= strip.x[n - 1] + strip.width[n - 1])
			assertTrue(abs(strip.labelX[1] - strip.x[1]) <= 6f)
		}
	}

	@Test
	fun photosWithoutAYearStandApartFromTheYearBefore() {
		fun photo(date: String?, year: String? = null) = PersonPhoto("p", "t", "l", date = date, year = year)
		val list = listOf(photo(null), photo("May 1, 2020", "2020"), photo("April 2, 2020"), photo("May 1, 2019", "2019"), photo("Added May 3, 2019"), photo("Added May 2, 2018"))
		assertEquals(listOf(0, 1, 3, 4), yearGroups(list))
	}
}
