import Foundation

/// Turns silences into layout: one space after `spaceAfter`, a second after twice that (never more
/// than two), and after `lineAfter` a single new line in place of the spaces. Both are in samples; 0 = off.
///
/// It remembers where in the recogniser's own text each pause fell. That text only ever grows,
/// so the positions stay valid.
final class PauseFormatter {
    private final class Break {
        let pos: Int
        var sep: String
        init(pos: Int, sep: String) { self.pos = pos; self.sep = sep }
    }

    private let spaceAfter: Int64
    private let lineAfter: Int64
    private var breaks: [Break] = []
    private let steps: [Int64]

    init(spaceAfter: Int64, lineAfter: Int64) {
        self.spaceAfter = spaceAfter
        self.lineAfter = lineAfter
        steps = [spaceAfter, spaceAfter * 2, lineAfter].filter { $0 > 0 }.sorted()
    }

    /// The next length of silence after `reached` that changes anything.
    func nextStep(_ reached: Int64) -> Int64 {
        steps.first { $0 > reached } ?? Int64.max
    }

    /// Record that nothing new has been recognised for `silentSamples` after `raw`.
    func onSilence(_ raw: String, _ silentSamples: Int64) {
        if raw.trimmed.isEmpty { return }
        let sep: String
        if lineAfter > 0 && silentSamples >= lineAfter { sep = "\n" }
        else if spaceAfter > 0 && silentSamples >= spaceAfter * 2 { sep = "  " }
        else if spaceAfter > 0 && silentSamples >= spaceAfter { sep = " " }
        else { return }
        let pos = raw.scalarCount
        if let last = breaks.last, last.pos == pos { last.sep = sep } else { breaks.append(Break(pos: pos, sep: sep)) }
    }

    func format(_ raw: String) -> String {
        if breaks.isEmpty { return raw }
        let u = Array(raw.unicodeScalars)
        var out: [Unicode.Scalar] = []
        var from = 0
        for b in breaks {
            let to = min(max(b.pos, from), u.count)
            appendPart(&out, u[from..<to])
            while let l = out.last, l.properties.isWhitespace { out.removeLast() }
            out.append(contentsOf: b.sep.unicodeScalars)
            from = to
        }
        appendPart(&out, u[from...])
        var s = String.UnicodeScalarView()
        s.append(contentsOf: out)
        return String(s)
    }

    /// Drops a part's own leading space when a pause has already added one.
    private func appendPart(_ out: inout [Unicode.Scalar], _ part: ArraySlice<Unicode.Scalar>) {
        if let l = out.last, l.properties.isWhitespace {
            out.append(contentsOf: part.drop { $0.properties.isWhitespace })
        } else {
            out.append(contentsOf: part)
        }
    }
}
