import Foundation

/// Tells a real pause from a long syllable. The recognisers know when a word starts better than when it ends,
/// so half a second without a new word may still be speech. A short pause therefore has to hold `window` of quiet too.
/// After `sure` without a word loudness no longer matters, so pauses are also found in noisy places.
final class QuietCheck {
    private static let block = 800      // 50 ms
    private static let window = 6       // 0.3 s, in blocks
    private static let warmUp = 40      // 2 s
    private static let memory = 200     // 10 s
    private static let sure: Int64 = 16000 // 1 s
    private static let quiet: Float = 0.07 // -23 dB from the loudest speech lately

    private var levels: [Float] = [] // RMS of each 50 ms, newest last
    private var part = [Float](repeating: 0, count: QuietCheck.block)
    private var filled = 0

    func add(_ samples: [Float]) {
        for x in samples {
            part[filled] = x
            filled += 1
            if filled == Self.block {
                var sum: Float = 0
                for v in part { sum += v * v }
                levels.append((sum / Float(Self.block)).squareRoot())
                if levels.count > Self.memory { levels.removeFirst() }
                filled = 0
            }
        }
    }

    /// Whether `silence` samples without a word, ending `behind` samples ago, are a pause.
    /// `over`: a word follows, so the quiet may be anywhere in between. Otherwise it must last until the end,
    /// or the next word may have begun already.
    func isPause(_ silence: Int64, behind: Int64, over: Bool = false) -> Bool {
        if silence >= Self.sure { return true }
        if levels.count < Self.warmUp { return false } // too early to know how loud speech is
        let limit = levels.max()! * Self.quiet
        let end = levels.count - Int(behind / Int64(Self.block))
        let start = max(0, end - (over ? Int(silence / Int64(Self.block)) : Self.window))
        var run = 0
        if start < min(end, levels.count) {
            for i in start..<min(end, levels.count) {
                run = levels[i] < limit ? run + 1 : 0
                if run == Self.window { return true }
            }
        }
        return false
    }
}
