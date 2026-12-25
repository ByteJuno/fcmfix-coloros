package com.kooritea.fcmfix.ui.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

private const val HOUR = 3_600_000L
private const val NIGHT_MIN = 4 * HOUR
private const val NIGHT_MAX = 16 * HOUR
private const val EXIT_WINDOW = 60_000L

internal data class HistoryApp(val pkg: String, val user: Int)

/** Only counts, app identities and the most recent anomaly are retained between queries. */
internal data class HistoryCounts(
    val apps: Map<HistoryApp, Int> = emptyMap(),
    val off: Int = 0,
    val extensions: Int = 0,
    val reconnects: Int = 0,
    val stalls: Int = 0,
    val outages: Int = 0,
    val issueAt: Long = 0L,
    val issue: String = "",
    val partial: Boolean = false,
    val hourly: List<Int> = List(24) { 0 },
) {
    val pushes: Int get() = apps.values.sum()

    fun count(e: DiagnosticEvent, hour: Int? = null): HistoryCounts = when (e.kind) {
        "push" -> {
            val app = HistoryApp(e.pkg, e.user)
            copy(
                apps = apps + (app to (apps.getOrDefault(app, 0) + 1)),
                off = off + if (e.screenOff) 1 else 0,
                hourly = if (hour == null) hourly else hourly.toMutableList().apply { this[hour]++ },
            )
        }
        "extend" -> copy(extensions = extensions + 1)
        "reconnect" -> copy(reconnects = reconnects + 1)
        "stall" -> copy(stalls = stalls + 1, issueAt = e.wall, issue = e.kind)
        "down" -> copy(outages = outages + 1, issueAt = e.wall, issue = e.kind)
        else -> this
    }

    operator fun plus(other: HistoryCounts): HistoryCounts {
        val merged = apps.toMutableMap()
        for ((app, count) in other.apps) merged[app] = merged.getOrDefault(app, 0) + count
        return HistoryCounts(
            apps = merged, off = off + other.off, extensions = extensions + other.extensions,
            reconnects = reconnects + other.reconnects, stalls = stalls + other.stalls, outages = outages + other.outages,
            issueAt = maxOf(issueAt, other.issueAt), issue = if (other.issueAt > issueAt) other.issue else issue,
            partial = partial || other.partial,
            hourly = hourly.zip(other.hourly) { a, b -> a + b },
        )
    }
}

internal data class HistoryNight(
    val start: Long,
    val startElapsed: Long,
    val end: Long = 0L,
    val totals: HistoryCounts = HistoryCounts(),
    val doze: Long = 0L,
    val gaps: Long = 0L,
    val afterExit: Int = 0,
    val lastExit: Long = -1L,
    val interrupted: Boolean = false,
    val stopping: Boolean = false,
) {
    val active: Boolean get() = end == 0L

    /** Durations use the same elapsed clock as the framework. Do not bridge an overwritten ring. */
    fun update(
        previous: History,
        snapshot: StatusSnapshot,
        entries: List<DiagnosticEvent>,
        lost: Boolean,
    ): HistoryNight {
        if (!active) return this
        if (snapshot.monitorId != previous.monitorId) {
            return copy(
                end = maxOf(previous.sampledAt, start), interrupted = true,
                totals = totals.copy(partial = true), stopping = false,
            )
        }
        val until = minOf(snapshot.sampledElapsed, startElapsed + NIGHT_MAX)
        if (until < startElapsed) return this
        var span = maxOf(startElapsed, previous.elapsed)
        var idle = !lost && previous.inDoze
        var idleMs = doze
        var gapMs = gaps
        var exit = if (lost) -1L else lastExit
        var burst = afterExit
        var counts = if (lost) totals.copy(partial = true) else totals
        for (event in entries) {
            if (event.kind == "gap") {
                val from = maxOf(startElapsed, event.elapsed - event.duration)
                gapMs += (minOf(until, event.elapsed) - from).coerceAtLeast(0L)
            }
            if (event.elapsed > until) continue
            if (event.elapsed >= startElapsed) {
                counts = counts.count(event)
                when (event.kind) {
                    "push" -> if (exit >= 0 && event.elapsed - exit in 0L..EXIT_WINDOW) burst++
                    "doze_exit" -> exit = event.elapsed
                }
            }
            if (event.kind == "doze_enter" || event.kind == "doze_exit") {
                if (idle) idleMs += (event.elapsed - span).coerceAtLeast(0L)
                span = maxOf(span, event.elapsed)
                idle = event.kind == "doze_enter"
                if (idle) exit = -1L
            }
        }
        if (until == snapshot.sampledElapsed && idle != snapshot.inDoze) {
            // A missing transition leaves the trailing duration unknown.
            counts = counts.copy(partial = true)
        } else if (idle) {
            idleMs += (until - span).coerceAtLeast(0L)
        }
        val finish = stopping || until - startElapsed >= NIGHT_MIN
        return copy(
            totals = counts, doze = idleMs, gaps = gapMs, lastExit = exit, afterExit = burst,
            end = if (finish) start + (until - startElapsed) else 0L, stopping = false,
        )
    }
}

/** The cursor and the daily rollups are written atomically, including after clearing local history. */
internal data class History(
    val monitorId: Long = 0L,
    val lastId: Long = 0L,
    val sampledAt: Long = 0L,
    val elapsed: Long = 0L,
    val inDoze: Boolean = false,
    val days: Map<LocalDate, HistoryCounts> = emptyMap(),
    val night: HistoryNight? = null,
    val clearedAt: Long = 0L,
) {
    fun clear(now: Long, uptime: Long): History = History(
        monitorId = monitorId, lastId = lastId, clearedAt = now,
        sampledAt = now, elapsed = uptime, inDoze = inDoze,
    )

    fun toggleNight(now: Long, uptime: Long): History {
        val current = night
        return if (current != null && current.active) copy(night = current.copy(stopping = true))
        else copy(night = HistoryNight(now, uptime))
    }

    fun prune(today: LocalDate, zone: ZoneId): History {
        val oldest = today.minusDays(29)
        return copy(
            days = days.filterKeys { it in oldest..today },
            night = night?.takeIf { date(it.start, zone) >= oldest },
        )
    }

    fun record(snapshot: StatusSnapshot, zone: ZoneId = ZoneId.systemDefault()): History {
        if (snapshot.monitorId == 0L || snapshot.sampledAt <= 0L) return this
        val same = monitorId == snapshot.monitorId
        if (same && snapshot.sampledElapsed < elapsed) return this
        val cursor = if (same) lastId else 0L
        val incoming = snapshot.diagnosticEvents.filter { it.id > cursor }
        val fresh = if (clearedAt == 0L) incoming else incoming.filter {
            if (same) it.elapsed > elapsed else it.wall > clearedAt
        }
        val today = date(snapshot.sampledAt, zone)
        val oldest = today.minusDays(29)
        val updated = days.toMutableMap()
        val overflow = incoming.indices.any { index -> incoming[index].id != cursor + index + 1 }
        val timeJump = same && abs((snapshot.sampledAt - sampledAt) - (snapshot.sampledElapsed - elapsed)) > 60_000L
        val broken = !same || overflow || timeJump || days.isEmpty()
        val first = if (broken) fresh.firstOrNull()?.wall ?: snapshot.sampledAt else sampledAt
        val firstDate = date(first, zone).coerceIn(oldest, today)
        // Empty days are zero only if a continuous monitor covers them. Missing dates stay absent.
        var day = firstDate
        while (day <= today) {
            updated.putIfAbsent(day, HistoryCounts())
            day = day.plusDays(1)
        }
        if (broken) {
            updated[firstDate] = updated.getValue(firstDate).copy(partial = true)
            val previous = date(sampledAt, zone)
            updated[previous]?.let { updated[previous] = it.copy(partial = true) }
        }
        for (event in fresh) {
            val localTime = Instant.ofEpochMilli(event.wall).atZone(zone)
            val key = localTime.toLocalDate()
            if (key in oldest..today) {
                updated[key] = (updated[key] ?: HistoryCounts(partial = true)).count(event, localTime.hour)
            }
        }
        return History(
            monitorId = snapshot.monitorId,
            lastId = incoming.lastOrNull()?.id ?: cursor,
            sampledAt = snapshot.sampledAt, elapsed = snapshot.sampledElapsed, inDoze = snapshot.inDoze,
            days = updated, night = night?.update(this, snapshot, fresh, overflow),
        ).prune(today, zone)
    }
}

private fun date(wall: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(wall).atZone(zone).toLocalDate()
