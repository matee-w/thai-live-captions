import Foundation

/// Minimal reader for a SentencePiece .model (protobuf): returns the piece strings in id order.
enum SentencePiece {
    struct FormatError: Error {}

    static func load(_ url: URL) throws -> [String] {
        try parse([UInt8](Data(contentsOf: url)))
    }

    static func parse(_ b: [UInt8]) throws -> [String] {
        var out: [String] = []
        var p = 0
        func varint() throws -> Int {
            var r = 0, sh = 0
            while true {
                guard p < b.count else { throw FormatError() }
                let x = Int(b[p]); p += 1
                r |= (x & 0x7f) << sh
                if x & 0x80 == 0 { return r }
                sh += 7
            }
        }
        func skip(_ wire: Int) throws {
            switch wire {
            case 0: _ = try varint()
            case 1: p += 8
            case 5: p += 4
            case 2: p += try varint()
            default: throw FormatError()
            }
        }
        while p < b.count {
            let key = try varint()
            let field = key >> 3, wire = key & 7
            guard wire == 2, field == 1 else { try skip(wire); continue }
            let len = try varint()
            let end = p + len
            guard end <= b.count else { throw FormatError() }
            var piece = ""
            while p < end {
                let k2 = try varint()
                let f2 = k2 >> 3, w2 = k2 & 7
                if w2 == 2 && f2 == 1 {
                    let l2 = try varint()
                    piece = String(decoding: b[p..<(p + l2)], as: UTF8.self)
                    p += l2
                } else {
                    try skip(w2)
                }
            }
            out.append(piece)
            p = end
        }
        return out
    }
}
