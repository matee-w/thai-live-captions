package th.captions.app.asr

import ai.onnxruntime.OrtSession
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlin.math.abs

/**
 * Runs a model's encoder on the GPU (or another chip Android's NNAPI offers) when that really helps.
 *
 * NNAPI drivers vary: some are slower than the CPU, some give wrong numbers, some crash the app. So the first
 * time, both are run on the same audio, and the GPU is used only if it agrees with the CPU and is faster.
 * The outcome is remembered until the switch in Settings is turned on again or something it depends on changes.
 *
 * Only 32-bit models can use it: NNAPI has no MatMulInteger, which does nearly all the work in the int8 ones.
 */
class Accelerator(ctx: Context) {
    enum class Outcome { UNTESTED, GPU, SLOWER, FAILED }
    data class Result(val outcome: Outcome, val gpuMs: Int = 0, val cpuMs: Int = 0)

    private val prefs = ctx.getSharedPreferences("accelerator", Context.MODE_PRIVATE)

    /** Observable from Compose. */
    var result by mutableStateOf(load()); private set

    init {
        // Still set from last time: the driver took the whole app down.
        if (prefs.getBoolean(TRYING, false)) { save(Result(Outcome.FAILED)); prefs.edit().putBoolean(TRYING, false).commit() }
    }

    /** Tests again at the next start. */
    fun forget() = save(Result(Outcome.UNTESTED))

    fun failed() = save(Result(Outcome.FAILED))

    /**
     * Opens [file] on the GPU if that is worth it, otherwise null. [dims] are the input sizes to fix there.
     * [run] encodes some seconds of test audio; its last argument says whether the sizes are fixed.
     */
    fun open(file: File, threads: Int, dims: Map<String, Long>, run: (OrtSession, Int, Boolean) -> FloatArray): OrtSession? {
        val key = "${file.path}|$threads|${Build.FINGERPRINT}"
        if (prefs.getString(KEY, null) != key) { forget(); prefs.edit().putString(KEY, key).apply() }
        val known = result.outcome
        if (known == Outcome.SLOWER || known == Outcome.FAILED) return null

        prefs.edit().putBoolean(TRYING, true).commit()
        var gpu: OrtSession? = null
        var cpu: OrtSession? = null
        var keep = false
        try {
            val g = Ort.nnapiSession(file, threads, dims).also { gpu = it }
            if (known == Outcome.GPU) {
                run(g, 2, true)
                keep = true
            } else {
                val c = Ort.session(file, threads).also { cpu = it }
                if (!listOf(2, 6).all { sec -> agree(run(c, sec, false), run(g, sec, true)) }) {
                    failed()
                } else {
                    // 4 s is a typical length. The CPU takes less time for less audio; the GPU always works on the full size.
                    val cpuMs = time { run(c, 4, false) }
                    val gpuMs = time { run(g, 4, true) }
                    keep = gpuMs < cpuMs * 0.9
                    save(Result(if (keep) Outcome.GPU else Outcome.SLOWER, gpuMs, cpuMs))
                }
            }
        } catch (t: Throwable) {
            Log.w("Captions", "GPU not usable", t)
            keep = false
            failed()
        } finally {
            cpu?.close()
            if (!keep) gpu?.close()
            prefs.edit().putBoolean(TRYING, false).commit()
        }
        return if (keep) gpu else null
    }

    private fun time(block: () -> Unit): Int = (1..3).minOf {
        val t0 = System.nanoTime(); block(); ((System.nanoTime() - t0) / 1_000_000).toInt()
    }

    private fun load() = Result(
        runCatching { Outcome.valueOf(prefs.getString(OUTCOME, null)!!) }.getOrDefault(Outcome.UNTESTED),
        prefs.getInt("gpuMs", 0), prefs.getInt("cpuMs", 0),
    )

    private fun save(r: Result) {
        prefs.edit().putString(OUTCOME, r.outcome.name).putInt("gpuMs", r.gpuMs).putInt("cpuMs", r.cpuMs).commit()
        result = r
    }

    companion object {
        private const val KEY = "key"
        private const val TRYING = "trying"
        private const val OUTCOME = "outcome"

        /** Within 5% on average; GPUs compute in 16 bits. False for NaN. */
        fun agree(a: FloatArray, b: FloatArray): Boolean {
            if (a.size != b.size || a.isEmpty()) return false
            var diff = 0.0; var size = 0.0
            for (i in a.indices) { diff += abs(a[i] - b[i]); size += abs(a[i]) }
            return diff <= size * 0.05
        }
    }
}
