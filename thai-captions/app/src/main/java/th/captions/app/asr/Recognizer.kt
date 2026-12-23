package th.captions.app.asr

import java.io.File

/** Finalised text plus provisional text that may still change. */
data class Caption(val final: String, val partial: String)

/** [samples] without a word at [pos] in the final text, up to [behind] samples before the newest audio. */
data class Gap(val pos: Int, val samples: Long, val behind: Long)

/** A streaming recognizer fed with 16 kHz mono audio of any length. */
interface Recognizer : AutoCloseable {
    fun reset()
    fun accept(samples: FloatArray): Caption
    /** Samples since the last recognised word ended, or null if the model has no word times. */
    val silence: Long? get() = null
    /** Samples received that no text reflects yet, beyond the model's normal delay. */
    val undecoded: Long get() = 0
    /** Silences between words finalised by the last [accept], for models that finalise several words at once. */
    val gaps: List<Gap> get() = emptyList()
    /** If nobody has spoken for [min] samples, finalises all text and returns it; otherwise null. */
    fun confirmSilence(min: Long): Caption?
    /** Flush the tail and return the complete final text. */
    fun finish(): String
}

enum class ModelId(val dirName: String) {
    PAXA_INT8("paxa"), OPENTHAI_EDGE("openthai-edge"), VISAI("visai");

    /** Whether the GPU can take over any real work; see [Accelerator]. */
    val gpuCapable get() = this == OPENTHAI_EDGE

    fun create(modelsDir: File, threads: Int, accelerator: Accelerator? = null): Recognizer = when (this) {
        PAXA_INT8 -> PaxaAsr(File(modelsDir, dirName), "int8", threads)
        OPENTHAI_EDGE -> RedecodeAsr(File(modelsDir, dirName), "encoder.onnx", "decoder_joint.onnx", "tokenizer.model", threads, accelerator)
        VISAI -> VisaiAsr(File(modelsDir, dirName), threads)
    }
}
