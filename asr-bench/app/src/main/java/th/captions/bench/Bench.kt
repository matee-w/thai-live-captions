package th.captions.bench

import android.os.Debug
import android.os.SystemClock

data class BenchResult(
    val model: String,
    val threads: Int,
    val audioSec: Double,
    val loadMs: Long,
    val computeMs: Double,
    val chunkMs: Double,
    val p50: Double,
    val p95: Double,
    val max: Double,
    val pssMb: Double,
    val text: String,
) {
    val rtf get() = computeMs / 1000.0 / audioSec
    fun report(): String = buildString {
        appendLine("== $model  (threads=$threads)")
        appendLine("audio %.1f s · load %d ms · PSS %.0f MB".format(audioSec, loadMs, pssMb))
        appendLine("RTF %.3f  %s".format(rtf, if (rtf <= 0.5) "PASS (≤0.5)" else "FAIL (>0.5)"))
        appendLine("per chunk (%.0f ms audio): p50 %.1f · p95 %.1f · max %.1f ms".format(chunkMs, p50, p95, max))
        appendLine("text: $text")
    }
}

object Bench {
    fun pssMb(): Double {
        val mi = Debug.MemoryInfo()
        Debug.getMemoryInfo(mi)
        return mi.totalPss / 1024.0
    }

    /** Runs the whole file through the model as fast as possible and measures compute per chunk. */
    fun runFile(asr: StreamingAsr, audio: FloatArray, threads: Int, loadMs: Long, onPartial: (String) -> Unit): BenchResult {
        asr.reset()
        val n = asr.chunkSamples
        val times = ArrayList<Double>()
        var text = ""
        var peakPss = pssMb()
        var off = 0
        while (off < audio.size) {
            val chunk = FloatArray(n)
            System.arraycopy(audio, off, chunk, 0, minOf(n, audio.size - off))
            val t0 = SystemClock.elapsedRealtimeNanos()
            text = asr.accept(chunk)
            times += (SystemClock.elapsedRealtimeNanos() - t0) / 1e6
            off += n
            if (times.size % 10 == 0) {
                onPartial(text)
                peakPss = maxOf(peakPss, pssMb())
            }
        }
        val t0 = SystemClock.elapsedRealtimeNanos()
        text = asr.finish()
        val finishMs = (SystemClock.elapsedRealtimeNanos() - t0) / 1e6
        peakPss = maxOf(peakPss, pssMb())
        val sorted = times.sorted()
        fun pct(p: Double) = if (sorted.isEmpty()) 0.0 else sorted[((sorted.size - 1) * p).toInt()]
        return BenchResult(
            model = asr.name, threads = threads,
            audioSec = audio.size / 16000.0, loadMs = loadMs,
            computeMs = times.sum() + finishMs, chunkMs = n / 16.0,
            p50 = pct(0.5), p95 = pct(0.95), max = sorted.lastOrNull() ?: 0.0,
            pssMb = peakPss, text = text,
        )
    }
}
