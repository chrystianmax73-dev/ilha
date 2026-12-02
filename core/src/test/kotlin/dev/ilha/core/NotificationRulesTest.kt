package dev.ilha.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationRulesTest {
    private val s = NotifSettings()
    private fun n(
        pkg: String = "com.example.app", category: String? = null, template: String? = null,
        ongoing: Boolean = false, summary: Boolean = false, fgs: Boolean = false, text: Boolean = true,
        progress: Boolean = false, media: Boolean = false, own: Boolean = false,
    ) = NotifInfo(pkg, category, template, ongoing, summary, fgs, text, progress, media, own)

    private fun decide(info: NotifInfo, settings: NotifSettings = s) = NotificationRules.decide(info, settings)
    private fun skipped(info: NotifInfo, why: SkipReason, settings: NotifSettings = s) =
        assertEquals(NotifDecision.Skip(why), decide(info, settings))

    @Test fun messageCategoryIsAMessage() =
        assertEquals(NotifDecision.Show(NotifKind.MESSAGE), decide(n(category = "msg")))

    @Test fun messagingStyleIsAMessageEvenWithoutCategory() =
        assertEquals(NotifDecision.Show(NotifKind.MESSAGE), decide(n(template = "android.app.Notification\$MessagingStyle")))

    /** The bug: apps with no category used to be ignored. Now they pass as "other". */
    @Test fun noCategoryStillPasses() =
        assertEquals(NotifDecision.Show(NotifKind.OTHER), decide(n(category = null)))

    @Test fun emailAndSocialPassAsOther() {
        assertEquals(NotifDecision.Show(NotifKind.OTHER), decide(n(category = "email")))
        assertEquals(NotifDecision.Show(NotifKind.OTHER), decide(n(category = "social")))
    }

    @Test fun otherCanBeTurnedOff() = skipped(n(), SkipReason.OTHERS_OFF, s.copy(showOthers = false))

    @Test fun messagesCanBeTurnedOff() = skipped(n(category = "msg"), SkipReason.MESSAGES_OFF, s.copy(showMessages = false))

    @Test fun callAlwaysPassesEvenOngoing() =
        assertEquals(NotifDecision.Show(NotifKind.CALL), decide(n(category = "call", ongoing = true, summary = true)))

    @Test fun skipsTheNoise() {
        skipped(n(summary = true), SkipReason.SUMMARY)
        skipped(n(fgs = true), SkipReason.SERVICE)
        skipped(n(ongoing = true), SkipReason.ONGOING)
        skipped(n(own = true), SkipReason.OWN)
        skipped(n(media = true), SkipReason.MEDIA)
        skipped(n(category = "transport"), SkipReason.MEDIA)
        skipped(n(progress = true), SkipReason.PROGRESS)
        skipped(n(text = false), SkipReason.EMPTY)
        skipped(n(pkg = "com.android.systemui"), SkipReason.SYSTEM)
    }

    @Test fun otherActivityCategoriesAreLeftForTheirOwnKind() {
        for (c in listOf("service", "sys", "err", "navigation", "stopwatch", "alarm")) skipped(n(category = c), SkipReason.CATEGORY)
    }

    @Test fun neverReadsBankingApps() {
        skipped(n(pkg = "com.nu.production", category = "msg"), SkipReason.HIDDEN_APP)
        skipped(n(pkg = "br.com.novobanco.app"), SkipReason.HIDDEN_APP)
    }

    @Test fun bankRuleCanBeTurnedOffButUserListStillApplies() {
        assertEquals(NotifDecision.Show(NotifKind.OTHER), decide(n(pkg = "com.nu.production"), s.copy(hideBanks = false)))
        skipped(n(pkg = "com.my.app"), SkipReason.HIDDEN_APP, s.copy(hiddenPackages = setOf("com.my.app")))
    }

    @Test fun ignoredAppIsSkippedOnlyForNotifications() = skipped(n(pkg = "com.noisy.app"), SkipReason.IGNORED_APP, s.copy(ignoredPackages = setOf("com.noisy.app")))
}

class RateGateTest {
    @Test fun sameContentWithinAMinuteIsDropped() {
        val g = RateGate()
        assertTrue(g.allow("k", 1, 0))
        assertFalse(g.allow("k", 1, 30_000))
    }

    @Test fun newContentPasses() {
        val g = RateGate()
        assertTrue(g.allow("k", 1, 0))
        assertTrue(g.allow("k", 2, 100))
    }

    @Test fun sameContentPassesAgainAfterAWhile() {
        val g = RateGate()
        assertTrue(g.allow("k", 1, 0))
        assertTrue(g.allow("k", 1, 61_000))
    }

    @Test fun differentNotificationsAreIndependent() {
        val g = RateGate()
        assertTrue(g.allow("a", 1, 0))
        assertTrue(g.allow("b", 1, 0))
    }
}
