package com.nphil.marquee.discover

import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.TitleScores
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ScoreShelfTest {
	private suspend fun Job.settled() = children.toList().joinAll()

	@Test
	fun aRowIsReadInOneCallWithoutThePostersThatLeftAndNoTitleTwice() = runBlocking {
		val parent = Job()
		val calls = mutableListOf<Pair<SeerrKind, List<Int>>>()
		val shelf = ScoreShelf(CoroutineScope(coroutineContext + parent), batch = { 10 }) { kind, ids ->
			calls += kind to ids
			ids.map { TitleScores(it, imdb = it / 10.0) }
		}
		listOf(1, 2, 3).forEach { shelf.want(SeerrKind.Movie, it) }
		shelf.want(SeerrKind.Tv, 9)
		shelf.drop(SeerrKind.Movie, 2)
		parent.settled()
		shelf.want(SeerrKind.Movie, 1)
		parent.settled()
		assertEquals(listOf(SeerrKind.Movie to listOf(1, 3), SeerrKind.Tv to listOf(9)), calls)
		assertEquals(0.3, shelf.of(SeerrKind.Movie, 3).value?.imdb)
		parent.cancel()
	}
}
