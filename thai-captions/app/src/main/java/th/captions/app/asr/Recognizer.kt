package th.captions.app.asr

import java.io.File

/** Finalised text plus provisional text that may still change. */
data class Caption(val final: String, val partial: String)

/** A streaming recognizer fed with 16 kHz mono audio of any length. */
interface Recognizer : AutoCloseable {
    fun reset()
    fun accept(samples: FloatArray): Caption
    /** Samples since the last recognised word ended, or null if the model has no word times. */
    val silence: Long? get() = null
    /** Samples received that no text reflects yet, beyond the model's normal delay. */
    val undecoded: Long get() = 0
    /** If nobody has spoken for [min] samples, finalises all text and returns it; otherwise null. */
    fun confirmSilence(min: Long): Caption?
    /** Flush the tail and return the complete final text. */
    fun finish(): String
}

enum class ModelId(val dirName: String) {
    PAXA_INT8("paxa"), OPENTHAI_EDGE("openthai-edge"), PRUKSA("pruksa");

    fun create(modelsDir: File, threads: Int): Recognizer = when (this) {
        PAXA_INT8 -> PaxaAsr(File(modelsDir, dirName), "int8", threads)
        OPENTHAI_EDGE -> RedecodeAsr(File(modelsDir, dirName), "encoder.onnx", "decoder_joint.onnx", "tokenizer.model", threads)
        PRUKSA -> RedecodeAsr(File(modelsDir, dirName), "encoder_int8.onnx", "decoder_joint_int8.onnx", "tokens.txt", threads)
    }
}
