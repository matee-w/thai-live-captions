package th.captions.app.audio

/**
 * Removes the stray "อะ", "อ" or "ะ" that a finger on the screen leaves in the captions.
 *
 * The press that stops a session is itself picked up by the mic, and the recogniser always reads at
 * least one syllable from the audio it is flushed with, even when that audio is silence.
 * So text that first appears in the last [pressWindow] samples is checked before it is kept.
 */
class StopNoise(private val pressWindow: Long) {
    private class Mark(val at: Long, val final: String, val settled: Boolean)

    /** What was recognised over time: the newest mark older than the window, and everything after it. */
    private val marks = ArrayDeque(listOf(Mark(0, "", true)))
    private var total = 0L

    /** Record the recogniser's text after another [samples] of audio. */
    fun onText(final: String, partial: String, samples: Int) {
        total += samples
        marks += Mark(total, final, partial.isBlank())
        while (marks.size > 1 && marks[1].at <= total - pressWindow) marks.removeFirst()
    }

    /** The session's full text without noise from the press that ended it. */
    fun clean(text: String): String {
        if (isBareVowel(text)) return ""
        val before = marks.first()
        if (!before.settled || !text.startsWith(before.final)) return text
        val tail = text.substring(before.final.length)
        val noise = if (before.final.isBlank()) isFragment(tail) else TRAILING.matches(tail.trim())
        return if (noise) before.final else text
    }

    companion object {
        // What the models write for a tap or for silence: อ, ่ and a vowel (ะ to ู), in any part, or "uh".
        private val BARE = Regex("อ?(uh|่?[ะ-ู]?่?)")
        private val TRAILING = Regex("อ(uh|่?[ะ-ู]?่?)|่?ะ")

        /** Nothing but a lone อ and/or one vowel, perhaps with ่. Real interjections (อ๋อ, เออ, อือ) don't match. */
        fun isBareVowel(text: String) = BARE.matches(text.trim())

        /** At most one short syllable, the most a tap can sound like: อะ, ปะ, ตึก. */
        private fun isFragment(text: String): Boolean {
            val t = text.trim()
            return t.length <= 4 && t.count { it in 'ก'..'ฮ' && it != 'อ' } <= 2 && t.none { it.code < 128 && it.isLetterOrDigit() }
        }
    }
}
