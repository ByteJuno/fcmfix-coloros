package com.kooritea.fcmfix.ui.data

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.Log
import com.kooritea.fcmfix.ui.model.HookComparison
import com.kooritea.fcmfix.ui.model.PublicReport
import com.kooritea.fcmfix.ui.model.StatusSnapshot
import com.kooritea.fcmfix.ui.model.StatusReport
import com.kooritea.fcmfix.ui.model.ReportLanguage
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.util.HookStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Only the full report runs the bundled collect-report.sh as root. */
object ReportExporter {
    private const val TAG = "ReportExporter"

    class Failure(message: String) : Exception(message)

    suspend fun exportPublic(
        context: Context,
        packageName: String?,
        snapshot: StatusSnapshot,
        versionName: String,
        language: ReportLanguage,
        comparison: HookComparison? = null,
    ): File = writeReport(context, "public") { report ->
        report.writeText(PublicReport.summary(
            snapshot, packageName, versionName, Build.VERSION.SDK_INT, Build.DISPLAY, language, comparison,
        ))
    }

    suspend fun exportCompatibility(context: Context, comparison: HookComparison, language: ReportLanguage): File =
        writeReport(context, "compatibility") { report ->
            report.writeText(PublicReport.compatibility(comparison, language))
        }

    /** Reusing the file name could let a share of a summary point to a later full report. */
    private suspend fun writeReport(context: Context, kind: String, write: (File) -> Unit): File = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "reports")
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create $dir")
            val report = File.createTempFile("fcmfix-$kind-", ".txt", dir)
            try {
                write(report)
            } catch (e: Exception) {
                if (!report.delete()) Log.w(TAG, "Cannot remove incomplete $kind report")
                throw e
            }
            dir.listFiles()?.forEach { if (it != report && !it.delete()) Log.w(TAG, "Cannot remove old report") }
            report
        } catch (e: IOException) {
            throw Failure(context.getString(R.string.write_failed))
        }
    }

    /** Returns the report file in the cache; throws Failure with a message for the user. */
    suspend fun export(context: Context, packageName: String?, appendix: String): File = writeReport(context, "report") { report ->
        try {
            val script = File(context.cacheDir, "collect-report.sh")
            context.assets.open("collect-report.sh").use { input -> FileOutputStream(script).use { input.copyTo(it) } }
            val command = "sh " + script.absolutePath + " -" + (packageName?.let { " $it" } ?: "")
            val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
            try {
                process.outputStream.close()
                var readFailed = false
                val reader = Thread({
                    try {
                        process.inputStream.use { input -> FileOutputStream(report).use { input.copyTo(it) } }
                    } catch (e: IOException) {
                        readFailed = true
                    }
                }, "FCMFix-report-reader")
                reader.start()
                val completed = process.waitFor(120, TimeUnit.SECONDS)
                if (!completed) process.destroyForcibly()
                reader.join(5000)
                if (!completed || reader.isAlive || readFailed) throw Failure(context.getString(R.string.report_incomplete))
                val head = readHead(report)
                if (!head.startsWith("FCMFix report")) {
                    throw Failure(if (head.isBlank()) context.getString(R.string.root_denied) else head.trim())
                }
                if (process.exitValue() != 0) throw Failure(context.getString(R.string.report_incomplete))
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
            FileOutputStream(report, true).use { it.write(appendix.toByteArray()) }
        } catch (e: IOException) {
            throw Failure(context.getString(R.string.su_failed, e.message))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw Failure(context.getString(R.string.interrupted))
        }
    }

    /** Report sections for the module log lines each hooked process kept since boot. */
    fun logsText(logs: Bundle, language: ReportLanguage): String {
        val text = StringBuilder()
        for ((process, label) in StatusSnapshot.PROCESSES) {
            val name = StatusReport.processLabel(process, label, language)
            text.append(language.text("\n== FCMFix 模块日志（$name，由模块自身保留，不受 logcat 缓冲区限制）\n", "\n== FCMFix module logs ($name; retained by the module independently of logcat)\n"))
            val lines = logLines(logs, process + HookStatus.LOGS_SUFFIX, language)
            if (lines == null) text.append(language.text("未响应：模块未在该进程加载\n", "No response: module not loaded in this process\n")) else lines.forEach { text.append(it).append('\n') }
        }
        return text.toString()
    }

    /** Packed since 13.0-rc7; a process still running an older version sends the plain list. */
    private fun logLines(logs: Bundle, key: String, language: ReportLanguage): List<String>? {
        logs.getByteArray(key)?.let { packed ->
            return try {
                HookStatus.unpack(packed)
            } catch (e: IOException) {
                listOf(language.text("无法解压日志：$e", "Cannot decompress logs: $e"))
            }
        }
        return logs.getStringArrayList(key)
    }

    private fun readHead(file: File): String {
        if (!file.isFile) return ""
        val buffer = ByteArray(512)
        val read = file.inputStream().use { it.read(buffer) }
        return if (read <= 0) "" else String(buffer, 0, read)
    }
}
