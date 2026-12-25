package com.kooritea.fcmfix.ui.data

import android.content.Context
import android.os.Build
import android.util.AtomicFile
import android.util.Log
import com.kooritea.fcmfix.ui.model.FirmwareHooks
import com.kooritea.fcmfix.ui.model.HookComparison
import com.kooritea.fcmfix.ui.model.HookKey
import com.kooritea.fcmfix.ui.model.HookResult
import com.kooritea.fcmfix.ui.model.StatusSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** Kept on this device. Never restore a different phone's firmware baseline via Android backup. */
object HookHistory {
    suspend fun record(context: Context, snapshot: StatusSnapshot, versionName: String): HookComparison? =
        withContext(Dispatchers.IO) {
            val current = FirmwareHooks.capture(
                snapshot, Build.VERSION.SDK_INT, Build.DISPLAY, Build.VERSION.INCREMENTAL, versionName,
            ) ?: return@withContext null
            try {
                update(AtomicFile(File(context.noBackupFilesDir, "firmware-hooks-v1")), current)
            } catch (e: IOException) {
                Log.w("HookHistory", "Could not store firmware results", e)
                null
            }
        }

    @Synchronized
    internal fun update(file: AtomicFile, current: FirmwareHooks): HookComparison {
        val old = try {
            DataInputStream(file.openRead().buffered()).use { input ->
                val previous = if (input.readBoolean()) input.readFirmware() else null
                HookComparison(previous, input.readFirmware())
            }
        } catch (_: FileNotFoundException) {
            null
        } catch (e: IOException) {
            Log.w("HookHistory", "Could not read firmware results. Starting a new baseline", e)
            null
        }
        val next = old?.update(current) ?: HookComparison(null, current)
        if (next == old) return next
        file.baseFile.writeRollup {
            writeBoolean(next.previous != null)
            next.previous?.let { writeFirmware(it) }
            writeFirmware(current)
        }
        return next
    }

    private fun DataOutputStream.writeFirmware(firmware: FirmwareHooks) {
        writeInt(firmware.sdk)
        writeUTF(firmware.display)
        writeUTF(firmware.incremental)
        writeUTF(firmware.module)
        writeInt(firmware.results.size)
        for ((key, result) in firmware.results) {
            writeUTF(key.process)
            writeUTF(key.name)
            writeUTF(result.name)
        }
    }

    private fun DataInputStream.readFirmware(): FirmwareHooks {
        val sdk = readInt()
        val display = readUTF()
        val incremental = readUTF()
        val module = readUTF()
        val size = readInt()
        if (size !in 1..512) throw IOException("Invalid group count")
        val results = linkedMapOf<HookKey, HookResult>()
        repeat(size) {
            val key = HookKey(readUTF(), readUTF())
            val value = readUTF()
            results[key] = HookResult.entries.firstOrNull { it.name == value } ?: throw IOException("Invalid hook result")
        }
        return FirmwareHooks(sdk, display, incremental, module, results)
    }
}
