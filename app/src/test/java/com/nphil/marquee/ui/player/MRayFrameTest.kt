package com.nphil.marquee.ui.player

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.media3.common.VideoSize
import com.nphil.marquee.core.MRaySize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A name lands on its face only when the picture the server measured is found where the player draws it. */
class MRayFrameTest {
	private fun frame(
		width: Float, height: Float, aspect: PlayerAspect = PlayerAspect.Fit, video: VideoSize = VideoSize(1920, 1080), server: MRaySize? = null,
	) = mrayFrame(video, server, aspect, Size(width, height), Rect(0f, 24f, width, height), tablet = true, fontScale = 1f)

	private fun assertRect(left: Float, top: Float, right: Float, bottom: Float, actual: Rect) {
		assertEquals("left", left, actual.left, 0.5f)
		assertEquals("top", top, actual.top, 0.5f)
		assertEquals("right", right, actual.right, 0.5f)
		assertEquals("bottom", bottom, actual.bottom, 0.5f)
	}

	@Test
	fun theFilmLiesWhereThePlayerDrawsIt() {
		assertRect(0f, 40f, 1280f, 760f, frame(1280f, 800f).film)
		// Fill cuts the sides off, so faces there are off the screen.
		assertRect(-71.1f, 0f, 1351.1f, 800f, frame(1280f, 800f, PlayerAspect.Fill).film)
		assertRect(0f, 0f, 1280f, 800f, frame(1280f, 800f, PlayerAspect.Stretch).film)
	}

	@Test
	fun barsInsideTheFileAreLeftOutOfTheFilm() {
		// A 2.4:1 film in a 16:9 file: the server measures faces on the 1920 by 800 without the bars.
		assertRect(0f, 133.3f, 1280f, 666.7f, frame(1280f, 800f, server = MRaySize(1920.0, 800.0)).film)
	}

	@Test
	fun anUprightPictureMovesUnderTheTitle() {
		val upright = frame(800f, 1280f)
		assertTrue(upright.upright)
		assertRect(0f, 88f, 800f, 538f, upright.film)
		assertEquals((1280f - 450f) / 2 - 88f, upright.lift, 0.5f)
		// An upright film fills an upright screen: there is no room under it for a list.
		val tall = frame(800f, 1280f, video = VideoSize(1080, 1920))
		assertFalse(tall.upright)
		assertEquals(0f, tall.lift, 0f)
	}
}
