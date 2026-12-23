package th.captions.app.asr

import ai.onnxruntime.OnnxTensor
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * VISAI OpenSpeech Streaming, "Flash" setup: a chunked FastConformer with a CTC head, ported from `CtcStream` and
 * `MelStream` in visai-ai/visai-openspeech-inference-server (Apache-2.0). It reads 1.12 s at a time and carries its
 * left context along, so nothing is encoded twice and text never changes once it is shown.
 *
 * Files in [dir]: frontend.fp32.onnx, encoder_chunk_c14.int8.onnx, tokenizer.model.
 * The int4 encoder is smaller, but ONNX Runtime has fast code for it only on chips with dot product instructions,
 * which the Snapdragon 835 lacks.
 */
class VisaiAsr(dir: File, threads: Int) : Recognizer {
    private val front = Ort.session(File(dir, "frontend.fp32.onnx"), 1)
    private val enc = Ort.session(File(dir, "encoder_chunk_c14.int8.onnx"), threads)
    private val pieces = SentencePiece.load(File(dir, "tokenizer.model"))
    private val stateNames = enc.inputNames - setOf("mel", "n_valid", "pos")

    // ---- audio to log-mel frames: frame k is centred on sample 160 k ----
    private var buf = FloatArray(0) // samples from bufStart on
    private var bufStart = 0L
    private var total = 0L          // samples received
    private var melFrames = 0L      // frames computed
    private val mel = FloatBuf(MEL_CHUNK * NMEL * 2) // frames not encoded yet

    // ---- encoder ----
    private var state: Map<String, OnnxTensor> = emptyMap() // empty: silence before the start
    private var stateOwner: AutoCloseable? = null
    private var pos = 0             // encoder frames since the state was last cleared
    private var frames = 0L         // encoder frames since the session began
    private var lastId = BLANK
    private var wordEnd = 0L        // encoder frame after the last recognised token
    private val text = StringBuilder()
    private val bytes = ByteArrayOutputStream() // start of a character whose last bytes are still to come

    override fun reset() {
        buf = FloatArray(0); bufStart = 0; total = 0; melFrames = 0; mel.clear()
        clearState(); frames = 0; lastId = BLANK; wordEnd = 0; text.setLength(0); bytes.reset()
    }

    override fun accept(samples: FloatArray): Caption {
        buf += samples; total += samples.size
        val ready = if (total >= HALF) (total - HALF) / HOP + 1 else 0
        if (ready > melFrames) computeMel(ready, last = false)
        while (mel.size >= MEL_CHUNK * NMEL) encode(MEL_CHUNK)
        // Positions lose precision after 12 minutes. A pause is a good moment to start afresh.
        if (pos > RESTART_AT && frames - wordEnd >= RESTART_PAUSE) clearState()
        return Caption(text.toString(), "")
    }

    /** Only audio that has been read counts, so a word on its way isn't taken for silence. */
    override val silence: Long? get() = if (wordEnd == 0L) null else (frames - wordEnd) * FRAME

    override val undecoded: Long get() = max(0, total - frames * FRAME)

    override fun confirmSilence(min: Long): Caption? =
        if ((silence ?: 0) >= min) Caption(text.toString(), "") else null

    override fun finish(): String {
        if (total > 0) {
            val all = total / HOP + 1
            if (all > melFrames) computeMel(all, last = true)
        }
        while (mel.size > 0) encode(min(MEL_CHUNK, mel.size / NMEL))
        return text.toString()
    }

    /** Computes frames up to [until], starting two frames early because the graph pads its input with silence. */
    private fun computeMel(until: Long, last: Boolean) {
        val from = max(0, melFrames - 2) * HOP
        val end = if (last) buf.size else ((until - 1) * HOP + HALF - bufStart).toInt()
        val seg = buf.copyOfRange((from - bufStart).toInt(), end)
        val out = Ort.run(front, mapOf(
            "audio" to Ort.f32(seg, 1, seg.size.toLong()),
            "audio_lens" to Ort.i64(longArrayOf(seg.size.toLong()), 1),
        ))[0].first
        val skip = (melFrames - from / HOP).toInt()
        mel.add(out.copyOfRange(skip * NMEL, (skip + (until - melFrames).toInt()) * NMEL))
        melFrames = until
        val keep = max(0, until - 2) * HOP
        buf = buf.copyOfRange(min((keep - bufStart).toInt(), buf.size), buf.size)
        bufStart = keep
    }

    /** Encodes the next [n] mel frames; fewer than a full chunk only at the end of a session. */
    private fun encode(n: Int) {
        if (pos + CHUNK > MAX_POS) clearState()
        val all = mel.toArray()
        val chunk = all.copyOf(n * NMEL).copyOf(MEL_CHUNK * NMEL)
        mel.clear(); mel.add(all.copyOfRange(n * NMEL, all.size))

        if (state.isEmpty()) state = zeroState()
        val inputs = mapOf(
            "mel" to Ort.f32(chunk, 1, MEL_CHUNK.toLong(), NMEL.toLong()),
            "n_valid" to Ort.scalarI64(n.toLong()),
            "pos" to Ort.scalarI64(pos.toLong()),
        )
        // The new state (8 MB) is handed to the next run as it is, without a copy.
        val res = try { enc.run(inputs + state) } finally { inputs.values.forEach { it.close() } }
        releaseState()
        stateOwner = res
        state = stateNames.associateWith { res.get("new_$it").get() as OnnxTensor }

        val count = (res.get("n_out").get() as OnnxTensor).longBuffer.get(0).toInt()
        val ids = (res.get("ctc_ids").get() as OnnxTensor).longBuffer
        for (i in 0 until count) {
            val id = ids.get(i).toInt()
            if (id != BLANK) {
                wordEnd = frames + i + 1
                if (id != lastId) write(id)
            }
            lastId = id
        }
        pos += count; frames += count
    }

    /** Characters missing from the vocabulary come as single UTF-8 bytes, ids 256 to 511. */
    private fun write(id: Int) {
        if (id < 256 || id in 512 until FIRST_TEXT || id >= pieces.size) return
        if (id < 512) {
            bytes.write(id - 256)
            val b = bytes.toByteArray()
            val lead = b[0].toInt() and 0xff
            val need = when { lead >= 0xf0 -> 4; lead >= 0xe0 -> 3; lead >= 0xc0 -> 2; else -> 1 }
            if (b.size < need) return
            val s = String(b, Charsets.UTF_8)
            bytes.reset()
            if ('\uFFFD' !in s) text.append(s)
        } else {
            bytes.reset()
            val s = pieces[id].replace('\u2581', ' ')
            text.append(if (text.isEmpty()) s.trimStart() else s)
        }
    }

    private fun zeroState() = stateNames.associateWith { name ->
        val shape = Ort.inputShape(enc, name)
        val size = shape.fold(1L) { a, b -> a * b }.toInt()
        if (name == "kv_len") Ort.scalarI64(0) else Ort.f32(FloatArray(size), *shape)
    }

    private fun releaseState() {
        // Tensors that came out of a run belong to its result.
        val owner = stateOwner
        if (owner != null) owner.close() else state.values.forEach { it.close() }
        stateOwner = null; state = emptyMap()
    }

    private fun clearState() { releaseState(); pos = 0; lastId = BLANK }

    override fun close() { releaseState(); front.close(); enc.close() }

    private companion object {
        const val BLANK = 0
        const val FIRST_TEXT = 888
        const val NMEL = 80
        const val HOP = 160
        const val HALF = 256          // half an analysis window
        const val CHUNK = 14          // encoder frames
        const val MEL_CHUNK = 8 * CHUNK
        const val FRAME = 1280        // samples in one encoder frame: 80 ms
        const val MAX_POS = 9000      // 12 min
        const val RESTART_AT = 3750   // 5 min
        const val RESTART_PAUSE = 13  // 1 s
    }
}
