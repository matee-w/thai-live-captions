package th.captions.app.audio

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Tells a real pause from a long syllable. The recognisers know when a word starts better than when it ends,
 * so half a second without a new word may still be speech. A short pause therefore has to hold [WINDOW] of quiet too.
 * After [SURE] without a word loudness no longer matters, so pauses are also found in noisy places.
 */
class QuietCheck {
    private val levels = ArrayDeque<Float>() // RMS of each 50 ms, newest last
    private val part = FloatArray(BLOCK)
    private var filled = 0

    fun add(samples: FloatArray) {
        for (x in samples) {
            part[filled++] = x
            if (filled == BLOCK) {
                var sum = 0f
                for (v in part) sum += v * v
                levels += sqrt(sum / BLOCK)
                if (levels.size > MEMORY) levels.removeFirst()
                filled = 0
            }
        }
    }

    /**
     * Whether [silence] samples without a word, ending [behind] samples ago, are a pause.
     * [over]: a word follows, so the quiet may be anywhere in between. Otherwise it must last until the end,
     * or the next word may have begun already.
     */
    fun isPause(silence: Long, behind: Long, over: Boolean = false): Boolean {
        if (silence >= SURE) return true
        if (levels.size < WARM_UP) return false // too early to know how loud speech is
        val limit = levels.max() * QUIET
        val end = levels.size - (behind / BLOCK).toInt()
        val start = max(0, end - if (over) (silence / BLOCK).toInt() else WINDOW)
        var run = 0
        for (i in start until min(end, levels.size)) {
            run = if (levels[i] < limit) run + 1 else 0
            if (run == WINDOW) return true
        }
        return false
    }

    private companion object {
        const val BLOCK = 800     // 50 ms
        const val WINDOW = 6      // 0.3 s, in blocks
        const val WARM_UP = 40    // 2 s
        const val MEMORY = 200    // 10 s
        const val SURE = 16000L   // 1 s
        const val QUIET = 0.07f   // -23 dB from the loudest speech lately
    }
}
