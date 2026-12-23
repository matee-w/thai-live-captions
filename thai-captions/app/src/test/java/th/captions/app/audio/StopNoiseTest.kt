package th.captions.app.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class StopNoiseTest {
    private val piece = 1600 // 100 ms

    /** Feeds [sec] seconds during which the recogniser's text stays the same. */
    private fun StopNoise.hold(final: String, sec: Double, partial: String = "") =
        repeat(Math.round(sec * 10).toInt()) { onText(final, partial, piece) }
    private fun noise() = StopNoise(12800) // 0.8 s

    @Test fun silenceThenStop() {
        for (t in listOf("อะ", "อ", "ะ", "อา", "ตึก", " อะ ", "อ่ะ", "่ะ", "อ่", "อuh")) assertEquals("", noise().run { hold("", 5.0); clean(t) })
    }
    @Test fun stopRightAfterStart() = assertEquals("", noise().run { hold("", 0.3); clean("อะ") })
    @Test fun noiseShownDuringThePress() = assertEquals("", noise().run { hold("", 5.0); hold("", 0.3, "ตึก"); clean("ตึก") })
    @Test fun noiseFromTheStartTap() = assertEquals("", noise().run { hold("", 0.5); hold("อะ", 9.0); clean("อะ") })
    @Test fun wordsJustBeforeStopAreKept() {
        for (t in listOf("สวัสดี", "ครับ", "ไฟดับ", "OK")) assertEquals(t, noise().run { hold("", 2.0); clean(t) })
    }
    @Test fun shortWordSpokenEarlierIsKept() = assertEquals("มา", noise().run { hold("", 1.0); hold("มา", 2.0); clean("มา") })
    @Test fun shortWordStillProvisionalIsKept() = assertEquals("มา", noise().run { hold("", 1.0, "มา"); clean("มา") })
    @Test fun noiseAfterSpeechIsRemoved() = assertEquals("สวัสดี", noise().run { hold("สวัสดี", 3.0); clean("สวัสดีอะ") })
    @Test fun vowelsOfRealWordsAreKept() = assertEquals("สวัสดีอุ่น", noise().run { hold("สวัสดี", 3.0); clean("สวัสดีอุ่น") })
    @Test fun lastParticleIsKept() = assertEquals("สวัสดีค่ะ", noise().run { hold("สวัสดี", 3.0); clean("สวัสดีค่ะ") })
    @Test fun interjectionsAreNotBareVowels() {
        for (t in listOf("อ๋อ", "เออ", "อือ", "โอ้", "ไอ")) assertEquals(false, StopNoise.isBareVowel(t))
    }
}
