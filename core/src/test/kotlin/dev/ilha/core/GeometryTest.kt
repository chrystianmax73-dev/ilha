package dev.ilha.core

import kotlin.test.Test
import kotlin.test.assertEquals

class GeometryTest {
    private val cal = Calibration()

    @Test fun autoAlignHugsTheCutout() {
        val cutout = CutoutDp(left = 170f, top = 10f, right = 220f, bottom = 40f) // centre 195, screen 390 -> offset 0
        val p = Geometry.placement(cal, cutout, 390f)
        assertEquals(54f, p.cameraWidthDp)
        assertEquals(34f, p.cameraHeightDp)
        assertEquals(8f, p.topDp)
        assertEquals(0f, p.offsetXDp)
    }

    @Test fun offCentreCutoutShiftsThePill() {
        val p = Geometry.placement(cal, CutoutDp(10f, 0f, 50f, 30f), 400f)
        assertEquals(-170f, p.offsetXDp)
        assertEquals(0f, p.topDp)
    }

    @Test fun manualValuesWhenNoCutout() {
        val p = Geometry.placement(cal, null, 390f)
        assertEquals(Placement(89f, 20f, 7f, 3f), p)
    }

    @Test fun manualValuesWhenAutoAlignIsOff() {
        val p = Geometry.placement(cal.copy(autoAlign = false), CutoutDp(0f, 0f, 50f, 30f), 390f)
        assertEquals(89f, p.cameraWidthDp)
    }

    @Test fun expandedWidthStaysOnScreen() {
        assertEquals(374f, Geometry.expandedWidth(500f, 390f))
        assertEquals(200f, Geometry.expandedWidth(50f, 390f))
        assertEquals(296f, Geometry.expandedWidth(296f, 390f))
    }

    @Test fun compactWidthAddsBothSides() =
        assertEquals(165f, Geometry.compactWidth(Placement(89f, 20f, 7f, 0f), 38f))

    @Test fun compactSlotNeverPassesTheMaximumWidth() {
        // camera 20, at most 150 wide: 65 each side
        assertEquals(65f, Geometry.compactSlotLimit(20f, 150f, 38f))
        // a small maximum still leaves the normal side margin
        assertEquals(38f, Geometry.compactSlotLimit(20f, 60f, 38f))
    }
}
