package th.captions.app.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class PauseFormatterTest {
    private val sr = 16000
    private fun PauseFormatter.silence(raw: String, sec: Double) {
        var t = 0.1
        while (t <= sec + 1e-6) { onSilence(raw, (t * sr).toLong()); t += 0.1 }
    }
    private fun after(sec: Double) = PauseFormatter(sr).run { silence("กข", sec); format("กขคง") }

    @Test fun shortPauseAddsNothing() = assertEquals("กขคง", after(1.3))
    @Test fun oneSpace() = assertEquals("กข คง", after(2.0))
    @Test fun atMostTwoSpaces() = assertEquals("กข  คง", after(4.8))
    @Test fun oneNewLineReplacesSpaces() = assertEquals("กข\nคง", after(5.5))
    @Test fun atMostOneNewLine() = assertEquals("กข\nคง", after(29.0))
    @Test fun nothingBeforeFirstWord() = PauseFormatter(sr).run { silence("", 9.0); assertEquals("กข", format("กข")) }
    @Test fun modelsOwnSpaceIsNotDoubled() = PauseFormatter(sr).run { silence("กข", 2.0); assertEquals("กข คง", format("กข คง")) }
    @Test fun severalPauses() = PauseFormatter(sr).run {
        silence("ก", 2.0); silence("กข", 6.0); silence("กขค", 3.5)
        assertEquals("ก ข\nค  ง", format("กขคง"))
    }
}
