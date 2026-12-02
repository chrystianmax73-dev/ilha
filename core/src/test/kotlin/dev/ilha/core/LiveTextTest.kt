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

    @Test fun aWindowOrAClockTimeIsAnArrivalToo() {
        assertTrue(LiveText.looksLikeArrival("20:54-21:09", "Preparando seu pedido"))
        assertTrue(LiveText.looksLikeArrival("Pedido a caminho", "Chega às 19:56"))
        assertFalse(LiveText.looksLikeArrival("Reunião", "10:00-11:00 na sala 2"))
    }

    @Test fun arrivalTakesTheEndOfAWindow() {
        assertEquals("21:09", LiveText.arrival("20:54-21:09", "Preparando seu pedido")?.value)
        assertEquals("Chega até", LiveText.arrival("20:54-21:09", null)?.label)
        assertEquals("09:05", LiveText.arrival("Pedido", "chega às 9:05")?.value)
        assertEquals("12 min", LiveText.arrival("Pedido a caminho", "Chega em 12 minutos")?.value)
        assertEquals("Chega em", LiveText.arrival("Pedido a caminho", "Chega em 12 minutos")?.label)
        assertNull(LiveText.arrival("Pedido confirmado", "Obrigado"))
    }

    @Test fun deliveryStageReadsTheWords() {
        assertEquals(0, LiveText.deliveryStage("Pedido confirmado", null))
        assertEquals(1, LiveText.deliveryStage("20:54-21:09", "Preparando seu pedido"))
        assertEquals(1, LiveText.deliveryStage("Pedido sendo preparado", "Albert está indo até a loja"))
        assertEquals(2, LiveText.deliveryStage("Pedido a caminho", null))
        assertEquals(2, LiveText.deliveryStage("Saiu para entrega", null))
        assertEquals(3, LiveText.deliveryStage("Pedido entregue", null))
        assertEquals(3, LiveText.deliveryStage("Seu pedido chegou", null))
        assertNull(LiveText.deliveryStage("Cupom de desconto", "Aproveite"))
    }

    @Test fun deliveryStageIgnoresAccents() = assertEquals(1, LiveText.deliveryStage("PREPARAÇÃO", "em produção"))

    @Test fun aWindowAloneIsNotATitle() {
        assertTrue(LiveText.isWindowOnly("20:54-21:09"))
        assertFalse(LiveText.isWindowOnly("Pedido a caminho"))
    }

    @Test fun conversationNameDropsTheCountTheAppAdds() {
        assertEquals("Família", LiveText.conversationName("Família (3 mensagens)"))
        assertEquals("Trabalho", LiveText.conversationName("Trabalho (2 novas mensagens)"))
        assertEquals("Team", LiveText.conversationName("Team (5 messages)"))
        assertEquals("Mãe", LiveText.conversationName("Mãe"))
        assertEquals("Ano (2024)", LiveText.conversationName("Ano (2024)"))
    }
}
