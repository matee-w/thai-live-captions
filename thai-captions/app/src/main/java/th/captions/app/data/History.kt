package th.captions.app.data

import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class Session(val file: File, val startedAt: Date, val durationSec: Int, val preview: String) {
    val text: String get() = runCatching { file.readText().substringAfter("\n\n", "") }.getOrDefault("")
}

/**
 * Caption transcripts, saved as plain text on the device only. Audio is never saved.
 * Transcripts older than [KEEP_DAYS] days are deleted. Used from the UI and the caption thread.
 */
class History(private val dir: File) {
    init { dir.mkdirs() }
    private val fmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)

    private fun file(startedAt: Date) = File(dir, fmt.format(startedAt) + ".txt")
    private fun startOf(f: File): Date? = runCatching { fmt.parse(f.name.removeSuffix(".txt")) }.getOrNull()
    private fun files() = dir.listFiles { f -> f.name.endsWith(".txt") } ?: emptyArray()

    /** Saves a session, replacing an earlier save of the same one. */
    @Synchronized fun save(startedAt: Date, durationSec: Int, text: String) {
        if (text.isBlank()) return
        file(startedAt).writeText("duration=$durationSec\n\n$text")
        prune()
    }

    @Synchronized fun exists(startedAt: Date) = file(startedAt).exists()

    @Synchronized fun list(): List<Session> {
        prune()
        return files().sortedByDescending { it.name }.mapNotNull { f ->
            runCatching {
                val raw = f.readText()
                val dur = raw.substringBefore("\n").substringAfter("duration=").toIntOrNull() ?: 0
                val body = raw.substringAfter("\n\n", "")
                Session(f, startOf(f)!!, dur, body.take(120))
            }.getOrNull()
        }
    }

    @Synchronized fun delete(s: Session) { s.file.delete() }

    @Synchronized fun deleteAll() { files().forEach { it.delete() } }

    @Synchronized fun prune(now: Date = Date()) {
        val oldest = Calendar.getInstance().apply { time = now; add(Calendar.DAY_OF_YEAR, -KEEP_DAYS) }.time
        files().forEach { f -> if (startOf(f)?.before(oldest) == true) f.delete() }
    }

    companion object { const val KEEP_DAYS = 30 }
}
