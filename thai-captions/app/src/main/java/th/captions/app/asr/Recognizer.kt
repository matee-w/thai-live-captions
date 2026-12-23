package th.captions.app.asr

import java.io.File

/** Finalised text plus provisional text that may still change. */
data class Caption(val final: String, val partial: String)

/** A streaming recognizer fed with 16 kHz mono audio of any length. */
interface Recognizer : AutoCloseable {
    fun reset()
    fun accept(samples: FloatArray): Caption
    /** The speaker has paused: finalise provisional text early if this model would otherwise hold on to it. */
    fun onPause() {}
    /** Flush the tail and return the complete final text. */
    fun finish(): String
}

enum class ModelId(val dirName: String) {
    PAXA_INT8("paxa"), TYPHOON_INT8("typhoon");

    fun create(modelsDir: File, threads: Int): Recognizer = when (this) {
        PAXA_INT8 -> PaxaAsr(File(modelsDir, dirName), "int8", threads)
        TYPHOON_INT8 -> TyphoonAsr(File(modelsDir, dirName), "int8", threads)
    }
}
