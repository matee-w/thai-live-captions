import Foundation
import Testing
@testable import CaptionsCore

// Ported from the Android unit tests (PauseFormatterTest, StopNoiseTest, HistoryTest).

@Suite struct PauseFormatterTests {
    let sr = 16000.0
    func formatter(_ space: Double = 1.0, _ line: Double = 3.0) -> PauseFormatter {
        PauseFormatter(spaceAfter: Int64(space * sr), lineAfter: Int64(line * sr))
    }
    func silence(_ f: PauseFormatter, _ raw: String, _ sec: Double) {
        for i in 1...Int((sec * 10).rounded()) { f.onSilence(raw, Int64(i) * 1600) }
    }
    func after(_ sec: Double, _ f: PauseFormatter? = nil) -> String {
        let f = f ?? formatter()
        silence(f, "กข", sec)
        return f.format("กขคง")
    }

    @Test func shortPauseAddsNothing() { #expect(after(0.9) == "กขคง") }
    @Test func oneSpace() { #expect(after(1.0) == "กข คง") }
    @Test func atMostTwoSpaces() { #expect(after(2.9) == "กข  คง") }
    @Test func oneNewLineReplacesSpaces() { #expect(after(3.0) == "กข\nคง") }
    @Test func atMostOneNewLine() { #expect(after(29.0) == "กข\nคง") }
    @Test func customTimes() {
        #expect(after(1.9, formatter(2.0, 5.0)) == "กขคง")
        #expect(after(3.9, formatter(2.0, 5.0)) == "กข คง")
        #expect(after(4.9, formatter(2.0, 5.0)) == "กข  คง")
        #expect(after(5.0, formatter(2.0, 5.0)) == "กข\nคง")
    }
    @Test func spacesOff() {
        #expect(after(2.9, formatter(0, 3)) == "กขคง")
        #expect(after(3.0, formatter(0, 3)) == "กข\nคง")
    }
    @Test func linesOff() { #expect(after(9.0, formatter(1, 0)) == "กข  คง") }
    @Test func bothOff() { #expect(after(9.0, formatter(0, 0)) == "กขคง") }
    @Test func lineSoonerThanSpace() { #expect(after(9.0, formatter(3, 2)) == "กข\nคง") }
    @Test func nothingBeforeFirstWord() {
        let f = formatter(); silence(f, "", 9.0)
        #expect(f.format("กข") == "กข")
    }
    @Test func modelsOwnSpaceIsNotDoubled() {
        let f = formatter(); silence(f, "กข", 1.5)
        #expect(f.format("กข คง") == "กข คง")
    }
    @Test func severalPauses() {
        let f = formatter()
        silence(f, "ก", 1.2); silence(f, "กข", 6.0); silence(f, "กขค", 2.5)
        #expect(f.format("กขคง") == "ก ข\nค  ง")
    }
    /// Positions are counted in scalars, so a vowel joining the consonant before it doesn't move a pause.
    @Test func pauseBeforeCombiningMark() {
        let f = formatter(); silence(f, "สวัสดี", 1.0)
        #expect(f.format("สวัสดีครับ") == "สวัสดี ครับ")
    }
}

@Suite struct StopNoiseTests {
    let piece = 1600 // 100 ms
    func noise() -> StopNoise { StopNoise(pressWindow: 12800) } // 0.8 s
    /// Feeds `sec` seconds during which the recogniser's text stays the same.
    func hold(_ n: StopNoise, _ final: String, _ sec: Double, _ partial: String = "") {
        for _ in 0..<Int((sec * 10).rounded()) { n.onText(final, partial, piece) }
    }

    @Test func silenceThenStop() {
        for t in ["อะ", "อ", "ะ", "อา", "ตึก", " อะ ", "อ่ะ", "่ะ", "อ่", "อuh"] {
            let n = noise(); hold(n, "", 5.0)
            #expect(n.clean(t) == "", "\(t)")
        }
    }
    @Test func stopRightAfterStart() { let n = noise(); hold(n, "", 0.3); #expect(n.clean("อะ") == "") }
    @Test func noiseShownDuringThePress() {
        let n = noise(); hold(n, "", 5.0); hold(n, "", 0.3, "ตึก")
        #expect(n.clean("ตึก") == "")
    }
    @Test func noiseFromTheStartTap() { let n = noise(); hold(n, "", 0.5); hold(n, "อะ", 9.0); #expect(n.clean("อะ") == "") }
    @Test func wordsJustBeforeStopAreKept() {
        for t in ["สวัสดี", "ครับ", "ไฟดับ", "OK"] {
            let n = noise(); hold(n, "", 2.0)
            #expect(n.clean(t) == t)
        }
    }
    @Test func shortWordSpokenEarlierIsKept() { let n = noise(); hold(n, "", 1.0); hold(n, "มา", 2.0); #expect(n.clean("มา") == "มา") }
    @Test func shortWordStillProvisionalIsKept() { let n = noise(); hold(n, "", 1.0, "มา"); #expect(n.clean("มา") == "มา") }
    @Test func noiseAfterSpeechIsRemoved() { let n = noise(); hold(n, "สวัสดี", 3.0); #expect(n.clean("สวัสดีอะ") == "สวัสดี") }
    @Test func vowelsOfRealWordsAreKept() { let n = noise(); hold(n, "สวัสดี", 3.0); #expect(n.clean("สวัสดีอุ่น") == "สวัสดีอุ่น") }
    @Test func lastParticleIsKept() { let n = noise(); hold(n, "สวัสดี", 3.0); #expect(n.clean("สวัสดีค่ะ") == "สวัสดีค่ะ") }
    @Test func interjectionsAreNotBareVowels() {
        for t in ["อ๋อ", "เออ", "อือ", "โอ้", "ไอ"] { #expect(!StopNoise.isBareVowel(t), "\(t)") }
    }
}

@Suite struct QuietCheckTests {
    func sound(_ seconds: Double, _ level: Float) -> [Float] { (0..<Int(seconds * 16000)).map { $0 % 2 == 0 ? level : -level } }

    @Test func quietAfterSpeechIsAPause() {
        let q = QuietCheck(); q.add(sound(2.0, 0.3)); q.add(sound(0.5, 0.003))
        #expect(q.isPause(8000, behind: 0))
    }
    @Test func aLongSyllableIsNot() {
        let q = QuietCheck(); q.add(sound(2.5, 0.3))
        #expect(!q.isPause(8000, behind: 0))
    }
    @Test func afterASecondNoiseDoesNotMatter() {
        let q = QuietCheck(); q.add(sound(3.0, 0.3))
        #expect(q.isPause(16000, behind: 0))
    }
    @Test func looksAtTheAudioThatWasRead() {
        let q = QuietCheck(); q.add(sound(2.0, 0.3)); q.add(sound(0.4, 0.003)); q.add(sound(0.4, 0.3))
        #expect(!q.isPause(6400, behind: 0))
        #expect(q.isPause(6400, behind: 6400))
    }
    @Test func beforeAnotherWordTheQuietMayBeAnywhere() {
        let q = QuietCheck(); q.add(sound(2.0, 0.3)); q.add(sound(0.3, 0.003)); q.add(sound(0.2, 0.3))
        #expect(!q.isPause(8000, behind: 0))
        #expect(q.isPause(8000, behind: 0, over: true))
    }
    @Test func nothingHeardYet() { #expect(!QuietCheck().isPause(8000, behind: 0)) }
}

@Suite struct HistoryTests {
    let dir: URL
    let history: History
    init() {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent("history-\(UUID().uuidString)")
        history = History(dir: dir)
    }
    func daysAgo(_ d: Int, minutes: Int = 0) -> Date {
        let c = Calendar.current
        return c.date(byAdding: .minute, value: minutes, to: c.date(byAdding: .day, value: -d, to: Date())!)!
    }
    func previews() -> [String] { history.list().map(\.preview) }

    @Test func keepsThirtyDays() throws {
        history.save(startedAt: daysAgo(0), durationSec: 5, text: "วันนี้")
        history.save(startedAt: daysAgo(30, minutes: 5), durationSec: 5, text: "เกือบครบ")
        history.save(startedAt: daysAgo(30, minutes: -5), durationSec: 5, text: "เกิน")
        #expect(previews() == ["วันนี้", "เกือบครบ"])
        #expect(try FileManager.default.contentsOfDirectory(atPath: dir.path).count == 2)
    }
    @Test func deletesOne() {
        history.save(startedAt: daysAgo(1), durationSec: 5, text: "ก")
        history.save(startedAt: daysAgo(2), durationSec: 5, text: "ข")
        history.delete(history.list().first!)
        #expect(previews() == ["ข"])
    }
    @Test func deletesAll() {
        history.save(startedAt: daysAgo(1), durationSec: 5, text: "ก")
        history.save(startedAt: daysAgo(2), durationSec: 5, text: "ข")
        history.deleteAll()
        #expect(history.list().isEmpty)
    }
    @Test func savingAContinuedSessionReplacesIt() {
        let start = daysAgo(1)
        history.save(startedAt: start, durationSec: 5, text: "ก")
        history.save(startedAt: start, durationSec: 9, text: "ก\nข")
        #expect(history.list().map(\.text) == ["ก\nข"])
        #expect(history.list().first?.durationSec == 9)
    }
    @Test func blankIsNotSaved() {
        let d = Date()
        history.save(startedAt: d, durationSec: 5, text: " ")
        #expect(!history.exists(d))
    }
}

/// Plays back a script of recogniser outputs, one per 100 ms piece.
private final class ScriptedRecognizer: Recognizer {
    var script: [Caption]
    var finalText: String
    private var i = 0
    init(_ script: [Caption], finish: String) { self.script = script; finalText = finish }
    func reset() { i = 0 }
    func accept(_ samples: [Float]) throws -> Caption { defer { i += 1 }; return script[min(i, script.count - 1)] }
    var silence: Int64? { nil }
    func confirmSilence(_ minSamples: Int64) throws -> Caption? { let c = script[Swift.min(max(i - 1, 0), script.count - 1)]; return c.partial.isEmpty ? c : nil }
    func finish() throws -> String { finalText }
}

/// Finalises "ก" then, after a gap, "กข" in one step, like VISAI does at the end of a chunk.
private final class GapRecognizer: Recognizer {
    private var i = 0
    func reset() { i = 0 }
    func accept(_ samples: [Float]) throws -> Caption { i += 1; return Caption(final: i < 30 ? "" : "กข", partial: "") }
    var gaps: [Gap] { i == 30 ? [Gap(pos: 1, samples: 9600, behind: 4800)] : [] }
    func confirmSilence(_ min: Int64) throws -> Caption? { nil }
    func finish() throws -> String { "กข" }
}

@Suite struct CaptionPipelineTests {
    @Test func quietGapBetweenWordsFinalisedTogetherBecomesASpace() throws {
        let p = CaptionPipeline(recognizer: GapRecognizer(), resumedText: nil, autoStopSec: 0, spaceAfterMs: 500, lineAfterMs: 3000, pressWindow: 12800)
        // 2 s of speech, 0.6 s of quiet, then speech again: the gap is the quiet part.
        let loud = [Float]((0..<1600).map { $0 % 2 == 0 ? 0.3 : -0.3 }), soft = [Float](repeating: 0.001, count: 1600)
        var out: CaptionPipeline.Output?
        for i in 0..<30 { out = try p.accept(i >= 20 && i < 26 ? soft : loud) }
        #expect(out?.final == "ก ข")
    }

    let piece = [Float](repeating: 0, count: 1600)
    func run(_ script: [Caption], finish: String, resumed: String? = nil, autoStop: Int = 0) throws -> (outs: [CaptionPipeline.Output], text: String) {
        let p = CaptionPipeline(recognizer: ScriptedRecognizer(script, finish: finish), resumedText: resumed,
                                autoStopSec: autoStop, spaceAfterMs: 1000, lineAfterMs: 3000, pressWindow: 12800)
        let outs = try script.map { _ in try p.accept(piece) }
        return (outs, try p.finish())
    }
    func hold(_ final: String, _ sec: Double, partial: String = "") -> [Caption] {
        Array(repeating: Caption(final: final, partial: partial), count: Int((sec * 10).rounded()))
    }

    @Test func pauseBecomesSpaceAndLine() throws {
        let r = try run(hold("ก", 1.5) + hold("กข", 3.5) + hold("กขค", 1), finish: "กขค")
        #expect(r.text == "ก ข\nค")
    }
    @Test func provisionalTextFollowsAPause() throws {
        let r = try run(hold("ก", 1.5) + hold("ก", 0.5, partial: " ข"), finish: "ก ข")
        #expect(r.outs.last == .init(final: "ก ", partial: "ข", silentTooLong: false))
    }
    @Test func resumedSessionGoesOnBelow() throws {
        let r = try run(hold("", 0.5) + hold("ข", 2.0), finish: "ข", resumed: "ก")
        #expect(r.outs.first?.final == "ก")
        #expect(r.text == "ก\nข")
    }
    @Test func autoStopAfterSilence() throws {
        let r = try run(hold("ก", 0.5) + hold("กข", 10.5), finish: "กข", autoStop: 10)
        #expect(r.outs.dropLast().contains { $0.silentTooLong })
        #expect(r.outs[r.outs.count - 7].silentTooLong == false)
    }
    @Test func stopTapIsNotKept() throws {
        let r = try run(hold("สวัสดี", 3.0), finish: "สวัสดีอะ")
        #expect(r.text == "สวัสดี")
    }
}
