package th.captions.app.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class PauseFormatterTest {
    private val sr = 16000
    private fun formatter(space: Double = 1.0, line: Double = 3.0) = PauseFormatter((space * sr).toLong(), (line * sr).toLong())
    private fun PauseFormatter.silence(raw: String, sec: Double) {
        for (i in 1..Math.round(sec * 10).toInt()) onSilence(raw, i * 1600L)
    }
    private fun after(sec: Double, f: PauseFormatter = formatter()) = f.run { silence("กข", sec); format("กขคง") }

    @Test fun shortPauseAddsNothing() = assertEquals("กขคง", after(0.9))
    @Test fun oneSpace() = assertEquals("กข คง", after(1.0))
    @Test fun atMostTwoSpaces() = assertEquals("กข  คง", after(2.9))
    @Test fun oneNewLineReplacesSpaces() = assertEquals("กข\nคง", after(3.0))
    @Test fun atMostOneNewLine() = assertEquals("กข\nคง", after(29.0))
    @Test fun customTimes() {
        assertEquals("กขคง", after(1.9, formatter(2.0, 5.0)))
        assertEquals("กข คง", after(3.9, formatter(2.0, 5.0)))
        assertEquals("กข  คง", after(4.9, formatter(2.0, 5.0)))
        assertEquals("กข\nคง", after(5.0, formatter(2.0, 5.0)))
    }
    @Test fun spacesOff() { assertEquals("กขคง", after(2.9, formatter(0.0, 3.0))); assertEquals("กข\nคง", after(3.0, formatter(0.0, 3.0))) }
    @Test fun linesOff() = assertEquals("กข  คง", after(9.0, formatter(1.0, 0.0)))
    @Test fun bothOff() = assertEquals("กขคง", after(9.0, formatter(0.0, 0.0)))
    @Test fun lineSoonerThanSpace() = assertEquals("กข\nคง", after(9.0, formatter(3.0, 2.0)))
    @Test fun nothingBeforeFirstWord() = formatter().run { silence("", 9.0); assertEquals("กข", format("กข")) }
    @Test fun modelsOwnSpaceIsNotDoubled() = formatter().run { silence("กข", 1.5); assertEquals("กข คง", format("กข คง")) }
    @Test fun severalPauses() = formatter().run {
        silence("ก", 1.2); silence("กข", 6.0); silence("กขค", 2.5)
        assertEquals("ก ข\nค  ง", format("กขคง"))
    }
}
