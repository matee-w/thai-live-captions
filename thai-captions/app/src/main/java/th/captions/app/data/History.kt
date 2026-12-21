package th.captions.app.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Session(val file: File, val startedAt: Date, val durationSec: Int, val preview: String) {
    val text: String get() = file.readText().substringAfter("\n\n", "")
}

/** Caption transcripts, saved as plain text on the device only. Audio is never saved. */
class History(ctx: Context) {
    private val dir = File(ctx.filesDir, "sessions").apply { mkdirs() }
    private val fmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)

    fun save(startedAt: Date, durationSec: Int, text: String) {
        if (text.isBlank()) return
        File(dir, fmt.format(startedAt) + ".txt").writeText("duration=$durationSec\n\n$text")
    }

    fun list(): List<Session> = (dir.listFiles { f -> f.name.endsWith(".txt") } ?: emptyArray())
        .sortedByDescending { it.name }
        .mapNotNull { f ->
            runCatching {
                val raw = f.readText()
                val dur = raw.substringBefore("\n").substringAfter("duration=").toIntOrNull() ?: 0
                val body = raw.substringAfter("\n\n", "")
                Session(f, fmt.parse(f.name.removeSuffix(".txt"))!!, dur, body.take(120))
            }.getOrNull()
        }

    fun delete(s: Session) { s.file.delete() }
}
