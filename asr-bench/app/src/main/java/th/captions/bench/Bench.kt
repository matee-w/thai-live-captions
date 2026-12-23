package th.captions.bench

import th.captions.app.asr.Recognizer
import kotlin.math.max
import kotlin.math.min

/** Speech with its correct text, or an empty [reference] if that isn't known. */
class Clip(val audio: FloatArray, val reference: String)

class BenchResult(
    val model: String, val threads: String, val audioSec: Double, val loadMs: Long,
    val rtf: Double, val p95: Double, val worst: Double, val maxLagMs: Double, val updateMs: Double,
    val errorPct: Double?, val pssMb: Double, val text: String,
) {
    val keepsUp get() = rtf <= 0.7 && maxLagMs <= 1500

    fun row() = "| $model | $threads | ${if (keepsUp) "✓" else "✗"} | %.2f | %.0f | %.0f | %.1f | %.2f | %s | %.0f | %.1f |".format(
        rtf, p95, worst, maxLagMs / 1000, updateMs / 1000, errorPct?.let { "%.1f".format(it) } ?: "–", pssMb, loadMs / 1000.0)

    companion object {
        const val HEADER = "| Model | Threads | Keeps up | RTF | p95 ms | Worst ms | Max lag s | Text every s | CER % | PSS MB | Load s |\n" +
            "|---|---|---|---|---|---|---|---|---|---|---|"
    }
}

object Bench {
    private const val SR = 16000
    private const val PIECE = SR / 10 // the app's recording buffer: 100 ms

    /**
     * Feeds the clips, one second of silence after each, the way the app feeds the microphone. It runs as fast
     * as it can but keeps a clock of when each piece would have been spoken, which gives the lag of a live session.
     */
    fun run(asr: Recognizer, model: String, threads: String, clips: List<Clip>, loadMs: Long, pssMb: () -> Double, onText: (String) -> Unit): BenchResult {
        val audio = clips.flatMap { listOf(it.audio, FloatArray(SR)) }
        val x = FloatArray(audio.sumOf { it.size }).also { all -> var at = 0; for (a in audio) { a.copyInto(all, at); at += a.size } }
        asr.reset()
        val times = ArrayList<Double>()
        var clock = 0.0; var maxLag = 0.0
        var last = ""; var updates = 0; var paused = false
        var peak = pssMb()
        var i = 0
        while (i < x.size) {
            val piece = x.copyOfRange(i, min(i + PIECE, x.size)); i += piece.size
            val spokenAt = i * 1000.0 / SR
            clock = max(clock, spokenAt)
            val t0 = System.nanoTime()
            var cap = asr.accept(piece)
            // As in the app: a pause finalises the text so far.
            val quiet = asr.silence ?: 0
            if (quiet < SR) paused = false
            else if (!paused) asr.confirmSilence(SR.toLong())?.let { cap = it; paused = true }
            val ms = (System.nanoTime() - t0) / 1e6
            times += ms
            clock += ms
            maxLag = max(maxLag, clock - spokenAt)
            val text = cap.final + cap.partial
            if (text != last) { last = text; updates++; onText(text) }
            if (times.size % 20 == 0) peak = max(peak, pssMb())
        }
        val t0 = System.nanoTime()
        val text = asr.finish()
        val total = times.sum() + (System.nanoTime() - t0) / 1e6
        peak = max(peak, pssMb())
        // Most pieces only fill a buffer; the ones that ran the model are what counts.
        val busy = times.filter { it > 5 }.sorted()
        val sec = x.size / SR.toDouble()
        return BenchResult(
            model, threads, sec, loadMs, rtf = total / 1000 / sec,
            p95 = busy.getOrElse(((busy.size - 1) * 0.95).toInt()) { 0.0 }, worst = busy.lastOrNull() ?: 0.0,
            maxLagMs = maxLag, updateMs = sec * 1000 / max(1, updates),
            errorPct = if (clips.all { it.reference.isNotEmpty() }) cer(clips.joinToString("") { it.reference }, text) else null,
            pssMb = peak, text = text,
        )
    }

    /** Character error rate in percent, leaving out spaces and punctuation. */
    fun cer(reference: String, text: String): Double {
        fun clean(s: String) = s.lowercase().filter { !it.isWhitespace() && it !in "\"'.,“”()-" }
        val a = clean(reference); val b = clean(text)
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1); next[0] = i
            for (j in 1..b.length) next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            row = next
        }
        return 100.0 * row[b.length] / a.length
    }
}
