package com.nphil.marquee.testing

import com.nphil.marquee.fakeplex.FakePlexServer
import com.nphil.marquee.fakeplex.router.FakeReply
import com.nphil.marquee.fakeplex.router.FakeRequest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Made-up performers for [FakePlexServer.stand]: Seerr's facts and other titles, the photo service's lists, and the
 * fixtures' film art in the place of photos. Ada North has a long biography and 23 photos, Ben Okoro a short one and
 * two, and Cleo Marsh neither, only a portrait.
 */
class FakePerformers(private val fake: FakePlexServer) {
	fun answer(request: FakeRequest): FakeReply? = when {
		request.host.endsWith("wikimedia.org") ->
			fake.router.answer(FakeRequest("GET", "image.tmdb.org", "/t/p/w780/art/" + request.path.substringAfterLast("px-")))
		// Core asks for a portrait's thumbnail by its file alone.
		request.path in PORTRAIT_THUMBS -> fake.router.answer(FakeRequest("GET", request.host, request.path.replace("/w185/", "/w185/art/")))
		// The pictures M-Ray has of the same people.
		request.path == "/t/p/h632/a.jpg" -> fake.router.answer(FakeRequest("GET", "image.tmdb.org", "/t/p/h632/art/sintel-poster.jpg"))
		request.host == "mray.local" && request.path == "/v1/photos" -> photos(request.queryValue("person"))
		request.host == "seerr.local" && request.path.startsWith("/api/v1/person/") -> {
			val parts = request.path.removePrefix("/api/v1/person/").split('/')
			if (parts.size > 1) others() else person(parts[0])
		}
		request.path == "/library/people/900/media" -> json(library())
		else -> null
	}

	/** What the app asked the photo service for. */
	fun photoRequests() = fake.requests.filter { "//mray.local" in it && "/v1/photos" in it }

	private fun person(id: String): FakeReply? = when (id) {
		"1" -> json(
			"""{"id":1,"name":"Ada North","knownForDepartment":"Acting","birthday":"1968-04-12","placeOfBirth":"Port Ellery, Norway","profilePath":"/art/sintel-poster.jpg","biography":${JsonPrimitive(LONG)}}""",
		)
		"2" -> json("""{"id":2,"name":"Ben Okoro","knownForDepartment":"Acting","birthday":"1990-01-30","profilePath":"/art/charge-poster.jpg","biography":"Ben Okoro is an actor who began on the stage in Lagos."}""")
		"3" -> json("""{"id":3,"name":"Cleo Marsh","knownForDepartment":"Acting","profilePath":"/art/spring-poster.jpg","biography":""}""")
		else -> null
	}

	private fun others(): FakeReply = json(
		OTHERS.withIndex().joinToString(",", """{"cast":[""", "]}") { (i, art) ->
			"""{"id":${8000 + i},"mediaType":"movie","title":"${art.split('-').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }}","posterPath":"/art/$art-poster.jpg","releaseDate":"${2020 - i}-05-01","voteCount":${100 - i},"character":"Someone"}"""
		},
	)

	private fun photos(person: String?): FakeReply {
		val count = when (person) {
			"1" -> 22
			"2" -> 1
			else -> 0
		}
		val list = (0 until count).map { i ->
			val (art, w, h) = PHOTOS[(i + if (person == "2") 6 else 0) % PHOTOS.size]
			val commons = i % 3 != 2
			val url = { size: Int -> if (commons) "https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/$art.jpg/${size}px-$art.jpg" else "https://image.tmdb.org/t/p/w$size/art/$art.jpg" }
			JsonObject(
				buildMap {
					put("id", JsonPrimitive(if (commons) "c:${100 + i}" else "t:$i"))
					put("source", JsonPrimitive(if (commons) "commons" else "tmdb"))
					put("date", JsonPrimitive("${2024 - i / 4}-09-${10 + i % 9}"))
					put("dated", JsonPrimitive(if (commons) "taken" else "added"))
					put("caption", JsonPrimitive(if (!commons) "" else if (i % 2 == 0) "Harbour Film Festival" else "Opening night of the Harbour Film Festival, with the crew of the first film"))
					put("credit", JsonPrimitive(if (commons) "Jo Field" else ""))
					put("license", JsonPrimitive(if (commons) "CC BY-SA 4.0" else ""))
					put("w", JsonPrimitive(w * 4))
					put("h", JsonPrimitive(h * 4))
					put("thumb", JsonPrimitive(url(185)))
					put("url", JsonPrimitive(url(780)))
				},
			)
		}
		return json(JsonObject(mapOf("status" to JsonPrimitive("ready"), "photos" to JsonArray(list))).toString())
	}

	private fun library(): String = LIBRARY.withIndex().joinToString(",", """{"MediaContainer":{"size":${LIBRARY.size},"Metadata":[""", "]}}") { (i, art) ->
		"""{"ratingKey":"${700 + i}","type":"movie","title":"${art.split('-').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }}","year":${2021 - i},"thumb":"/art/$art-poster.jpg"}"""
	}

	companion object {
		/** Ada North's id on the fake server, and the ids Seerr and the photo service know the three by. */
		const val ADA_ON_SERVER = "900"

		private val PORTRAIT_THUMBS = listOf("sintel", "charge", "spring").map { "/t/p/w185/$it-poster.jpg" }
		private val LIBRARY = listOf(
			"sprite-fright", "tears-of-steel", "big-buck-bunny", "elephants-dream", "cosmos-laundromat", "coffee-run", "glass-half", "hero", "caminandes", "charge",
		)
		private val OTHERS = listOf("wing-it", "spring", "hero", "glass-half", "charge", "sintel", "caminandes", "coffee-run", "big-buck-bunny", "tears-of-steel")
		private val PHOTOS = listOf(
			Triple("charge-poster", 400, 600), Triple("sintel-backdrop", 960, 540), Triple("hero-poster", 400, 600),
			Triple("spring-poster", 400, 600), Triple("caminandes-1-still", 640, 360), Triple("people/sintel", 192, 192), Triple("tears-of-steel-poster", 400, 600),
		)
		private const val LONG =
			"Ada North is an actor and director from Port Ellery. She grew up above her parents' boat yard and joined the town's theatre at eleven, where she built sets before she was ever given a line.\n\n" +
				"Her first film, made over two winters with a crew of nine, travelled to festivals on four continents and gave her the part she is still best known for: a pilot who will not leave a sinking station. She has since moved between small productions and large ones, and has said that the size of a film matters less to her than who is in the kitchen at midnight.\n\n" +
				"North directs under her own company, which also restores old projectors and lends them to schools. She has taught at the national film school every spring for a decade, and her students' films have become a regular part of the Harbour Film Festival.\n\n" +
				"She lives in Port Ellery with two dogs and an unreasonable number of clocks. Away from the camera she sails, badly by her own account, and has twice been rescued by the same fishing boat, whose captain appears in the background of three of her films."

		private fun json(body: String) = FakeReply(200, body.toByteArray(), "application/json")
	}
}
