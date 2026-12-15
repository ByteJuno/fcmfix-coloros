package com.kooritea.fcmfix.ui.model

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/** One user-initiated observation. Consecutive polls overlap. Never join two requests. */
internal data class DeliveryTest(
    val pkg: String,
    val user: Int,
    val monitorId: Long,
    val started: Long,
    val cursor: Long,
    val push: DiagnosticEvent? = null,
    val window: DiagnosticEvent? = null,
    val service: DiagnosticEvent? = null,
    val extensions: Int = 0,
    val repeated: Boolean = false,
    val partial: Boolean = false,
    val unavailable: Boolean = false,
    val finished: Boolean = false,
) : java.io.Serializable {
    fun observe(snapshot: StatusSnapshot, elapsed: Long): DeliveryTest {
        if (finished) return this
        val expired = elapsed - started >= TIMEOUT
        if (snapshot.monitorId == 0L) return copy(unavailable = true, finished = expired)
        if (snapshot.monitorId != monitorId) return copy(partial = true, finished = true)
        val events = snapshot.diagnosticEvents
        var result = copy(finished = expired, unavailable = false)
        for (event in events) {
            if (event.id <= result.cursor) continue
            // Live queries keep only a tail. A gap wholly before Start cannot affect this trial.
            val gap = event.id > result.cursor + 1 && event.elapsed >= started
            result = result.copy(cursor = event.id, partial = result.partial || gap)
            if (event.elapsed !in started..(started + TIMEOUT) || event.pkg != pkg || event.user != user) continue
            if (event.kind == "push") {
                if (result.push != null) return result.copy(repeated = true, finished = true)
                result = result.copy(push = event)
                continue
            }
            if (result.push == null) continue
            result = when (event.kind) {
                "window" -> result.copy(window = result.window ?: event)
                "service" -> result.copy(service = result.service ?: event)
                "extend" -> result.copy(extensions = result.extensions + 1)
                else -> result
            }
        }
        return result
    }

    companion object {
        const val TIMEOUT = 300_000L
        val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
            .withResolverStyle(java.time.format.ResolverStyle.STRICT)

        /** Manual times are from one short trial. Allow midnight rollover, reject reversed entries. */
        fun latency(sent: String, shown: String): Int? = try {
            val from = LocalTime.parse(sent.trim(), clock).toSecondOfDay()
            val to = LocalTime.parse(shown.trim(), clock).toSecondOfDay()
            ((to - from + 86400) % 86400).takeIf { it <= TIMEOUT / 1000 }
        } catch (_: DateTimeParseException) {
            null
        }
    }
}
