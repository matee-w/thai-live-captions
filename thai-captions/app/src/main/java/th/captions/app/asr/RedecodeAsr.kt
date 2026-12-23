package th.captions.app.asr

import ai.onnxruntime.OrtSession
import ai.onnxruntime.OrtException
import java.io.File
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * NeMo FastConformer transducers exported to ONNX without streaming caches: OpenThai 2.1 ASR Edge (TDT)
 * and Genius-Tree Pruksa v3.0 (RNNT). Both take 80 log-mel features and give one frame per 80 ms.
 *
 * Without caches this runs "re-decode" pseudo-streaming: the whole current segment (up to [maxSegSec])
 * is re-encoded and re-decoded every 1.04 s, or less often when the device is too slow for that.
 * When the segment hits the cap, or speech pauses, its text is committed and a new segment starts.
 *
 * Files in [dir]: [encoder], [decoder], [vocab] (a SentencePiece .model, or .txt lines of "piece id")
 */
class RedecodeAsr(
    dir: File, encoder: String, decoder: String, vocab: String, private val threads: Int,
    private val accelerator: Accelerator? = null, private val maxSegSec: Double = 8.0,
) : Recognizer {
    private val chunkSamples = 16640 // 1.04 s

    private val encFile = File(dir, encoder)
    private val dec = Ort.session(File(dir, decoder), threads)
    private val pieces = File(dir, vocab).let { f ->
        if (f.extension == "txt") f.readLines().filter { it.isNotBlank() }.map { it.substringBeforeLast(' ') }.filter { it != "<blk>" }
        else SentencePiece.load(f)
    }
    private val blank = pieces.size
    private val stateShape1 = Ort.inputShape(dec, "input_states_1")
    private val stateShape2 = Ort.inputShape(dec, "input_states_2")

    private val fft = Dsp.Fft(NFFT)
    private val fb = Dsp.melFilters(NFFT, NMEL, 16000, 8000.0)
    private val window = FloatArray(NFFT).also { w ->
        val off = (NFFT - WIN) / 2
        for (i in 0 until WIN) w[off + i] = (0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / (WIN - 1))).toFloat()
    }

    private var onGpu = false
    private var enc: OrtSession

    init {
        val gpu = accelerator?.open(encFile, threads, GPU_DIMS) { session, sec, fixed ->
            val r = java.util.Random(1)
            val e = encode(session, FloatArray(sec * 16000) { (r.nextGaussian() * 0.05).toFloat() }, fixed)
            FloatArray(e.d * e.valid) { e.data[it / e.valid * e.stride + it % e.valid] }
        }
        onGpu = gpu != null
        enc = gpu ?: Ort.session(encFile, threads)
    }

    private val seg = FloatBuf()
    private val committed = StringBuilder()
    private var pending = 0
    private var hyp = ""
    private var total = 0L      // samples received
    private var wordEnd = 0L    // where the last recognised word ended, on the same scale
    private var interval = chunkSamples // new audio to wait for before decoding again
    private var speechPeak = 0f // loudest moment of the last segment that had words

    override fun reset() { seg.clear(); committed.setLength(0); pending = 0; hyp = ""; total = 0; wordEnd = 0; interval = chunkSamples; speechPeak = 0f }

    /** Re-decodes the segment every [interval] of new audio; the segment's text is shown as provisional until committed. */
    override fun accept(samples: FloatArray): Caption {
        seg.add(samples); pending += samples.size; total += samples.size
        if (pending >= interval) {
            decode()
            if (seg.size >= maxSegSec * 16000) { commit(hyp); hyp = "" }
        }
        return Caption(committed.toString(), joint(hyp) + hyp)
    }

    /** Counts audio not decoded yet as silence only if checking it is quick. */
    override val silence: Long? get() = if (wordEnd == 0L) null else total - wordEnd - (if (interval > chunkSamples) pending else 0)

    override val undecoded: Long get() = pending.toLong()

    /** Reads any audio not decoded yet, so a word that has just started isn't mistaken for silence. */
    override fun confirmSilence(min: Long): Caption? {
        if (pending > 0) decode()
        if (total - wordEnd < min) return null
        if (hyp.isNotEmpty()) {
            val audio = seg.toArray()
            commit(hyp); hyp = ""
            // Keep a little audio so the start of the next word isn't clipped.
            seg.add(audio.copyOfRange(max(0, audio.size - PAUSE_TAIL), audio.size))
        }
        return Caption(committed.toString(), "")
    }

    override fun finish(): String {
        if (pending > 0) decode()
        commit(hyp); hyp = ""
        return committed.toString().trim()
    }

    private fun decode() {
        val audio = seg.toArray()
        pending = 0
        // Right after a pause the segment is only room noise, which the model may hear as "อะ" or "อืม".
        if (audio.size < QUIET_MAX && peak(audio) < speechPeak * QUIET) { hyp = ""; return }
        val t0 = System.nanoTime()
        hyp = transcribe(audio)
        // Leave a third of the time free, so a slow device shows text less often instead of falling behind.
        val took = (System.nanoTime() - t0) * 16 / 1_000_000 // samples of audio that passed meanwhile
        interval = (took * 3 / 2).coerceIn(chunkSamples.toLong(), (maxSegSec * 16000).toLong()).toInt()
    }

    /** RMS of the loudest 50 ms. */
    private fun peak(x: FloatArray): Float {
        var best = 0f
        var i = 0
        while (i < x.size) {
            val to = min(i + 800, x.size)
            var sum = 0f
            for (k in i until to) sum += x[k] * x[k]
            best = max(best, sqrt(sum / 800))
            i = to
        }
        return best
    }

    private fun commit(hyp: String) {
        if (hyp.isNotBlank()) {
            committed.append(joint(hyp)).append(hyp.trim())
            speechPeak = peak(seg.toArray())
        }
        seg.clear()
    }

    /** Segments are cut by length, not meaning, so Thai joins directly; only Latin words need a space. */
    private fun joint(next: String): String {
        fun latin(c: Char?) = c != null && c.code < 128 && c.isLetterOrDigit()
        return if (latin(committed.lastOrNull()) && latin(next.firstOrNull())) " " else ""
    }

    /** NeMo FilterbankFeatures: preemph 0.97, n_fft 512, win 400 (symmetric Hann), hop 160, 80 Slaney mels, ln(x+2^-24), per-feature norm. */
    private fun features(audio: FloatArray): Pair<FloatArray, Int> {
        val n = audio.size
        val x = FloatArray(n) { if (it == 0) audio[0] else audio[it] - 0.97f * audio[it - 1] }
        val pad = NFFT / 2
        fun at(i: Int): Float {
            var j = i - pad
            if (j < 0) j = -j
            if (j >= n) j = 2 * (n - 1) - j
            return if (j in 0 until n) x[j] else 0f
        }
        val t = n / HOP + 1
        val out = FloatArray(NMEL * t) // [80, T]
        val frame = FloatArray(NFFT); val pow = FloatArray(fft.bins); val mel = FloatArray(NMEL)
        for (f in 0 until t) {
            for (j in 0 until NFFT) frame[j] = at(f * HOP + j) * window[j]
            fft.power(frame, pow)
            Dsp.applyMel(pow, fb, mel)
            for (m in 0 until NMEL) out[m * t + f] = ln(mel[m] + GUARD)
        }
        for (m in 0 until NMEL) {
            var mean = 0.0
            for (f in 0 until t) mean += out[m * t + f]
            mean /= t
            var v = 0.0
            for (f in 0 until t) { val d = out[m * t + f] - mean; v += d * d }
            val std = sqrt(v / max(1, t - 1)) + 1e-5
            for (f in 0 until t) out[m * t + f] = ((out[m * t + f] - mean) / std).toFloat()
        }
        return out to t
    }

    /** [d] channels of [stride] frames each, of which the first [valid] are speech and the rest padding. */
    private class Encoded(val data: FloatArray, val d: Int, val stride: Int, val valid: Int)

    /** [fixed]: pad with silence to the one size the GPU session takes. */
    private fun encode(session: OrtSession, audio: FloatArray, fixed: Boolean): Encoded {
        var (feat, t) = features(audio)
        val width = if (fixed) GPU_FRAMES else t
        if (t > width) throw OrtException("Segment of $t frames is too long for the GPU")
        if (width > t) {
            val short = feat
            feat = FloatArray(NMEL * width)
            for (m in 0 until NMEL) short.copyInto(feat, m * width, m * t, (m + 1) * t)
        }
        val out = Ort.run(session, mapOf(
            "audio_signal" to Ort.f32(feat, 1, NMEL.toLong(), width.toLong()),
            "length" to Ort.i64(longArrayOf(t.toLong()), 1),
        ))
        val (data, shape) = out[0]
        val stride = shape[2].toInt()
        return Encoded(data, shape[1].toInt(), stride, out.getOrNull(1)?.first?.firstOrNull()?.toInt()?.coerceAtMost(stride) ?: stride)
    }

    private fun transcribe(audio: FloatArray): String {
        if (audio.size < HOP * 2) return ""
        val encOut = try {
            encode(enc, audio, onGpu)
        } catch (e: OrtException) {
            if (!onGpu) throw e
            // The GPU gave up in the middle of a conversation: carry on with the CPU.
            accelerator?.failed()
            onGpu = false
            enc.close()
            enc = Ort.session(encFile, threads)
            encode(enc, audio, false)
        }
        return decodeTransducer(encOut.data, encOut.d, encOut.stride, encOut.valid)
    }

    /** Greedy decoding. TDT predicts how many frames to jump after the token scores; RNNT has no such scores. */
    private fun decodeTransducer(e: FloatArray, d: Int, tt: Int, valid: Int): String {
        var s1 = FloatArray(stateShape1.fold(1L) { a, b -> a * b }.toInt())
        var s2 = FloatArray(stateShape2.fold(1L) { a, b -> a * b }.toInt())
        var lastTok = blank
        val toks = ArrayList<Int>()
        val frame = FloatArray(d)
        var t = 0
        while (t < valid) {
            for (c in 0 until d) frame[c] = e[c * tt + t]
            var symbols = 0
            while (true) {
                val out = Ort.run(dec, mapOf(
                    "encoder_outputs" to Ort.f32(frame.copyOf(), 1, d.toLong(), 1),
                    "targets" to Ort.i32(intArrayOf(lastTok), 1, 1),
                    "target_length" to Ort.i32(intArrayOf(1), 1),
                    "input_states_1" to Ort.f32(s1.copyOf(), *stateShape1),
                    "input_states_2" to Ort.f32(s2.copyOf(), *stateShape2),
                ))
                val logits = out[0].first
                var tok = 0; var bv = logits[0]
                for (i in 1..blank) if (logits[i] > bv) { bv = logits[i]; tok = i }
                var dur = 0 // the scores are for jumps of 0, 1, 2… frames
                for (i in 1 until logits.size - blank - 1) if (logits[blank + 1 + i] > logits[blank + 1 + dur]) dur = i
                if (tok == blank) { t += max(dur, 1); break }
                toks += tok; lastTok = tok
                wordEnd = max(wordEnd, min(total, total - seg.size + (t + 2L) * FRAME))
                s1 = out[2].first; s2 = out[3].first
                symbols++
                if (dur > 0) { t += dur; break }
                if (symbols >= 10) { t += 1; break }
            }
        }
        return toks.joinToString("") { if (it < pieces.size) pieces[it] else "" }.replace('\u2581', ' ').trim()
    }

    override fun close() { enc.close(); dec.close() }

    companion object {
        const val PAUSE_TAIL = 4800 // 0.3 s
        const val QUIET = 0.02f     // -34 dB
        const val QUIET_MAX = 48000 // 3 s; anything longer is always decoded
        /** Room for the longest segment: 8 s, plus up to 1.04 s and one buffer until it is next decoded. */
        const val GPU_FRAMES = 928
        /** The open input sizes of the OpenThai encoder, as its file names them. */
        val GPU_DIMS = mapOf("audio_signal_dynamic_axes_1" to 1L, "audio_signal_dynamic_axes_2" to GPU_FRAMES.toLong(), "length_dynamic_axes_1" to 1L)
        const val FRAME = 1280      // one encoder frame: 80 ms
        const val NFFT = 512; const val WIN = 400; const val HOP = 160; const val NMEL = 80
        private val GUARD = Math.pow(2.0, -24.0).toFloat()
    }
}

/** Minimal reader for a SentencePiece .model (protobuf): returns the piece strings in id order. */
object SentencePiece {
    fun load(file: File): List<String> {
        val b = file.readBytes()
        val out = ArrayList<String>()
        var p = 0
        fun varint(): Long { var r = 0L; var sh = 0; while (true) { val x = b[p++].toInt(); r = r or ((x and 0x7f).toLong() shl sh); if (x and 0x80 == 0) return r; sh += 7 } }
        while (p < b.size) {
            val key = varint().toInt(); val field = key ushr 3; val wire = key and 7
            when (wire) {
                0 -> varint()
                1 -> p += 8
                5 -> p += 4
                2 -> {
                    val len = varint().toInt(); val end = p + len
                    if (field == 1) {
                        var piece = ""
                        while (p < end) {
                            val k2 = varint().toInt(); val f2 = k2 ushr 3; val w2 = k2 and 7
                            when (w2) {
                                0 -> varint(); 1 -> p += 8; 5 -> p += 4
                                2 -> { val l2 = varint().toInt(); if (f2 == 1) piece = String(b, p, l2, Charsets.UTF_8); p += l2 }
                                else -> error("bad wire type $w2")
                            }
                        }
                        out += piece
                    }
                    p = end
                }
                else -> error("bad wire type $wire")
            }
        }
        return out
    }
}
