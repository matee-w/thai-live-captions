package th.captions.app.audio

/**
 * Turns silences into layout: one space after 1.5 s, a second after 3 s (never more than two),
 * and at 5 s a single new line in place of the spaces.
 *
 * It remembers where in the recogniser's own text each pause fell. That text only ever grows,
 * so the positions stay valid.
 */
class PauseFormatter(private val sampleRate: Int) {
    private class Break(val pos: Int, var sep: String)
    private val breaks = ArrayList<Break>()

    /** Record that nothing new has been recognised for [silentSamples] after [raw]. */
    fun onSilence(raw: String, silentSamples: Long) {
        if (raw.isBlank()) return
        val sep = when {
            silentSamples >= sampleRate * 5L -> "\n"
            silentSamples >= sampleRate * 3L -> "  "
            silentSamples >= sampleRate * 3L / 2 -> " "
            else -> return
        }
        val last = breaks.lastOrNull()
        if (last?.pos == raw.length) last.sep = sep else breaks += Break(raw.length, sep)
    }

    fun format(raw: String): String {
        if (breaks.isEmpty()) return raw
        val out = StringBuilder()
        var from = 0
        for (b in breaks) {
            val to = b.pos.coerceIn(from, raw.length)
            appendPart(out, raw.substring(from, to))
            while (out.isNotEmpty() && out.last().isWhitespace()) out.setLength(out.length - 1)
            out.append(b.sep)
            from = to
        }
        appendPart(out, raw.substring(from))
        return out.toString()
    }

    /** Drops a part's own leading space when a pause has already added one. */
    private fun appendPart(out: StringBuilder, part: String) {
        out.append(if (out.isNotEmpty() && out.last().isWhitespace()) part.trimStart() else part)
    }

    companion object {
        const val FIRST_PAUSE_SEC = 1.5
    }
}
