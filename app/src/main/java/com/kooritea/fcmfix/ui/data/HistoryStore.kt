package com.kooritea.fcmfix.ui.data

import android.content.Context
import android.os.SystemClock
import com.kooritea.fcmfix.ui.model.History
import com.kooritea.fcmfix.ui.model.HistoryApp
import com.kooritea.fcmfix.ui.model.HistoryCounts
import com.kooritea.fcmfix.ui.model.HistoryNight
import com.kooritea.fcmfix.ui.model.StatusSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.LocalDate
import java.time.ZoneId

internal data class HistoryState(val history: History = History(), val failed: Boolean = false)

/** App-private rollups. The UI ingests existing events on self-check, requiring no timers or alarms. */
class HistoryStore private constructor(private val path: Lazy<File>?) {
    constructor(context: Context) : this(context.applicationContext.let { app ->
        lazy { File(app.noBackupFilesDir, "push-history-v1") }
    })
    private val mutableState = MutableStateFlow(HistoryState())
    internal val state = mutableState.asStateFlow()

    suspend fun record(snapshot: StatusSnapshot) = update { old -> old.record(snapshot) }
    internal suspend fun toggleNight() = update { old -> old.toggleNight(System.currentTimeMillis(), SystemClock.elapsedRealtime()) }
    internal suspend fun clear() = update(reset = true) { old -> old.clear(System.currentTimeMillis(), SystemClock.elapsedRealtime()) }

    private suspend fun update(reset: Boolean = false, change: (History) -> History) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            try {
                val file = path?.value
                val old = if (reset || file == null) mutableState.value.history else read(file)
                val next = change(old).prune(LocalDate.now(), ZoneId.systemDefault())
                // Consecutive checks by the live test often only change the timestamp. Keep the
                // latest sample in memory. A night in progress always checkpoints its durations.
                if (reset || old != next.copy(sampledAt = old.sampledAt, elapsed = old.elapsed) ||
                    next.sampledAt - old.sampledAt >= 60_000L || next.night?.active == true) {
                    if (file != null) write(file, next)
                }
                mutableState.value = HistoryState(next)
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(failed = true)
            }
        }
    }

    private fun read(file: File): History {
        val stream = try {
            file.inputStream()
        } catch (_: FileNotFoundException) {
            return History()
        }
        return DataInputStream(stream.buffered()).use { input ->
            with(input) {
                val history = History(readLong(), readLong(), readLong(), readLong(), readBoolean(), clearedAt = readLong())
                val days = buildMap {
                    repeat(readInt().also { require(it in 0..30) }) { put(LocalDate.ofEpochDay(readLong()), counts()) }
                }
                val night = if (!readBoolean()) null else HistoryNight(
                    start = readLong(), startElapsed = readLong(), end = readLong(), totals = counts(),
                    doze = readLong(), gaps = readLong(), afterExit = readInt(), lastExit = readLong(),
                    interrupted = readBoolean(), stopping = readBoolean(),
                )
                history.copy(days = days, night = night)
            }
        }
    }

    private fun write(file: File, history: History) = file.writeRollup {
        writeLong(history.monitorId)
        writeLong(history.lastId)
        writeLong(history.sampledAt)
        writeLong(history.elapsed)
        writeBoolean(history.inDoze)
        writeLong(history.clearedAt)
        writeInt(history.days.size)
        for ((day, totals) in history.days) {
            writeLong(day.toEpochDay())
            counts(totals)
        }
        writeBoolean(history.night != null)
        history.night?.let {
            writeLong(it.start)
            writeLong(it.startElapsed)
            writeLong(it.end)
            counts(it.totals)
            writeLong(it.doze)
            writeLong(it.gaps)
            writeInt(it.afterExit)
            writeLong(it.lastExit)
            writeBoolean(it.interrupted)
            writeBoolean(it.stopping)
        }
    }

    companion object {
        private val lock = Any()

        /** The demo starts with fresh sample data and never reads or writes the app history file. */
        internal fun inMemory() = HistoryStore(null)
    }
}

/** Keep the previous file intact on error. Files.move also reports a failed replacement to the UI. */
internal fun File.writeRollup(block: DataOutputStream.() -> Unit) {
    val temporary = File(parentFile, name + ".tmp")
    try {
        temporary.outputStream().use { stream ->
            val output = DataOutputStream(stream.buffered())
            output.block()
            output.flush()
            stream.fd.sync()
        }
        Files.move(temporary.toPath(), toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    } finally {
        Files.deleteIfExists(temporary.toPath())
    }
}

private fun DataOutputStream.counts(counts: HistoryCounts) {
    writeInt(counts.apps.size)
    for ((app, count) in counts.apps) {
        writeUTF(app.pkg)
        writeInt(app.user)
        writeInt(count)
    }
    writeInt(counts.off)
    writeInt(counts.extensions)
    writeInt(counts.reconnects)
    writeInt(counts.stalls)
    writeInt(counts.outages)
    writeLong(counts.issueAt)
    writeUTF(counts.issue)
    writeBoolean(counts.partial)
    counts.hourly.forEach(::writeInt)
}

private fun DataInputStream.counts() = HistoryCounts(
    apps = buildMap {
        repeat(readInt().also { require(it in 0..100_000) }) { put(HistoryApp(readUTF(), readInt()), readInt()) }
    },
    off = readInt(), extensions = readInt(), reconnects = readInt(), stalls = readInt(), outages = readInt(),
    issueAt = readLong(), issue = readUTF(), partial = readBoolean(),
    hourly = List(24) { readInt() },
)
