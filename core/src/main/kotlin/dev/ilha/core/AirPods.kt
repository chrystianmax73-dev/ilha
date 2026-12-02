package dev.ilha.core

enum class AirPodsModel(val label: String) {
    PRO("AirPods Pro"), PRO_2("AirPods Pro 2"), GEN_1("AirPods"), GEN_2("AirPods 2"), GEN_3("AirPods 3"), MAX("AirPods Max"), OTHER("AirPods"),
}

/**
 * What one Bluetooth advertisement from AirPods (or their case) says. Battery values are percentages,
 * or null when the AirPods do not know them.
 */
data class AirPodsBeacon(
    val address: String,
    val model: AirPodsModel,
    val left: Int?,
    val right: Int?,
    val case: Int?,
    val leftCharging: Boolean,
    val rightCharging: Boolean,
    val caseCharging: Boolean,
    /** Goes up each time the case lid is opened. */
    val lidCounter: Int,
    /** Signal strength in dBm: closer to zero is nearer to the phone. */
    val rssi: Int,
)

/**
 * Reads the "proximity pairing" advertisement Apple's earbuds broadcast. The layout is not documented by
 * Apple: it comes from people who reverse engineered it, so it can change with new firmware.
 *
 * Bytes, after the Apple company id: 0 type (0x07), 1 length (0x19), 2 prefix, 3 and 4 model, 5 status,
 * 6 battery of the two earbuds (one nibble each), 7 charging flags (high nibble) and case battery (low nibble),
 * 8 lid open counter, 9 colour.
 */
object AirPodsParser {
    /** Apple's Bluetooth company id. */
    const val APPLE_ID = 0x004C

    fun parse(data: ByteArray?, rssi: Int, address: String): AirPodsBeacon? {
        if (data == null || data.size < 9) return null
        if (data[0].toInt() != 0x07 || data[1].toInt() != 0x19) return null
        val b = IntArray(data.size) { data[it].toInt() and 0xFF }

        val status = b[5]
        // One bit of the status says which earbud is which side, because they can be swapped in the case.
        val flipped = (status and 0x20) == 0
        val podsNibbles = b[6]
        val high = (podsNibbles shr 4) and 0xF
        val low = podsNibbles and 0xF
        val leftRaw = if (flipped) high else low
        val rightRaw = if (flipped) low else high

        val flags = (b[7] shr 4) and 0xF
        val leftCharging = (flags and (if (flipped) 0x2 else 0x1)) != 0
        val rightCharging = (flags and (if (flipped) 0x1 else 0x2)) != 0

        return AirPodsBeacon(
            address = address,
            model = model((b[3] shl 8) or b[4]),
            left = level(leftRaw),
            right = level(rightRaw),
            case = level(b[7] and 0xF),
            leftCharging = leftCharging,
            rightCharging = rightCharging,
            caseCharging = (flags and 0x4) != 0,
            lidCounter = b[8],
            rssi = rssi,
        )
    }

    /** 0 to 10 is a percentage in tens. Anything higher means "unknown". */
    private fun level(nibble: Int): Int? = if (nibble in 0..10) nibble * 10 else null

    private fun model(id: Int) = when (id) {
        0x0E20 -> AirPodsModel.PRO
        0x1420 -> AirPodsModel.PRO_2
        0x0220 -> AirPodsModel.GEN_1
        0x0F20 -> AirPodsModel.GEN_2
        0x1320 -> AirPodsModel.GEN_3
        0x0A20 -> AirPodsModel.MAX
        else -> AirPodsModel.OTHER
    }
}

sealed interface CaseEvent {
    /** The case was just opened next to the phone. */
    data class Opened(val beacon: AirPodsBeacon) : CaseEvent
    /** Same case, new battery numbers. */
    data class Updated(val beacon: AirPodsBeacon) : CaseEvent
}

/**
 * Turns a stream of advertisements into "the case was opened".
 *
 * Opening shows up as the lid counter going up, or as a case that was silent starting to advertise.
 * What is already around when scanning starts is not news, so a short warm-up only listens.
 * Only a close signal counts, so someone else's earbuds across the room do not pop up.
 */
class CaseTracker(
    private val nearRssi: Int = -62,
    private val quietMs: Long = 8_000,
    private val warmupMs: Long = 4_000,
    private val cooldownMs: Long = 6_000,
) {
    private class Seen(var lid: Int, var lastAt: Long, var left: Int?, var right: Int?, var case: Int?)

    private val seen = HashMap<String, Seen>()
    private var startedAt: Long? = null
    private var lastOpenedAt: Long? = null

    /** Call when scanning (re)starts. Forgets the past and begins a warm-up. */
    fun reset(now: Long) {
        seen.clear()
        startedAt = now
    }

    fun onBeacon(b: AirPodsBeacon, now: Long): CaseEvent? {
        val started = startedAt ?: now.also { startedAt = it }
        val prev = seen[b.address]
        val record = prev ?: Seen(b.lidCounter, now, b.left, b.right, b.case).also { seen[b.address] = it }
        val wasQuiet = prev == null || now - prev.lastAt > quietMs
        val lidMoved = prev != null && prev.lid != b.lidCounter
        val changedBattery = prev != null && (prev.left != b.left || prev.right != b.right || prev.case != b.case)

        record.lid = b.lidCounter
        record.lastAt = now
        record.left = b.left; record.right = b.right; record.case = b.case

        val warm = now - started >= warmupMs
        val near = b.rssi >= nearRssi
        val last = lastOpenedAt
        val rested = last == null || now - last >= cooldownMs
        if (warm && near && (wasQuiet || lidMoved) && rested) {
            lastOpenedAt = now
            return CaseEvent.Opened(b)
        }
        return if (changedBattery && near) CaseEvent.Updated(b) else null
    }
}
