package th.captions.bench

/**
 * A streaming speech recognizer. Audio is fed in fixed-size chunks of 16 kHz mono samples;
 * each call returns the full transcript so far.
 */
interface StreamingAsr : AutoCloseable {
    val name: String
    /** Number of new samples the model consumes per step. */
    val chunkSamples: Int
    fun reset()
    /** Feed exactly [chunkSamples] samples (the last chunk may be zero-padded by the caller). */
    fun accept(chunk: FloatArray): String
    /** Flush any look-ahead and return the final transcript. */
    fun finish(): String
}
