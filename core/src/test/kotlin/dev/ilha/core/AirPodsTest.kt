package dev.ilha.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertIs

class AirPodsTest {
    /** A packet in the layout the parser documents. Nothing here comes from real AirPods. */
    private fun packet(model: Int = 0x0E20, status: Int = 0x20, pods: Int = 0x88, caseByte: Int = 0x06, lid: Int = 3): ByteArray {
        val d = ByteArray(27)
        d[0] = 0x07; d[1] = 0x19; d[2] = 0x01
        d[3] = (model shr 8).toByte(); d[4] = (model and 0xFF).toByte()
        d[5] = status.toByte(); d[6] = pods.toByte(); d[7] = caseByte.toByte(); d[8] = lid.toByte()
        return d
    }

    @Test fun readsModelAndBatteries() {
        val b = AirPodsParser.parse(packet(pods = 0x98, caseByte = 0x06), -50, "AA")
        assertNotNull(b)
        assertEquals(AirPodsModel.PRO, b.model)
        assertEquals(60, b.case)
        // status 0x20 means not flipped: the high nibble is the right earbud, the low one the left
        assertEquals(80, b.left)
        assertEquals(90, b.right)
    }

    @Test fun flippedSwapsTheSides() {
        val b = AirPodsParser.parse(packet(status = 0x00, pods = 0x98), -50, "AA")!!
        assertEquals(90, b.left)
        assertEquals(80, b.right)
    }

    @Test fun unknownBatteryIsNull() {
        val b = AirPodsParser.parse(packet(pods = 0xF8, caseByte = 0x0F), -50, "AA")!!
        assertEquals(80, b.left)
        assertNull(b.right)
        assertNull(b.case)
    }

    @Test fun chargingFlags() {
        val b = AirPodsParser.parse(packet(caseByte = 0x76), -50, "AA")!! // flags 0x7, case nibble 6
        assertTrue(b.leftCharging && b.rightCharging && b.caseCharging)
    }

    @Test fun rejectsOtherAdvertisements() {
        assertNull(AirPodsParser.parse(null, -50, "AA"))
        assertNull(AirPodsParser.parse(ByteArray(4), -50, "AA"))
        assertNull(AirPodsParser.parse(packet().also { it[0] = 0x10 }, -50, "AA"))
    }

    @Test fun knowsTheModels() {
        assertEquals(AirPodsModel.PRO_2, AirPodsParser.parse(packet(model = 0x1420), -50, "AA")!!.model)
        assertEquals(AirPodsModel.GEN_3, AirPodsParser.parse(packet(model = 0x1320), -50, "AA")!!.model)
        assertEquals(AirPodsModel.OTHER, AirPodsParser.parse(packet(model = 0x9999), -50, "AA")!!.model)
    }
}

class CaseTrackerTest {
    private fun beacon(addr: String = "A", lid: Int = 1, rssi: Int = -50, left: Int? = 80, case: Int? = 60) =
        AirPodsBeacon(addr, AirPodsModel.PRO, left, left, case, false, false, false, lid, rssi)

    @Test fun whatIsAroundWhenScanningStartsIsNotNews() {
        val t = CaseTracker(warmupMs = 4_000)
        t.reset(0)
        assertNull(t.onBeacon(beacon(), 1_000))
    }

    @Test fun aCaseThatStartsAdvertisingAfterWarmUpIsOpened() {
        val t = CaseTracker(warmupMs = 4_000)
        t.reset(0)
        assertIs<CaseEvent.Opened>(t.onBeacon(beacon(), 6_000))
    }

    @Test fun lidCounterGoingUpOpensIt() {
        val t = CaseTracker(warmupMs = 1_000, cooldownMs = 1_000)
        t.reset(0)
        t.onBeacon(beacon(lid = 1), 500)       // warm-up
        assertNull(t.onBeacon(beacon(lid = 1), 3_000))
        assertIs<CaseEvent.Opened>(t.onBeacon(beacon(lid = 2), 4_000))
    }

    @Test fun aFarAwayCaseIsIgnored() {
        val t = CaseTracker(warmupMs = 1_000)
        t.reset(0)
        assertNull(t.onBeacon(beacon(rssi = -80), 5_000))
    }

    @Test fun doesNotFireTwiceInARow() {
        val t = CaseTracker(warmupMs = 1_000, cooldownMs = 6_000)
        t.reset(0)
        assertIs<CaseEvent.Opened>(t.onBeacon(beacon(lid = 1), 3_000))
        assertNull(t.onBeacon(beacon(lid = 2), 4_000))
    }

    @Test fun silenceThenAdvertisingAgainIsAnOpening() {
        val t = CaseTracker(warmupMs = 1_000, quietMs = 8_000, cooldownMs = 1_000)
        t.reset(0)
        assertIs<CaseEvent.Opened>(t.onBeacon(beacon(), 3_000))
        assertNull(t.onBeacon(beacon(), 5_000))
        assertIs<CaseEvent.Opened>(t.onBeacon(beacon(), 30_000))
    }

    @Test fun batteryChangeIsAnUpdate() {
        val t = CaseTracker(warmupMs = 1_000, cooldownMs = 1_000)
        t.reset(0)
        t.onBeacon(beacon(), 3_000)
        assertIs<CaseEvent.Updated>(t.onBeacon(beacon(left = 70), 4_000))
    }
}
