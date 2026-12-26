package com.nphil.marquee.fakeplex.router

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate

private const val PAGE_SIZE = 20

/** The one streaming service in the fixtures that has every title. */
private const val EVERYTHING_SERVICE = "9001"

private val KEYWORDS = mapOf(
	470 to "Spy", 1415 to "Small town", 2041 to "Island", 3358 to "Haunted house", 4379 to "Time travel", 5565 to "Biography",
	6956 to "Treasure hunt", 7312 to "Road trip", 8201 to "Satire", 9672 to "Based on a true story", 9728 to "Caper", 9748 to "Revenge",
	9799 to "Rom-com", 9882 to "Space", 10051 to "Heist", 10349 to "Survival", 10453 to "Con artist", 10683 to "Coming of age",
	12570 to "Whodunit", 14544 to "Robots", 167541 to "Buddy comedy", 207268 to "Neo-noir", 207317 to "Christmas", 325784 to "Cosy",
)

private val GENRES = mapOf(
	12 to "Adventure", 14 to "Fantasy", 16 to "Animation", 18 to "Drama", 27 to "Horror", 28 to "Action", 35 to "Comedy", 36 to "History",
	53 to "Thriller", 80 to "Crime", 99 to "Documentary", 878 to "Science Fiction", 9648 to "Mystery", 10749 to "Romance",
	10751 to "Family", 10765 to "Sci-Fi & Fantasy",
)

/**
 * The fake Seerr's and MDBList's answers, worked out from `seerr/catalogue.json` as the iPhone app's `FakeSeerr` does:
 * its lists honour the filters, sorts and pages the app sends, so Refine's counts change as they would on a real one,
 * and a request sent to it shows in the lists, on the title and among the requests.
 */
internal class FakeSeerr(catalogue: JsonObject) {
	private class Sent(val id: Int, val seasons: List<Int>)

	private val titles = catalogue["titles"]!!.jsonArray.map { it.jsonObject }
	private val cast = catalogue["cast"] ?: JsonArray(emptyList())
	private val sent = mutableListOf<Sent>()

	/** The answer of a Seerr path below `/api/v1`, or null when the catalogue has none and a fixture must. */
	@Synchronized
	fun seerr(request: FakeRequest): JsonElement? {
		val parts = request.path.split('/').filter { it.isNotEmpty() }.drop(2)
		val page = request.queryValue("page")?.toIntOrNull() ?: 1
		val area = parts.firstOrNull()
		return when {
			request.method == "POST" && area == "request" && parts.size == 1 -> {
				val order = request.body?.let { Json.parseToJsonElement(it.decodeToString()) as? JsonObject } ?: return null
				sent += Sent(order.int("mediaId") ?: return null, order.ints("seasons"))
				buildJsonObject {
					put("id", 501 + sent.size)
					put("status", 2)
				}
			}
			request.method != "GET" -> null
			area == "request" && parts.size == 1 -> paged(titles.mapNotNull(::requested).sortedByDescending { it.int("id") }, page = 1)
			area == "search" && parts.size == 1 -> {
				val text = request.queryValue("query").orEmpty()
				paged(titles.filter { it.text("name").contains(text, ignoreCase = true) }.map(::listed), page)
			}
			area == "discover" && parts.size >= 2 && parts[1] != "genreslider" -> {
				val kind = mapOf("movies" to "movie", "tv" to "tv")[parts[1]]
				var found = titles.filter { matches(it, kind, request.query) }
				if (parts.last() == "upcoming") found = found.filter(::isUpcoming)
				if (parts[1] == "trending") found = found.filterNot(::isUpcoming)
				paged(sorted(found, request.queryValue("sortBy").orEmpty()).map(::listed), page)
			}
			(area == "movie" || area == "tv") && parts.size >= 2 -> {
				val title = titles.firstOrNull { it.int("id") == parts[1].toIntOrNull() && it.text("kind") == area } ?: return null
				when (parts.getOrNull(2)) {
					null -> details(title)
					"similar" -> {
						val genres = title.ints("genres").toSet()
						paged(
							titles.filter { it.text("kind") == area && it != title && !isUpcoming(it) && it.ints("genres").any(genres::contains) }
								.map(::listed),
							page,
						)
					}
					"ratings" -> title["critics"]?.let { tomatoes(title) }
					"ratingscombined" -> title["imdb"]?.let { imdb ->
						buildJsonObject {
							put("rt", tomatoes(title))
							put("imdb", buildJsonObject { put("criticsScore", imdb) })
						}
					}
					else -> null
				}
			}
			else -> null
		}
	}

	/** MDBList's answer for a batch of titles. */
	fun scores(request: FakeRequest): JsonElement {
		val kind = if ("/movie" in request.path) "movie" else "tv"
		val ids = request.body?.let { Json.parseToJsonElement(it.decodeToString()) as? JsonObject }?.ints("ids").orEmpty()
		return JsonArray(titles.filter { it.int("id") in ids && it.text("kind") == kind }.map { title ->
			buildJsonObject {
				put("ids", buildJsonObject { put("tmdb", title["id"]!!) })
				put("ratings", buildJsonArray {
					for ((source, field) in listOf("imdb" to "imdb", "tomatoes" to "critics", "popcorn" to "audience")) {
						val value = title[field] ?: continue
						add(buildJsonObject {
							put("source", source)
							put("value", value)
							put("score", value)
						})
					}
				})
			}
		})
	}

	// MARK: Lists

	private fun matches(title: JsonObject, kind: String?, query: List<Pair<String, String?>>): Boolean {
		if (kind != null && title.text("kind") != kind) return false
		val date = title.text("date")
		val runtime = title.int("runtime") ?: 0
		return query.all { (name, value) ->
			if (value == null) return@all true
			when (name) {
				"genre" -> has(value, title.ints("genres"))
				"keywords" -> has(value, title.ints("keywords"))
				"language" -> value == title.text("language").ifEmpty { "en" }
				"primaryReleaseDateGte", "firstAirDateGte" -> date >= value
				"primaryReleaseDateLte", "firstAirDateLte" -> date <= value
				"voteAverageGte" -> title.number("score") >= value.toDouble()
				"voteCountGte" -> title.number("votes") >= value.toDouble()
				"withRuntimeGte" -> runtime >= value.toInt()
				"withRuntimeLte" -> runtime <= value.toInt()
				"watchProviders" -> value == EVERYTHING_SERVICE
				else -> true
			}
		}
	}

	/** `a|b` is any of them, `a,b` all of them. */
	private fun has(value: String, ids: List<Int>): Boolean {
		val wanted = value.split('|', ',').mapNotNull(String::toIntOrNull)
		return if (',' in value) ids.containsAll(wanted) else wanted.any(ids::contains)
	}

	private fun sorted(titles: List<JsonObject>, sort: String): List<JsonObject> = when (sort.substringBefore('.')) {
		"vote_average" -> titles.sortedByDescending { it.number("score") }
		"vote_count" -> titles.sortedByDescending { it.number("votes") }
		"primary_release_date", "first_air_date" -> titles.sortedByDescending { it.text("date") }
		else -> titles
	}

	private fun isUpcoming(title: JsonObject) = title.text("date") > LocalDate.now().toString()

	private fun paged(results: List<JsonObject>, page: Int): JsonObject {
		val start = minOf((page - 1) * PAGE_SIZE, results.size)
		val pages = maxOf(1, (results.size + PAGE_SIZE - 1) / PAGE_SIZE)
		return buildJsonObject {
			put("page", page)
			put("totalPages", pages)
			put("totalResults", results.size)
			put("results", JsonArray(results.subList(start, minOf(start + PAGE_SIZE, results.size))))
			put("pageInfo", buildJsonObject {
				put("page", page)
				put("pages", pages)
				put("results", results.size)
			})
		}
	}

	// MARK: Titles

	private fun listed(title: JsonObject): JsonObject = buildJsonObject {
		val isFilm = title.text("kind") == "movie"
		put("id", title["id"]!!)
		put("mediaType", title["kind"]!!)
		put(if (isFilm) "title" else "name", title["name"]!!)
		put(if (isFilm) "releaseDate" else "firstAirDate", title["date"]!!)
		put("overview", title.text("overview"))
		put("posterPath", "/art/${title.text("art")}-poster.jpg")
		put("backdropPath", "/art/${title.text("art")}-backdrop.jpg")
		put("voteCount", title.int("votes") ?: 0)
		put("voteAverage", title.number("score"))
		put("genreIds", title["genres"] ?: JsonArray(emptyList()))
		media(title)?.let { put("mediaInfo", it) }
	}

	private fun media(title: JsonObject): JsonObject? {
		val request = requested(title)
		if (request == null && title["status"] == null) return null
		val asked = sent.filter { it.id == title.int("id") }.flatMap { it.seasons }
		return buildJsonObject {
			put("status", title.int("status") ?: 3)
			put("requests", JsonArray(listOfNotNull(request)))
			put("seasons", JsonArray(title.seasons().map { (number, _, status) ->
				buildJsonObject {
					put("seasonNumber", number)
					put("status", if (number in asked) 3 else status)
				}
			}))
			title["ratingKey"]?.let { key ->
				put("ratingKey", key)
				put("iOSPlexUrl", "plex://preplay/?metadataKey=${title.text("ratingKey")}&server=fake-server")
			}
		}
	}

	private fun details(title: JsonObject): JsonObject = JsonObject(listed(title) + buildJsonObject {
		title["tagline"]?.let { put("tagline", it) }
		title["runtime"]?.let { put("runtime", it) }
		put("genres", named(title.ints("genres"), GENRES))
		put("keywords", named(title.ints("keywords"), KEYWORDS))
		val maker = if (title.text("kind") == "movie") "crew" else "createdBy"
		val made = JsonArray(listOf(buildJsonObject {
			put("name", "Ines Marlow")
			if (maker == "crew") put("job", "Director")
		}))
		put("credits", buildJsonObject {
			put("cast", cast)
			if (maker == "crew") put("crew", made)
		})
		if (maker == "createdBy") put(maker, made)
		put("externalIds", buildJsonObject { put("tvdbId", title["id"]!!) })
		put("seasons", JsonArray(title.seasons().map { (number, episodes) ->
			buildJsonObject {
				put("seasonNumber", number)
				put("name", if (number == 0) "Specials" else "Season $number")
				put("episodeCount", episodes)
			}
		}))
	})

	private fun named(ids: List<Int>, names: Map<Int, String>) = JsonArray(ids.map { id ->
		buildJsonObject {
			put("id", id)
			put("name", names[id] ?: "cosy mystery")
		}
	})

	private fun tomatoes(title: JsonObject) = buildJsonObject {
		put("criticsScore", title["critics"] ?: JsonPrimitive(0))
		put("audienceScore", title["audience"] ?: JsonPrimitive(0))
	}

	/** The title's request: one sent since the start, else the catalogue's. */
	private fun requested(title: JsonObject): JsonObject? {
		val standing = title["request"] as? JsonObject
		val index = sent.indexOfLast { it.id == title.int("id") }.takeIf { it >= 0 }
		if (index == null && standing == null) return null
		return buildJsonObject {
			put("id", if (index != null) JsonPrimitive(502 + index) else standing!!["id"]!!)
			put("status", 2)
			put("type", title["kind"]!!)
			put("is4k", false)
			put("requestedBy", buildJsonObject {
				put("id", 1)
				put("displayName", "Jordan")
			})
			put("createdAt", if (index == null) standing!!.text("date") else Instant.now().toString())
			put("media", buildJsonObject {
				put("tmdbId", title["id"]!!)
				put("mediaType", title["kind"]!!)
				put("status", title.int("status") ?: 3)
			})
		}
	}
}

private fun JsonObject.text(name: String): String = (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonObject.int(name: String): Int? = (this[name] as? JsonPrimitive)?.intOrNull

private fun JsonObject.number(name: String): Double = (this[name] as? JsonPrimitive)?.doubleOrNull ?: 0.0

private fun JsonObject.ints(name: String): List<Int> = (this[name] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.intOrNull }

/** Each season as its number, episode count and Seerr status. */
private fun JsonObject.seasons(): List<List<Int>> = (this["seasons"] as? JsonArray).orEmpty().map { season -> season.jsonArray.map { (it as JsonPrimitive).int } }
