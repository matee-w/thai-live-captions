package th.captions.app.asr

import kotlin.math.*

object Dsp {
    private fun hz2mel(f: Double) = if (f >= 1000.0) 15.0 + ln(max(f, 1e-10) / 1000.0) / (ln(6.4) / 27.0) else 3.0 * f / 200.0
    private fun mel2hz(m: Double) = if (m >= 15.0) 1000.0 * exp((ln(6.4) / 27.0) * (m - 15.0)) else 200.0 * m / 3.0

    /** Slaney-scale, Slaney-normalised mel filterbank (librosa default). Returns [nBins][nMels]. */
    fun melFilters(nFft: Int, nMels: Int, sr: Int, fMax: Double): Array<FloatArray> {
        val nBins = nFft / 2 + 1
        val fft = DoubleArray(nBins) { it * (sr / 2.0) / (nBins - 1) }
        val lo = hz2mel(0.0); val hi = hz2mel(fMax)
        val pts = DoubleArray(nMels + 2) { mel2hz(lo + (hi - lo) * it / (nMels + 1)) }
        return Array(nBins) { b ->
            FloatArray(nMels) { m ->
                val down = -(pts[m] - fft[b]) / (pts[m + 1] - pts[m])
                val up = (pts[m + 2] - fft[b]) / (pts[m + 2] - pts[m + 1])
                (max(0.0, min(down, up)) * (2.0 / (pts[m + 2] - pts[m]))).toFloat()
            }
        }
    }

    /** Power spectrum of a real frame via a precomputed DFT (any length). */
    class Dft(private val n: Int) {
        val bins = n / 2 + 1
        private val cos = FloatArray(bins * n)
        private val sin = FloatArray(bins * n)
        init {
            for (k in 0 until bins) for (j in 0 until n) {
                val a = 2.0 * PI * ((k.toLong() * j) % n) / n
                cos[k * n + j] = kotlin.math.cos(a).toFloat(); sin[k * n + j] = kotlin.math.sin(a).toFloat()
            }
        }
        fun power(x: FloatArray, out: FloatArray) {
            for (k in 0 until bins) {
                var re = 0f; var im = 0f; val o = k * n
                for (j in 0 until n) { re += x[j] * cos[o + j]; im -= x[j] * sin[o + j] }
                out[k] = re * re + im * im
            }
        }
    }

    /** Power spectrum via radix-2 FFT (n must be a power of two). */
    class Fft(private val n: Int) {
        val bins = n / 2 + 1
        private val re = FloatArray(n); private val im = FloatArray(n)
        private val cosT = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
        private val sinT = FloatArray(n / 2) { sin(2 * PI * it / n).toFloat() }
        private val rev = IntArray(n).also { r -> val bitsN = Integer.numberOfTrailingZeros(n); for (i in 0 until n) r[i] = Integer.reverse(i) ushr (32 - bitsN) }
        fun power(x: FloatArray, out: FloatArray) {
            for (i in 0 until n) { re[rev[i]] = x[i]; im[rev[i]] = 0f }
            var size = 2
            while (size <= n) {
                val half = size / 2; val step = n / size
                var i = 0
                while (i < n) {
                    for (j in 0 until half) {
                        val c = cosT[j * step]; val s = sinT[j * step]
                        val tr = re[i + j + half] * c + im[i + j + half] * s
                        val ti = -re[i + j + half] * s + im[i + j + half] * c
                        re[i + j + half] = re[i + j] - tr; im[i + j + half] = im[i + j] - ti
                        re[i + j] += tr; im[i + j] += ti
                    }
                    i += size
                }
                size *= 2
            }
            for (k in 0 until bins) out[k] = re[k] * re[k] + im[k] * im[k]
        }
    }

    fun applyMel(power: FloatArray, fb: Array<FloatArray>, out: FloatArray) {
        java.util.Arrays.fill(out, 0f)
        for (b in power.indices) { val p = power[b]; if (p == 0f) continue; val row = fb[b]; for (m in out.indices) out[m] += p * row[m] }
    }
}

/** Growable float buffer. */
class FloatBuf(cap: Int = 16000 * 30) {
    var a = FloatArray(cap); private set
    var size = 0; private set
    fun add(x: FloatArray) {
        if (size + x.size > a.size) a = a.copyOf(maxOf(a.size * 2, size + x.size))
        System.arraycopy(x, 0, a, size, x.size); size += x.size
    }
    operator fun get(i: Int) = a[i]
    fun clear() { size = 0 }
    fun toArray() = a.copyOf(size)
}
