package th.captions.bench

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads a PCM16 WAV file and returns mono float samples in [-1, 1] at 16 kHz. */
object WavReader {
    fun read16kMono(file: File): FloatArray = read16kMono(file.readBytes(), file.name)

    fun read16kMono(bytes: ByteArray, name: String): FloatArray {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") { "Not a WAV file: $name" }
        var pos = 12
        var channels = 1
        var sampleRate = 16000
        var bits = 16
        var dataStart = -1
        var dataLen = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val len = bb.getInt(pos + 4)
            if (id == "fmt ") {
                val format = bb.getShort(pos + 8).toInt()
                require(format == 1) { "Only PCM WAV is supported (format=$format)" }
                channels = bb.getShort(pos + 10).toInt()
                sampleRate = bb.getInt(pos + 12)
                bits = bb.getShort(pos + 22).toInt()
            } else if (id == "data") {
                dataStart = pos + 8
                dataLen = minOf(len, bytes.size - dataStart)
                break
            }
            pos += 8 + len + (len and 1)
        }
        require(dataStart >= 0) { "No data chunk in $name" }
        require(bits == 16) { "Only 16-bit WAV is supported (bits=$bits)" }
        val frames = dataLen / (2 * channels)
        val mono = FloatArray(frames)
        for (i in 0 until frames) {
            var s = 0f
            for (c in 0 until channels) s += bb.getShort(dataStart + (i * channels + c) * 2) / 32768f
            mono[i] = s / channels
        }
        return if (sampleRate == 16000) mono else resampleLinear(mono, sampleRate, 16000)
    }

    private fun resampleLinear(x: FloatArray, from: Int, to: Int): FloatArray {
        val n = (x.size.toLong() * to / from).toInt()
        val out = FloatArray(n)
        val ratio = from.toDouble() / to
        for (i in 0 until n) {
            val t = i * ratio
            val i0 = t.toInt().coerceAtMost(x.size - 1)
            val i1 = (i0 + 1).coerceAtMost(x.size - 1)
            val f = (t - i0).toFloat()
            out[i] = x[i0] * (1 - f) + x[i1] * f
        }
        return out
    }
}
