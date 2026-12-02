package dev.ilha.core

enum class CallRole { ANSWER, DECLINE, OTHER }

enum class CallKind { INCOMING, ONGOING }

/**
 * Works out which button of a call notification does what.
 *
 * Newer dialers use the system call template and give the intents directly. Older ones only
 * give titled buttons, so the title has to be read. Titles are localised, hence the word lists.
 */
object CallActions {
    private val ANSWER_WORDS = listOf(
        "atender", "aceitar", "answer", "accept", "contestar", "responder chamada", "responder",
    )
    private val DECLINE_WORDS = listOf(
        "recusar", "rejeitar", "declinar", "desligar", "encerrar", "decline", "reject",
        "hang up", "hangup", "end call", "dismiss", "rechazar", "colgar",
    )

    fun classify(title: CharSequence?): CallRole {
        val text = title?.toString()?.trim()?.lowercase().orEmpty()
        if (text.isEmpty()) return CallRole.OTHER
        // Decline first: "Encerrar chamada" must not be read as an answer.
        if (DECLINE_WORDS.any { it in text }) return CallRole.DECLINE
        if (ANSWER_WORDS.any { it in text }) return CallRole.ANSWER
        return CallRole.OTHER
    }

    /** Values of the system call template's type extra. */
    const val CALL_TYPE_INCOMING = 1
    const val CALL_TYPE_ONGOING = 2
    const val CALL_TYPE_SCREENING = 3

    fun kind(callType: Int?, hasAnswerAction: Boolean): CallKind = when {
        callType == CALL_TYPE_INCOMING || callType == CALL_TYPE_SCREENING -> CallKind.INCOMING
        callType == CALL_TYPE_ONGOING -> CallKind.ONGOING
        hasAnswerAction -> CallKind.INCOMING
        else -> CallKind.ONGOING
    }
}
