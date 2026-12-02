package dev.ilha.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PresenterTest {
    private fun item(id: String, kind: ActivityKind, at: Long, exp: Long? = null) = IslandItem(id, kind, at, exp)

    @Test fun emptyShowsNothing() = assertNull(Presenter.pick(emptyList(), 0))

    @Test fun callBeatsEverything() {
        val items = listOf(item("m", ActivityKind.MUSIC, 3), item("c", ActivityKind.CALL, 1), item("g", ActivityKind.MESSAGE, 2))
        assertEquals("c", Presenter.pick(items, 10)?.id)
    }

    @Test fun newestWinsOnTie() {
        val items = listOf(item("a", ActivityKind.MESSAGE, 1), item("b", ActivityKind.MESSAGE, 2))
        assertEquals("b", Presenter.pick(items, 10)?.id)
    }

    @Test fun expiredItemsAreSkipped() {
        val items = listOf(item("msg", ActivityKind.MESSAGE, 1, exp = 5), item("music", ActivityKind.MUSIC, 0))
        assertEquals("msg", Presenter.pick(items, 4)?.id)
        assertEquals("music", Presenter.pick(items, 5)?.id)
    }

    @Test fun guideBeatsCall() {
        val items = listOf(item("c", ActivityKind.CALL, 9), item("g", ActivityKind.GUIDE, 1))
        assertEquals("g", Presenter.pick(items, 10)?.id)
    }

    @Test fun audioSitsBetweenMessageAndCharging() {
        val items = listOf(item("c", ActivityKind.CHARGING, 5), item("a", ActivityKind.AUDIO, 1), item("m", ActivityKind.MESSAGE, 0))
        assertEquals("m", Presenter.pick(items, 10)?.id)
        assertEquals("a", Presenter.pick(items.filter { it.id != "m" }, 10)?.id)
    }

    @Test fun rankKeepsAtMostThreeOtherActivitiesBestFirst() {
        val items = listOf(
            item("m", ActivityKind.MUSIC, 1), item("c", ActivityKind.CALL, 2), item("g", ActivityKind.MESSAGE, 3),
            item("ch", ActivityKind.CHARGING, 4), item("a", ActivityKind.AUDIO, 5),
        )
        assertEquals(listOf("c", "g", "a", "ch"), Presenter.rank(items, 10).map { it.id })
    }

    @Test fun everyConversationIsReachableUpToTheChatLimit() {
        val chats = (1..8).map { item("chat$it", ActivityKind.MESSAGE, it.toLong()) }
        val ranked = Presenter.rank(chats, 100)
        assertEquals(Presenter.MAX_CHATS, ranked.size)
        // newest first, the oldest two are the ones left out
        assertEquals((8 downTo 3).map { "chat$it" }, ranked.map { it.id })
    }

    @Test fun conversationsDoNotUseUpTheRoomOfOtherActivities() {
        val items = (1..6).map { item("chat$it", ActivityKind.MESSAGE, it.toLong()) } +
            listOf(item("m", ActivityKind.MUSIC, 1), item("ch", ActivityKind.CHARGING, 2))
        val ids = Presenter.rank(items, 100).map { it.id }
        assertEquals(8, ids.size)
        assertEquals(setOf("m", "ch"), ids.filter { !it.startsWith("chat") }.toSet())
    }

    @Test fun rankSkipsExpired() {
        val items = listOf(item("old", ActivityKind.CALL, 1, exp = 5), item("new", ActivityKind.MUSIC, 2))
        assertEquals(listOf("new"), Presenter.rank(items, 10).map { it.id })
    }

    @Test fun chooseFollowsTheUsersSwipeForAWhile() {
        val ranked = listOf(item("a", ActivityKind.CALL, 1), item("b", ActivityKind.MESSAGE, 2))
        assertEquals("a", Presenter.choose(ranked, null, 0, 100)?.id)
        assertEquals("b", Presenter.choose(ranked, "b", 100, 5_000)?.id)
        // after the hold time the best one returns
        assertEquals("a", Presenter.choose(ranked, "b", 100, 100 + Presenter.HOLD_MS + 1)?.id)
    }

    @Test fun chooseIgnoresAChoiceThatIsGone() {
        val ranked = listOf(item("a", ActivityKind.CALL, 1))
        assertEquals("a", Presenter.choose(ranked, "gone", 0, 10)?.id)
    }

    @Test fun neighbourWrapsAndNeedsTwo() {
        val ranked = listOf(item("a", ActivityKind.CALL, 3), item("b", ActivityKind.MESSAGE, 2), item("c", ActivityKind.AUDIO, 1))
        assertEquals("b", Presenter.neighbour(ranked, "a", 1)?.id)
        assertEquals("c", Presenter.neighbour(ranked, "a", -1)?.id)
        assertEquals("a", Presenter.neighbour(ranked, "c", 1)?.id)
        assertEquals(null, Presenter.neighbour(listOf(item("a", ActivityKind.CALL, 1)), "a", 1))
    }

    @Test fun neighbourIgnoresTheGuide() {
        val ranked = listOf(item("g", ActivityKind.GUIDE, 9), item("a", ActivityKind.CALL, 1))
        assertEquals(null, Presenter.neighbour(ranked, "a", 1))
    }

    @Test fun messagePastItsTimeStaysSwipeableButIsNotShown() {
        val msg = IslandItem("m", ActivityKind.MESSAGE, 0, expiresAt = 300_000, showUntil = 10_000)
        val music = IslandItem("mu", ActivityKind.MUSIC, 0)
        val ranked = Presenter.rank(listOf(msg, music), 20_000)
        assertEquals(listOf("m", "mu"), ranked.map { it.id })
        assertEquals("mu", Presenter.choose(ranked, null, 0, 20_000)?.id)
        assertEquals("m", Presenter.neighbour(ranked, "mu", 1)?.id)
        assertNull(Presenter.choose(listOf(msg), null, 0, 20_000))
    }
}
