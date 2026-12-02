package dev.ilha.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VisibilityPolicyTest {
    private val defaults = VisibilitySettings()
    private fun ctx(o: Orientation = Orientation.PORTRAIT, pkg: String? = "com.example.app", on: Boolean = true) =
        ScreenContext(o, pkg, on)

    @Test fun showsInPortrait() = assertTrue(VisibilityPolicy.shouldShow(ctx(), defaults))

    @Test fun hidesInLandscape() =
        assertFalse(VisibilityPolicy.shouldShow(ctx(Orientation.LANDSCAPE), defaults))

    @Test fun landscapeRuleCanBeTurnedOff() =
        assertTrue(VisibilityPolicy.shouldShow(ctx(Orientation.LANDSCAPE), defaults.copy(hideInLandscape = false)))

    @Test fun hidesOverKnownBank() =
        assertFalse(VisibilityPolicy.shouldShow(ctx(pkg = "com.nu.production"), defaults))

    @Test fun hidesOverUnknownBankByKeyword() =
        assertFalse(VisibilityPolicy.shouldShow(ctx(pkg = "br.com.novobanco.app"), defaults))

    @Test fun bankRuleCanBeTurnedOff() =
        assertTrue(VisibilityPolicy.shouldShow(ctx(pkg = "com.nu.production"), defaults.copy(hideOverBanks = false)))

    @Test fun hidesOverUserPackage() =
        assertFalse(VisibilityPolicy.shouldShow(ctx(pkg = "com.my.app"), defaults.copy(extraHiddenPackages = setOf("com.my.app"))))

    @Test fun unknownForegroundDoesNotHide() =
        assertTrue(VisibilityPolicy.shouldShow(ctx(pkg = null), defaults))

    @Test fun screenOffHides() = assertFalse(VisibilityPolicy.shouldShow(ctx(on = false), defaults))

    @Test fun parsesUserList() =
        assertEquals(setOf("a.b", "c.d", "e.f"), HiddenApps.parseUserList("a.b, c.d\n e.f;;"))
}
