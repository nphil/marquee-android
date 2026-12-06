package com.nphil.marquee.core

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeUserOrderTest {
	private fun user(id: Long, title: String, admin: Boolean = false, guest: Boolean = false) =
		PlexHomeUser(id, "u$id", title, null, admin, isProtected = false, isRestricted = false, isGuest = guest)

	@Test
	fun ownerFirstGuestLastOthersKeepTheirOrder() {
		val listed = listOf(user(1, "Zed", guest = true), user(2, "Mia"), user(3, "Owner", admin = true), user(4, "Abe"))
		assertEquals(listOf("Owner", "Mia", "Abe", "Zed"), listed.byRole().map { it.title })
	}
}
