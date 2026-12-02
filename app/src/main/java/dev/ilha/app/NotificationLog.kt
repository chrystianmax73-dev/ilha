package dev.ilha.app

import dev.ilha.core.NotifDecision
import dev.ilha.core.NotifKind
import dev.ilha.core.SkipReason
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The last notifications the island looked at, and what it decided.
 * Only app names, categories and the verdict are kept. Never the text of a notification.
 * It lives in memory and is gone when the service stops.
 */
object NotificationLog {
    private const val MAX = 60
    private val entries = ArrayDeque<String>()
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    @Synchronized
    fun add(pkg: String, category: String?, template: String?, decision: NotifDecision) {
        // Media players repeat these every second and would push everything else out of the list.
        if (decision is NotifDecision.Skip && (decision.reason == SkipReason.MEDIA || decision.reason == SkipReason.ONGOING)) return
        val verdict = when (decision) {
            is NotifDecision.Show -> when (decision.kind) {
                NotifKind.CALL -> "MOSTROU (ligação)"
                NotifKind.MESSAGE -> "MOSTROU (mensagem)"
                NotifKind.OTHER -> "MOSTROU (outra)"
                NotifKind.TIMER -> "MOSTROU (timer ou cronômetro)"
                NotifKind.TRANSFER -> "MOSTROU (download ou upload)"
                NotifKind.NAV -> "MOSTROU (navegação)"
                NotifKind.LIVE -> "MOSTROU (pedido ou corrida)"
            }
            is NotifDecision.Skip -> "ignorou: " + reason(decision.reason)
        }
        val style = if (template?.endsWith("MessagingStyle") == true) " estilo=msg" else ""
        push("${clock.format(Date())}  $pkg  cat=${category ?: "-"}$style\n    $verdict")
    }

    /** A notification that passed the rules but was dropped as a repeat. */
    @Synchronized
    fun addDuplicate(pkg: String) = push("${clock.format(Date())}  $pkg\n    ignorou: repetida (mesmo conteúdo há pouco)")

    /** A line that is not about a notification, such as what the Bluetooth scan heard. Facts only, no personal data. */
    @Synchronized
    fun addNote(text: String) = push("${clock.format(Date())}  $text")

    @Synchronized
    fun dump(): String = if (entries.isEmpty()) "Nada ainda. As notificações novas aparecem aqui." else entries.joinToString("\n")

    @Synchronized
    fun clear() = entries.clear()

    private fun push(line: String) {
        entries.addFirst(line)
        while (entries.size > MAX) entries.removeLast()
    }

    private fun reason(r: SkipReason) = when (r) {
        SkipReason.OWN -> "é da própria Ilha"
        SkipReason.SUMMARY -> "resumo de grupo"
        SkipReason.SERVICE -> "serviço em segundo plano"
        SkipReason.ONGOING -> "notificação fixa (em andamento)"
        SkipReason.MEDIA -> "mídia (a música tem tratamento próprio)"
        SkipReason.PROGRESS -> "tem barra de progresso (ainda sem tipo próprio)"
        SkipReason.CATEGORY -> "categoria de sistema, alarme ou navegação (ainda sem tipo próprio)"
        SkipReason.SYSTEM -> "app do sistema"
        SkipReason.HIDDEN_APP -> "app de banco ou da lista de ocultos"
        SkipReason.IGNORED_APP -> "app na lista de ignorados"
        SkipReason.EMPTY -> "sem título nem texto"
        SkipReason.MESSAGES_OFF -> "mensagens desligadas"
        SkipReason.OTHERS_OFF -> "\"outras notificações\" desligado"
        SkipReason.LIVE_OFF -> "\"atividades dos apps\" desligado"
        SkipReason.DUPLICATE -> "repetida"
    }
}
