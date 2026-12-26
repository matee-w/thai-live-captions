import Foundation

/// Everything that happens to recognised text between the recogniser and the screen, for one session:
/// pauses become spaces and new lines, the tap that stops captions is not shown as a stray "อะ",
/// silence is counted for auto-stop, and a resumed session carries on below its earlier text.
///
/// It is fed 100 ms pieces of 16 kHz audio and has no audio or UI code, so it can be tested on a Mac.
final class CaptionPipeline {
    struct Output: Equatable {
        /// Final text to show, including a resumed session's earlier text.
        var final: String
        var partial: String
        /// True once nothing new has been recognised for the auto-stop time.
        var silentTooLong: Bool
    }

    static let sampleRate = 16000

    private let engine: Recognizer
    private let resumedText: String?
    private let autoStopSamples: Int64
    private let pauses: PauseFormatter
    private let stopNoise: StopNoise
    private let quiet = QuietCheck()
    private let joint: String
    private var sinceChange: Int64 = 0
    private var lastText = ""
    private var pauseReached: Int64 = 0

    /// - Parameter pressWindow: samples covered by the long press that stops captions, plus a margin.
    init(recognizer: Recognizer, resumedText: String?, autoStopSec: Int, spaceAfterMs: Int, lineAfterMs: Int, pressWindow: Int64) {
        engine = recognizer
        self.resumedText = resumedText
        let sr = Int64(Self.sampleRate)
        autoStopSamples = Int64(autoStopSec) * sr
        pauses = PauseFormatter(spaceAfter: Int64(spaceAfterMs) * sr / 1000, lineAfter: Int64(lineAfterMs) * sr / 1000)
        stopNoise = StopNoise(pressWindow: pressWindow)
        // A resumed session goes on below its earlier text.
        joint = lineAfterMs > 0 ? "\n" : "  "
    }

    private func afterEarlier(_ text: String, _ partial: String = "") -> String {
        guard let earlier = resumedText else { return text }
        if text.isEmpty && partial.isEmpty { return earlier }
        return earlier + joint + text
    }

    /// What to show before any audio has been recognised.
    var initialText: String { resumedText ?? "" }

    func accept(_ piece: [Float]) throws -> Output {
        var cap = try engine.accept(piece)
        quiet.add(piece)
        let now = cap.final + cap.partial
        if now != lastText { lastText = now; sinceChange = 0; pauseReached = 0 } else { sinceChange += Int64(piece.count) }
        // Pauses between words that were finalised together.
        for g in engine.gaps where quiet.isPause(g.samples, behind: g.behind, over: true) {
            pauses.onSilence(String(String.UnicodeScalarView(cap.final.unicodeScalars.prefix(g.pos))), g.samples)
        }
        // Silence = no change in the recognised text, counted in audio time. Background noise in a
        // café is never quiet, so the text is a better signal than loudness. Word times are exact
        // where the model has them, and then the audio must be quiet too, or it may be a long syllable.
        let step = pauses.nextStep(pauseReached)
        let paused: Bool
        if let silence = engine.silence {
            paused = silence >= step && quiet.isPause(silence, behind: engine.undecoded)
        } else {
            paused = sinceChange >= step
        }
        if paused, let c = try engine.confirmSilence(step) {
            cap = c
            pauses.onSilence(c.final, step)
            pauseReached = step
        }
        stopNoise.onText(cap.final, cap.partial, piece.count)
        let noise = StopNoise.isBareVowel(cap.final + cap.partial)
        let shown = noise ? "" : pauses.format(cap.final)
        let partial = noise ? "" : (shown.endsWithWhitespace ? cap.partial.trimmedStart : cap.partial)
        return Output(final: afterEarlier(shown, partial), partial: partial,
                      silentTooLong: autoStopSamples > 0 && sinceChange - engine.undecoded >= autoStopSamples)
    }

    /// Flushes the recogniser and returns the session's complete text.
    func finish() throws -> String {
        afterEarlier(pauses.format(stopNoise.clean(try engine.finish())).trimmedEnd)
    }
}
