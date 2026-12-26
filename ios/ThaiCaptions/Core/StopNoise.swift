import Foundation

/// Removes the stray "อะ", "อ" or "ะ" that a finger on the screen leaves in the captions.
///
/// The press that stops a session is itself picked up by the mic, and the recogniser always reads at
/// least one syllable from the audio it is flushed with, even when that audio is silence.
/// So text that first appears in the last `pressWindow` samples is checked before it is kept.
final class StopNoise {
    private struct Mark { let at: Int64; let final: String; let settled: Bool }

    private let pressWindow: Int64
    /// What was recognised over time: the newest mark older than the window, and everything after it.
    private var marks: [Mark] = [Mark(at: 0, final: "", settled: true)]
    private var head = 0
    private var total: Int64 = 0

    init(pressWindow: Int64) { self.pressWindow = pressWindow }

    /// Record the recogniser's text after another `samples` of audio.
    func onText(_ final: String, _ partial: String, _ samples: Int) {
        total += Int64(samples)
        marks.append(Mark(at: total, final: final, settled: partial.trimmed.isEmpty))
        while marks.count - head > 1 && marks[head + 1].at <= total - pressWindow { head += 1 }
        if head > 256 { marks.removeFirst(head); head = 0 }
    }

    /// The session's full text without noise from the press that ended it.
    func clean(_ text: String) -> String {
        if Self.isBareVowel(text) { return "" }
        let before = marks[head]
        if !before.settled || !text.scalarsHavePrefix(before.final) { return text }
        let tail = text.droppingScalars(before.final.scalarCount)
        let noise = before.final.trimmed.isEmpty ? Self.isFragment(tail) : Self.isTrailing(tail.trimmed)
        return noise ? before.final : text
    }

    // What the models write for a tap or for silence: อ, ่ and a vowel (ะ to ู), in any part, or "uh".
    // Kotlin: BARE = อ?(uh|่?[ะ-ู]?่?), TRAILING = อ(uh|่?[ะ-ู]?่?)|่?ะ
    private static func isFollowingVowel(_ s: Unicode.Scalar) -> Bool { (0x0E30...0x0E39).contains(s.value) }
    private static let oAng: Unicode.Scalar = "\u{0E2D}"  // อ
    private static let maiEk: Unicode.Scalar = "\u{0E48}" // ่
    private static let saraA: Unicode.Scalar = "\u{0E30}" // ะ

    /// Whether `u` is "uh", or an optional ่, an optional vowel and an optional ่.
    private static func isVowelPart(_ u: ArraySlice<Unicode.Scalar>) -> Bool {
        if Array(u) == ["u", "h"] { return true }
        var rest = u
        if rest.first == maiEk { rest = rest.dropFirst() }
        if let f = rest.first, isFollowingVowel(f) { rest = rest.dropFirst() }
        if rest.first == maiEk { rest = rest.dropFirst() }
        return rest.isEmpty
    }

    /// Nothing but a lone อ and/or one vowel, perhaps with ่. Real interjections (อ๋อ, เออ, อือ) don't match.
    static func isBareVowel(_ text: String) -> Bool {
        var u = Array(text.trimmed.unicodeScalars)[...]
        if u.first == oAng { u = u.dropFirst() }
        return isVowelPart(u)
    }

    /// อ with a vowel part, or ะ perhaps after ่.
    private static func isTrailing(_ text: String) -> Bool {
        let u = Array(text.unicodeScalars)
        if u == [saraA] || u == [maiEk, saraA] { return true }
        guard u.first == oAng else { return false }
        return isVowelPart(u.dropFirst())
    }

    /// At most one short syllable, the most a tap can sound like: อะ, ปะ, ตึก.
    private static func isFragment(_ text: String) -> Bool {
        let t = text.trimmed.unicodeScalars
        let consonants = t.filter { (0x0E01...0x0E2E).contains($0.value) && $0 != oAng }.count
        return t.count <= 4 && consonants <= 2 && !t.contains { $0.isAsciiLetterOrDigit }
    }
}
