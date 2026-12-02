package dev.ilha.core

enum class ButtonKind { PAUSE, RESUME, STOP, OTHER }

/** Small helpers for the things that go on for a while: clocks, arrival times, distances, buttons. */
object LiveText {
    private val ARRIVAL_WORDS = Regex(
        "(chega|chegando|chegada|a caminho|saiu para entrega|entrega|pedido|motorista|embarque|arriv|away|pick.?up|delivery|your driver)",
        RegexOption.IGNORE_CASE,
    )
    private val MINUTES = Regex("(\\d{1,3})\\s*(min|mins|minutos|minutes)\\b", RegexOption.IGNORE_CASE)
    /** "20:54-21:09": the window an order or a ride is expected in. */
    private val WINDOW = Regex("(\\d{1,2})[:h](\\d{2})\\s*[-\u2013\u2014]\\s*(\\d{1,2})[:h](\\d{2})")
    private val CLOCK_TIME = Regex("(?:\u00e0s|as|at\u00e9|ate|at|by)\\s*(\\d{1,2})[:h](\\d{2})", RegexOption.IGNORE_CASE)
    private val COUNT_SUFFIX = Regex("\\s*\\(\\d+\\s*(?:novas?\\s+)?(?:mensagens?|messages?|msgs?)\\)\\s*$", RegexOption.IGNORE_CASE)
    private val DISTANCE = Regex("(\\d+(?:[.,]\\d+)?)\\s*(km|m)\\b", RegexOption.IGNORE_CASE)

    /** An ongoing notification that talks about when something arrives, such as an order or a ride. */
    fun looksLikeArrival(title: String?, text: String?): Boolean {
        val all = listOfNotNull(title, text).joinToString(" ")
        return all.isNotBlank() && ARRIVAL_WORDS.containsMatchIn(all) &&
            (MINUTES.containsMatchIn(all) || WINDOW.containsMatchIn(all) || CLOCK_TIME.containsMatchIn(all))
    }

    /** True when the text has a window such as "20:54-21:09". */
    fun hasWindow(title: String?, text: String?): Boolean =
        WINDOW.containsMatchIn(listOfNotNull(title, text).joinToString(" "))

    /** True when the whole text is only a time window, which makes a poor title. */
    fun isWindowOnly(text: String?): Boolean = text != null && WINDOW.matchEntire(text.trim()) != null

    /** When something arrives: "Chega at\u00e9" and the end of the window, or "Chega em" and the minutes. Null when unknown. */
    class Arrival(val label: String, val value: String)

    fun arrival(title: String?, text: String?): Arrival? {
        val all = listOfNotNull(title, text).joinToString(" ")
        WINDOW.find(all)?.let { return Arrival("Chega at\u00e9", "%02d:%s".format(it.groupValues[3].toInt(), it.groupValues[4])) }
        CLOCK_TIME.find(all)?.let { return Arrival("Chega at\u00e9", "%02d:%s".format(it.groupValues[1].toInt(), it.groupValues[2])) }
        MINUTES.find(all)?.let { return Arrival("Chega em", "${it.groupValues[1]} min") }
        return null
    }

    /**
     * Where an order is, from 0 to 3: confirmed, being prepared, on its way, delivered. Read from the words of the
     * notification, so it is a guess that fails quietly: null when no word says.
     */
    fun deliveryStage(title: String?, text: String?): Int? {
        val all = java.text.Normalizer.normalize(listOfNotNull(title, text).joinToString(" ").lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
        fun any(vararg w: String) = w.any { it in all }
        return when {
            any("entregue", "chegou", "delivered") -> 3
            any("a caminho", "saiu para", "saiu pra", "entregador", "motoboy", "chegando", "on the way", "out for delivery") -> 2
            any("prepar", "cozinha", "em producao") -> 1
            any("confirmad", "aceit", "recebid", "aguardando", "confirmed", "received", "waiting") -> 0
            else -> null
        }
    }

    /** A conversation's name without the count some apps add to it, such as "Fam\u00edlia (3 mensagens)". */
    fun conversationName(title: String): String = title.replace(COUNT_SUFFIX, "").trim().ifEmpty { title }

    /** "12 min" from a sentence such as "Chega em 12 minutos", or null. */
    fun minutes(vararg parts: String?): String? {
        val all = parts.filterNotNull().joinToString(" ")
        return MINUTES.find(all)?.let { "${it.groupValues[1]} min" }
    }

    /** "200 m" or "1,2 km" from a navigation instruction, or null. */
    fun distance(vararg parts: String?): String? {
        val all = parts.filterNotNull().joinToString(" ")
        return DISTANCE.find(all)?.let { "${it.groupValues[1]} ${it.groupValues[2].lowercase()}" }
    }

    /** "05:07", or "1:02:03" past an hour. Negative becomes zero. */
    fun clock(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }

    /**
     * What a running clock shows. A stopwatch counts up from [baseMs]; a timer counts down to it.
     * [nowMs] and [baseMs] are both wall-clock milliseconds, as in a notification's "when".
     */
    fun clockText(baseMs: Long, countDown: Boolean, nowMs: Long): String =
        clock(if (countDown) (baseMs - nowMs + 999) / 1000 else (nowMs - baseMs) / 1000)

    fun percent(progress: Int, max: Int): Int = if (max <= 0) 0 else (progress.coerceIn(0, max) * 100L / max).toInt()

    fun isUpload(title: String?, text: String?): Boolean =
        Regex("(enviando|envio|upload|uploading|sending)", RegexOption.IGNORE_CASE).containsMatchIn(listOfNotNull(title, text).joinToString(" "))

    /** Which job a notification button does, read from its title in Portuguese or English. */
    fun buttonKind(title: CharSequence?): ButtonKind {
        val t = title?.toString()?.trim()?.lowercase().orEmpty()
        if (t.isEmpty()) return ButtonKind.OTHER
        return when {
            listOf("pausar", "pause", "pausa").any { it in t } -> ButtonKind.PAUSE
            listOf("retomar", "continuar", "resume", "play", "iniciar", "start", "reiniciar").any { it in t } -> ButtonKind.RESUME
            listOf("parar", "stop", "encerrar", "cancelar", "cancel", "finalizar", "fechar", "terminar").any { it in t } -> ButtonKind.STOP
            else -> ButtonKind.OTHER
        }
    }
}
