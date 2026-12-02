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
        chrono: Boolean = false, title: String? = null, body: String? = null,
    ) = NotifInfo(
        packageName = pkg, category = category, template = template, ongoing = ongoing, groupSummary = summary,
        foregroundService = fgs, hasTitleOrText = text, progressMax = if (progress) 100 else 0, isMedia = media,
        ownPackage = own, chronometer = chrono, title = title, text = body,
    )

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
        skipped(n(text = false), SkipReason.EMPTY)
        skipped(n(pkg = "com.android.systemui"), SkipReason.SYSTEM)
    }

    @Test fun systemCategoriesAreStillSkipped() {
        for (c in listOf("service", "sys", "err", "alarm")) skipped(n(category = c), SkipReason.CATEGORY)
    }

    // ---- things that go on for a while

    private fun shown(info: NotifInfo, kind: NotifKind, settings: NotifSettings = s) =
        assertEquals(NotifDecision.Show(kind), decide(info, settings))

    @Test fun aRunningClockIsATimerEvenWhenOngoing() = shown(n(chrono = true, ongoing = true, fgs = true), NotifKind.TIMER)

    @Test fun stopwatchCategoryIsATimer() = shown(n(category = "stopwatch", ongoing = true), NotifKind.TIMER)

    @Test fun aProgressBarIsATransfer() = shown(n(progress = true, ongoing = true, fgs = true), NotifKind.TRANSFER)

    @Test fun anEndlessSpinnerIsStillNoise() =
        skipped(NotifInfo("com.example.app", null, null, progressIndeterminate = true, hasTitleOrText = true), SkipReason.PROGRESS)

    @Test fun navigationCategoryIsNavigation() = shown(n(category = "navigation", ongoing = true), NotifKind.NAV)

    @Test fun anOngoingArrivalTimeIsALiveActivity() =
        shown(n(ongoing = true, title = "Pedido a caminho", body = "Chega em 12 minutos"), NotifKind.LIVE)

    @Test fun anOrderWindowIsLiveEvenWithoutTheOngoingFlag() =
        shown(n(title = "20:54-21:09", body = "Preparando seu pedido"), NotifKind.LIVE)

    @Test fun aWindowWithNoOrderWordIsJustANotification() =
        shown(n(title = "10:00-11:00", body = "Reunião na sala 2"), NotifKind.OTHER)

    @Test fun anOngoingNoticeWithNoArrivalTimeIsNotLive() =
        skipped(n(ongoing = true, fgs = true, title = "O app está em execução", body = "Toque para abrir"), SkipReason.SERVICE)

    @Test fun liveActivitiesCanBeTurnedOff() {
        skipped(n(chrono = true), SkipReason.LIVE_OFF, s.copy(showLive = false))
        skipped(n(progress = true), SkipReason.LIVE_OFF, s.copy(showLive = false))
    }

    @Test fun neverLiveFromABank() {
        skipped(n(pkg = "com.nu.production", progress = true), SkipReason.HIDDEN_APP)
        skipped(n(pkg = "br.com.novobanco.app", chrono = true), SkipReason.HIDDEN_APP)
    }

    @Test fun aCallStillBeatsEverything() = shown(n(category = "call", chrono = true, progress = true), NotifKind.CALL)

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
