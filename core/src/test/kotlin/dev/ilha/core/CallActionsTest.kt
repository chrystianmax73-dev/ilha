package dev.ilha.core

import kotlin.test.Test
import kotlin.test.assertEquals

class CallActionsTest {
    @Test fun answerTitles() {
        for (t in listOf("Atender", "Answer", "Aceitar", "ACCEPT")) assertEquals(CallRole.ANSWER, CallActions.classify(t), t)
    }

    @Test fun declineTitles() {
        for (t in listOf("Recusar", "Decline", "Rejeitar", "Desligar", "Hang up", "Encerrar chamada", "End call")) {
            assertEquals(CallRole.DECLINE, CallActions.classify(t), t)
        }
    }

    @Test fun unrelatedTitlesAreOther() {
        for (t in listOf("Mensagem", "Silenciar", "", null)) assertEquals(CallRole.OTHER, CallActions.classify(t), t.toString())
    }

    @Test fun kindFromCallType() {
        assertEquals(CallKind.INCOMING, CallActions.kind(CallActions.CALL_TYPE_INCOMING, false))
        assertEquals(CallKind.INCOMING, CallActions.kind(CallActions.CALL_TYPE_SCREENING, false))
        assertEquals(CallKind.ONGOING, CallActions.kind(CallActions.CALL_TYPE_ONGOING, true))
    }

    @Test fun kindFallsBackToAnswerButton() {
        assertEquals(CallKind.INCOMING, CallActions.kind(null, true))
        assertEquals(CallKind.ONGOING, CallActions.kind(null, false))
    }
}
