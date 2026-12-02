package dev.ilha.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTextTest {
    @Test fun arrivalNeedsAWordAndAnAmountOfTime() {
        assertTrue(LiveText.looksLikeArrival("Pedido a caminho", "Chega em 12 minutos"))
        assertTrue(LiveText.looksLikeArrival("Your driver", "Arriving in 3 min"))
        assertFalse(LiveText.looksLikeArrival("Treino", "12 min de corrida"))
        assertFalse(LiveText.looksLikeArrival("Pedido confirmado", "Obrigado"))
        assertFalse(LiveText.looksLikeArrival(null, null))
    }

    @Test fun picksOutMinutesAndDistance() {
        assertEquals("12 min", LiveText.minutes("Chega em 12 minutos"))
        assertEquals("3 min", LiveText.minutes("Motorista", "a 3 mins de você"))
        assertNull(LiveText.minutes("sem tempo"))
        assertEquals("200 m", LiveText.distance("Vire à direita em 200 m"))
        assertEquals("1,2 km", LiveText.distance("Siga por 1,2 km"))
    }

    @Test fun formatsAClock() {
        assertEquals("00:07", LiveText.clock(7))
        assertEquals("05:07", LiveText.clock(307))
        assertEquals("1:02:03", LiveText.clock(3723))
        assertEquals("00:00", LiveText.clock(-5))
    }

    @Test fun stopwatchCountsUpAndTimerCountsDown() {
        assertEquals("00:30", LiveText.clockText(baseMs = 1_000_000, countDown = false, nowMs = 1_030_000))
        assertEquals("00:30", LiveText.clockText(baseMs = 1_030_000, countDown = true, nowMs = 1_000_000))
        // a timer that ran out stays at zero
        assertEquals("00:00", LiveText.clockText(baseMs = 1_000_000, countDown = true, nowMs = 1_050_000))
    }

    @Test fun percentIsClamped() {
        assertEquals(50, LiveText.percent(50, 100))
        assertEquals(100, LiveText.percent(120, 100))
        assertEquals(0, LiveText.percent(5, 0))
    }

    @Test fun readsButtonTitles() {
        assertEquals(ButtonKind.PAUSE, LiveText.buttonKind("Pausar"))
        assertEquals(ButtonKind.RESUME, LiveText.buttonKind("Retomar"))
        assertEquals(ButtonKind.STOP, LiveText.buttonKind("Parar"))
        assertEquals(ButtonKind.STOP, LiveText.buttonKind("Cancel"))
        assertEquals(ButtonKind.OTHER, LiveText.buttonKind("Abrir"))
        assertEquals(ButtonKind.OTHER, LiveText.buttonKind(null))
    }

    @Test fun recognisesUploads() {
        assertTrue(LiveText.isUpload("Enviando relatório.pdf", null))
        assertFalse(LiveText.isUpload("Baixando arquivo.zip", null))
    }
}
