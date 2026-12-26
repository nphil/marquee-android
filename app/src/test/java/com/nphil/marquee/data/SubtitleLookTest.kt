package com.nphil.marquee.data

import com.nphil.marquee.core.CoreJson
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleLookTest {
	@Test
	fun softenHoldsWhiteJustUnderFullBrightness() {
		assertEquals(0xFFF0F0F0.toInt(), SubtitleLook().textArgb)
		assertEquals(0xFFFFFFFF.toInt(), SubtitleLook(blendsWithVideo = false).textArgb)
		assertEquals(0xBF000000.toInt(), SubtitleLook().boxArgb)
	}

	/** Core reads a setting it cannot find or does not know as its default, so a wrong name would lose a choice quietly. */
	@Test
	fun everySettingIsWrittenUnderCoresNames() {
		val look = SubtitleLook(
			font = SubtitleFont.AvenirNext, colour = SubtitleColour.SoftWhite, edge = SubtitleEdge.DropShadow,
			background = SubtitleBackground.LineBox, backgroundColour = SubtitleBoxColour.Slate, anchor = SubtitleAnchor.Top,
			reveal = SubtitleReveal.Word, keepsFileStyling = true, savedPreset = "id",
		)
		val json = CoreJson.encodeToJsonElement(SubtitleLook.serializer(), look).jsonObject.mapValues { it.value.jsonPrimitive.content }
		assertEquals(
			mapOf(
				"preset" to "blend", "font" to "avenirNext", "isBold" to "true", "size" to "100", "colour" to "softWhite", "opacity" to "90",
				"edge" to "dropShadow", "edgeWidth" to "2", "background" to "lineBox", "backgroundColour" to "slate",
				"backgroundOpacity" to "75", "cornerRadius" to "0", "padding" to "6", "anchor" to "top", "edgeDistance" to "100",
				"lineSpacing" to "100", "blendsWithVideo" to "true", "reveal" to "word", "fileStyling" to "true", "savedPreset" to "id",
			),
			json,
		)
	}
}
