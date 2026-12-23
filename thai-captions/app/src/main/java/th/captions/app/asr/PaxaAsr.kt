package th.captions.app.asr

import org.json.JSONObject
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Paxa PoopeyASR-50M streaming, ported from PyThaiNLP's `PaxaPoopeyStream`
 * (pythaiasr/paxa_poopeyasr.py, Apache-2.0). 640 ms chunks; text is final 0.64–1.28 s after the audio.
 *
 * Files in [dir]: front.fp32.onnx, pos.fp32.onnx, cut.fp32.onnx,
 * frame_encoder.<precision>.onnx, syllable_reader.<precision>.onnx, config.json
 */
class PaxaAsr(dir: File, precision: String, threads: Int) : Recognizer {

    private val front = Ort.session(File(dir, "front.fp32.onnx"), threads)
    private val pos = Ort.session(File(dir, "pos.fp32.onnx"), threads)
    private val cut = Ort.session(File(dir, "cut.fp32.onnx"), threads)
    private val fe = Ort.session(File(dir, "frame_encoder.$precision.onnx"), threads)
    private val reader = Ort.session(File(dir, "syllable_reader.$precision.onnx"), threads)

    private val cfg = JSONObject(File(dir, "config.json").readText())
    private val chars = cfg.getJSONArray("chars").let { a -> List(a.length()) { a.getString(it) } }
    private val df = cfg.getInt("df")
    private val lf = cfg.getInt("lf")
    private val up = cfg.getInt("up")
    private val upmax = cfg.getInt("upmax")
    private val ch = cfg.optInt("chunk_ms", 640) / 20

    val chunkSamples = ch * 2 * HOP

    private val window = FloatArray(NFFT) { (0.5 - 0.5 * Math.cos(2.0 * Math.PI * it / NFFT)).toFloat() }
    private val dft = Dsp.Dft(NFFT)
    private val fb = Dsp.melFilters(NFFT, NMEL, SR, 8000.0)

    // ---- stream state ----
    private val buf = FloatBuf()
    private val rows = ArrayList<FloatArray>()      // raw log10 mel rows, 100 fps
    private val peaks = ArrayList<Float>()          // loudest value of each row
    private var s = 0
    private val cache = ArrayList<FloatArray>()     // per 50 fps frame: [lf * df], layer-major
    private val cc = ArrayList<Int>()               // chunk index of each cache frame
    private val proj = ArrayList<FloatArray>()      // front output frames
    private val states = ArrayList<FloatArray>()    // finalized frame-encoder outputs
    private var v = BooleanArray(0)                 // syllable-end verdicts per frame
    private var done = false
    private val text = StringBuilder()
    private var prevTok = 0
    private var partial = ""

    override fun reset() {
        buf.clear(); rows.clear(); peaks.clear(); s = 0
        cache.clear(); cc.clear(); proj.clear(); states.clear()
        v = BooleanArray(0); done = false; text.setLength(0); prevTok = 0; partial = ""
    }

    /** Feed 16 kHz mono samples of any length. */
    override fun accept(samples: FloatArray): Caption {
        buf.add(samples)
        while (true) {
            val u1 = (s + 1) * ch
            if ((2 * u1 + 1) * HOP + 200 > buf.size || (2 * u1 + 2) * HOP > buf.size) break
            read(s, u1, null)
        }
        return Caption(text.toString(), partial)
    }

    override fun confirmSilence(min: Long): Caption? = if (partial.isEmpty()) Caption(text.toString(), "") else null

    /** Flush the tail and return the complete final text. */
    override fun finish(): String {
        done = true
        val n = buf.size / HOP
        val olen = if (n >= 2) (n - 1) / 2 + 1 else 0
        if (olen > 0) {
            val c = (olen - 1) / ch + 1
            while (s < c) read(s, min((s + 1) * ch, olen), if (s == c - 1) olen else null)
        }
        partial = ""
        return text.toString()
    }

    // ---- features ----

    /** Sample at index i of the reflect-padded signal, matching `_padded(end)`. */
    private fun padAt(i: Int): Float {
        val n = buf.size
        if (i < 200) { val j = 200 - i; return if (j < n) buf[j] else 0f }
        val t = i - 200
        if (!done) return if (t < n) buf[t] else 0f
        val p = ((n + SR - 1) / SR) * SR
        return when {
            t < n -> buf[t]
            t < p -> 0f
            else -> { val z = p - 2 - (t - p); if (z in 0 until n) buf[z] else 0f }
        }
    }

    private fun ensureRows(upto: Int) {
        val frame = FloatArray(NFFT); val pow = FloatArray(dft.bins); val mel = FloatArray(NMEL)
        while (rows.size < upto) {
            val m = rows.size
            for (j in 0 until NFFT) frame[j] = padAt(m * HOP + j) * window[j]
            dft.power(frame, pow)
            Dsp.applyMel(pow, fb, mel)
            val r = FloatArray(NMEL) { Math.log10(max(mel[it], 1e-10f).toDouble()).toFloat() }
            rows += r
            peaks += r.max()
        }
    }

    // ---- one streaming step (port of PaxaPoopeyStream._read) ----

    private fun read(s: Int, u1: Int, olen: Int?) {
        val last = olen != null
        val u0 = max(0, (s - 1) * ch)
        val n = buf.size / HOP
        val m0 = max(0, 2 * u0 - 4)
        val base = m0 / 2
        val upto = if (last) min(n, 2 * u1 + 2) else 2 * u1 + 2
        ensureRows(upto)
        val need = 2 * (u1 + 1) - m0
        // Upstream takes the loudest sound since the start. Here one bang or loud speaker must not hide
        // everyone quieter for the rest of the session, so only the last two seconds count.
        val peak = peaks.subList(max(0, upto - PEAK_ROWS), upto).max()
        val x = FloatArray(need * NMEL)
        for (r in 0 until need) {
            val idx = m0 + r
            if (idx >= upto) break
            val row = rows[idx]
            for (k in 0 until NMEL) x[r * NMEL + k] = (max(row[k], peak - 8f) + 4f) / 4f
        }

        // front -> proj frames u0..u1
        val (pOut, pShape) = Ort.run(front, mapOf(
            "mel" to Ort.f32(x, 1, need.toLong(), NMEL.toLong()),
            "olen" to Ort.scalarI64(olen?.toLong() ?: 1_000_000_000L),
            "base" to Ort.scalarI64(base.toLong()),
        ))[0]
        require(pShape[2].toInt() == df)
        while (proj.size > u0) proj.removeAt(proj.size - 1)
        for (f in (u0 - base) until (u1 - base)) proj += pOut.copyOfRange(f * df, (f + 1) * df)

        // pos with up to 30 frames of history
        val lo = max(0, u0 - 30)
        val pr = FloatArray((u1 - lo) * df)
        for (f in lo until u1) System.arraycopy(proj[f], 0, pr, (f - lo) * df, df)
        val (posOut, _) = Ort.run(pos, mapOf("proj" to Ort.f32(pr, 1, (u1 - lo).toLong(), df.toLong())))[0]
        val q = u1 - u0
        val hIn = posOut.copyOfRange((u0 - lo) * df, (u1 - lo) * df)

        // attention mask over [cache frames + current frames]
        val qc = IntArray(q) { (u0 + it) / ch }
        val p = cc.size
        val k = p + q
        val mask = FloatArray(q * k)
        for (i in 0 until q) for (j in 0 until k) {
            val kcj = if (j < p) cc[j] else qc[j - p]
            var ok = qc[i] - kcj <= BACK
            if (last && j >= p && u0 + (j - p) >= olen!!) ok = false
            mask[i * k + j] = if (ok) 0f else -1e9f
        }
        val past = FloatArray(lf * p * df)
        for (l in 0 until lf) for (pi in 0 until p) System.arraycopy(cache[pi], l * df, past, (l * p + pi) * df, df)

        val fin = qc.count { it < s }
        val feOut = Ort.run(fe, mapOf(
            "x" to Ort.f32(hIn, 1, q.toLong(), df.toLong()),
            "mask" to Ort.f32(mask, 1, 1, q.toLong(), k.toLong()),
            "past" to Ort.f32(past, lf.toLong(), 1, p.toLong(), df.toLong()),
        ))
        val hOut = feOut[0].first
        val li = feOut[1].first
        val hFrames = List(q) { hOut.copyOfRange(it * df, (it + 1) * df) }

        for (qi in 0 until fin) {
            val e = FloatArray(lf * df)
            for (l in 0 until lf) System.arraycopy(li, (l * q + qi) * df, e, l * df, df)
            cache += e; cc += qc[qi]
        }
        run {
            var w = 0
            for (r in cc.indices) if (cc[r] >= s - BACK) { cache[w] = cache[r]; cc[w] = cc[r]; w++ }
            while (cache.size > w) { cache.removeAt(cache.size - 1); cc.removeAt(cc.size - 1) }
        }
        for (qi in 0 until fin) states += hFrames[qi]

        // syllable-boundary verdicts
        val e = if (last) olen!! else u1
        val w0 = max(0, (s - 1) * ch - 1)
        val hh = ArrayList<FloatArray>()
        if (s > 0) for (g in w0 until states.size) hh += states[g]
        for (i in fin until fin + e - s * ch) hh += hFrames[i]
        val verd = verdicts(hh, 1, last)
        v = v.copyOf(w0).let { old -> BooleanArray(w0 + verd.size) { if (it < w0) old[it] else verd[it - w0] } }

        var ends = (0 until min(e, v.size)).filter { v[it] }
        if (last && ends.isEmpty()) ends = listOf(min(e, v.size) - 1)
        val m = if (last) ends.size else ends.count { it + 1 < e }
        val a = if (s >= 1) ends.count { it + 1 < (s - 1) * ch } else 0
        val z = if (last) m else if (s >= 1) ends.count { it + 1 < s * ch } else 0

        // Upstream reads only when z > a (new final syllables). We also read when there are
        // provisional syllables [z, m), so they can be shown in grey. Final output is unchanged.
        if (m > a) {
            val s0 = max(a - SLOTS, 0)
            val f0 = if (s0 > 0) ends[s0 - 1] + 1 else 0
            val f1 = if (last) e else ends[m - 1] + 1
            val t = f1 - f0
            val st = FloatArray(t * df)
            for (g in f0 until f1) {
                val fr = if (g < states.size) states[g] else hFrames[fin + g - states.size]
                System.arraycopy(fr, 0, st, (g - f0) * df, df)
            }
            val kk = m - s0
            val seg = IntArray(t) { i ->
                var j = 0
                while (j < kk && ends[s0 + j] - f0 < i) j++
                min(j, kk - 1)
            }
            val oh = FloatArray(t * kk)
            val nfr = IntArray(kk)
            for (i in 0 until t) { oh[i * kk + seg[i]] = 1f; nfr[seg[i]]++ }
            val pl = IntArray(kk) { min(up + 2 * (nfr[it] / 12), upmax) }
            val total = pl.sum()
            val slotIdx = LongArray(total); val repIdx = LongArray(total)
            var w = 0
            for (kIdx in 0 until kk) for (r in 0 until pl[kIdx]) { slotIdx[w] = kIdx.toLong(); repIdx[w] = r.toLong(); w++ }
            val (logits, lShape) = Ort.run(reader, mapOf(
                "h" to Ort.f32(st, 1, t.toLong(), df.toLong()),
                "oh" to Ort.f32(oh, t.toLong(), kk.toLong()),
                "slot_idx" to Ort.i64(slotIdx, total.toLong()),
                "rep_idx" to Ort.i64(repIdx, total.toLong()),
            ))[0]
            val nv = lShape[1].toInt()
            val best = IntArray(total) { r ->
                var b = 0; var bv = logits[r * nv]
                for (c in 1 until nv) if (logits[r * nv + c] > bv) { bv = logits[r * nv + c]; b = c }
                b
            }
            for (r in 0 until total) {
                val slot = slotIdx[r].toInt()
                if (slot < a - s0 || slot >= z - s0) continue
                if (best[r] != prevTok && best[r] > 1) text.append(chars[best[r]])
                prevTok = best[r]
            }
            val pb = StringBuilder(); var prev = prevTok
            for (r in 0 until total) {
                val slot = slotIdx[r].toInt()
                if (slot < z - s0) continue
                if (best[r] != prev && best[r] > 1) pb.append(chars[best[r]])
                prev = best[r]
            }
            partial = pb.toString()
        } else {
            partial = ""
        }
        this.s = s + 1
    }

    /** Boundary classifier over adjacent frame pairs (port of `_run_verdicts`). */
    private fun verdicts(hh: List<FloatArray>, head: Int, last: Boolean): BooleanArray {
        val n = hh.size
        if (n == 0) return BooleanArray(0)
        if (!last && n < 2) return BooleanArray(n)
        val pairs = if (last) n else n - 1
        val pair = FloatArray(pairs * 2 * df)
        for (i in 0 until pairs) {
            System.arraycopy(hh[i], 0, pair, i * 2 * df, df)
            if (i + 1 < n) System.arraycopy(hh[i + 1], 0, pair, i * 2 * df + df, df)
        }
        val (lg, _) = Ort.run(cut, mapOf("pair" to Ort.f32(pair, pairs.toLong(), (2 * df).toLong())))[0]
        val out = BooleanArray(n)
        for (i in 0 until pairs) out[i] = lg[i * 2 + head] > 0f
        return out
    }

    override fun close() { listOf(front, pos, cut, fe, reader).forEach { it.close() } }

    companion object {
        const val SR = 16000; const val NFFT = 400; const val HOP = 160; const val NMEL = 128
        const val BACK = 12; const val SLOTS = 8
        const val PEAK_ROWS = 200 // 2 s
    }
}
