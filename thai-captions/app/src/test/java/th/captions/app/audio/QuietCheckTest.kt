package th.captions.app.audio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietCheckTest {
    private fun sound(seconds: Double, level: Float) = FloatArray((seconds * 16000).toInt()) { if (it % 2 == 0) level else -level }

    @Test fun quietAfterSpeechIsAPause() {
        val q = QuietCheck(); q.add(sound(2.0, 0.3f)); q.add(sound(0.5, 0.003f))
        assertTrue(q.isPause(8000, 0))
    }

    @Test fun aLongSyllableIsNot() {
        val q = QuietCheck(); q.add(sound(2.5, 0.3f))
        assertFalse(q.isPause(8000, 0))
    }

    @Test fun afterASecondNoiseDoesNotMatter() {
        val q = QuietCheck(); q.add(sound(3.0, 0.3f))
        assertTrue(q.isPause(16000, 0))
    }

    @Test fun looksAtTheAudioThatWasRead() {
        val q = QuietCheck(); q.add(sound(2.0, 0.3f)); q.add(sound(0.4, 0.003f)); q.add(sound(0.4, 0.3f))
        assertFalse(q.isPause(6400, 0))
        assertTrue(q.isPause(6400, 6400))
    }

    @Test fun beforeAnotherWordTheQuietMayBeAnywhere() {
        val q = QuietCheck(); q.add(sound(2.0, 0.3f)); q.add(sound(0.3, 0.003f)); q.add(sound(0.2, 0.3f))
        assertFalse(q.isPause(8000, 0))
        assertTrue(q.isPause(8000, 0, over = true))
    }

    @Test fun nothingHeardYet() = assertFalse(QuietCheck().isPause(8000, 0))
}
