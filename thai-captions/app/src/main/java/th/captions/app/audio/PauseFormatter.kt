package th.captions.app.audio

/**
 * Turns silences into layout: one space after [spaceAfter], a second after twice that (never more
 * than two), and after [lineAfter] a single new line in place of the spaces. Both are in samples; 0 = off.
 *
 * It remembers where in the recogniser's own text each pause fell. That text only ever grows,
 * so the positions stay valid.
 */
class PauseFormatter(private val spaceAfter: Long, private val lineAfter: Long) {
    private class Break(val pos: Int, var sep: String)
    private val breaks = ArrayList<Break>()

    private val steps = listOf(spaceAfter, spaceAfter * 2, lineAfter).filter { it > 0 }.sorted()

    /** The next length of silence after [reached] that changes anything. */
    fun nextStep(reached: Long): Long = steps.firstOrNull { it > reached } ?: Long.MAX_VALUE

    /** Record that nothing new has been recognised for [silentSamples] after [raw]. */
    fun onSilence(raw: String, silentSamples: Long) {
        if (raw.isBlank()) return
        val sep = when {
            lineAfter > 0 && silentSamples >= lineAfter -> "\n"
            spaceAfter > 0 && silentSamples >= spaceAfter * 2 -> "  "
            spaceAfter > 0 && silentSamples >= spaceAfter -> " "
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
}
