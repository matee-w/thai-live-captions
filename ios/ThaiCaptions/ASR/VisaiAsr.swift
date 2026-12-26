import Foundation

/// VISAI OpenSpeech Streaming, "Flash" setup: a chunked FastConformer with a CTC head, ported from `CtcStream` and
/// `MelStream` in visai-ai/visai-openspeech-inference-server (Apache-2.0) via the Android app's VisaiAsr.kt.
/// It reads 1.12 s at a time and carries its left context along. Between those chunks it shows a preview: the part
/// that has arrived is read with the same state, which is then thrown away. Previewed words can still change; the
/// final text is the same as without previews.
///
/// Files in `dir`: frontend.fp32.onnx, encoder_chunk_c14.int8.onnx, tokenizer.model.
final class VisaiAsr: Recognizer {
    private static let BLANK = 0
    private static let FIRST_TEXT = 888
    private static let NMEL = 80
    private static let HOP: Int64 = 160
    private static let HALF: Int64 = 256      // half an analysis window
    private static let CHUNK = 14             // encoder frames
    private static let MEL_CHUNK = 8 * CHUNK
    private static let FRAME: Int64 = 1280    // samples in one encoder frame: 80 ms
    private static let MAX_POS = 9000         // 12 min
    private static let RESTART_AT = 3750      // 5 min
    private static let MIN_GAP: Int64 = 5     // 0.4 s
    private static let RESTART_PAUSE: Int64 = 13 // 1 s

    private let front: Ort.Session
    private let enc: Ort.Session
    private let pieces: [String]
    private let stateNames: [String]

    // ---- audio to log-mel frames: frame k is centred on sample 160 k ----
    private var buf: [Float] = []   // samples from bufStart on
    private var bufStart: Int64 = 0
    private var total: Int64 = 0    // samples received
    private var melFrames: Int64 = 0 // frames computed
    private var mel: [Float] = []   // frames not encoded yet

    // ---- encoder ----
    private var state: [String: Ort.Value] = [:] // empty: silence before the start
    private var pos = 0             // encoder frames since the state was last cleared
    private var frames: Int64 = 0   // encoder frames since the session began
    private var lastId = BLANK
    private var wordEnd: Int64 = 0  // encoder frame after the last recognised token
    private var previewed = 0       // encoder frames of the current chunk already read for a preview
    private var preview = ""
    private var previewWordEnd: Int64 = 0
    private var found: [Gap] = []
    private var runMs = 0.0         // how long a run takes on this device, smoothed
    private var text = ""
    private var bytes: [UInt8] = [] // start of a character whose last bytes are still to come

    init(dir: URL, threads: Int) throws {
        front = try Ort.Session(dir.appendingPathComponent("frontend.fp32.onnx"), threads: 1)
        enc = try Ort.Session(dir.appendingPathComponent("encoder_chunk_c14.int8.onnx"), threads: threads)
        pieces = try SentencePiece.load(dir.appendingPathComponent("tokenizer.model"))
        stateNames = enc.inputNames.filter { !["mel", "n_valid", "pos"].contains($0) }
    }

    func reset() {
        buf = []; bufStart = 0; total = 0; melFrames = 0; mel = []
        clearState(); frames = 0; lastId = Self.BLANK; wordEnd = 0; text = ""; bytes = []; clearPreview()
    }

    func accept(_ samples: [Float]) throws -> Caption {
        buf.append(contentsOf: samples); total += Int64(samples.count); found = []
        let ready = total >= Self.HALF ? (total - Self.HALF) / Self.HOP + 1 : 0
        if ready > melFrames { try computeMel(until: ready, last: false) }
        while mel.count >= Self.MEL_CHUNK * Self.NMEL { try encode(Self.MEL_CHUNK) }
        // Positions lose precision after 12 minutes. A pause is a good moment to start afresh.
        if pos > Self.RESTART_AT && frames - wordEnd >= Self.RESTART_PAUSE { clearState() }
        let waiting = mel.count / Self.NMEL / 8
        if waiting - previewed >= previewEvery() { try showPreview(waiting) }
        return Caption(final: text, partial: preview)
    }

    /// Frames between previews: as often as fits in 60% of the time, at most every 0.32 s.
    private func previewEvery() -> Int {
        let runs = runMs == 0 ? 1 : Int(0.6 * Double(Self.CHUNK) * 80 / runMs)
        return runs < 2 ? Self.CHUNK : max(4, (Self.CHUNK + runs - 1) / runs)
    }

    private func clearPreview() { previewed = 0; preview = ""; previewWordEnd = 0 }

    /// Only audio that has been read counts, so a word on its way isn't taken for silence.
    var silence: Int64? {
        let end = max(wordEnd, previewWordEnd)
        return end == 0 ? nil : (frames + Int64(previewed) - end) * Self.FRAME
    }

    var gaps: [Gap] { found }

    var undecoded: Int64 { max(0, total - (frames + Int64(previewed)) * Self.FRAME) }

    func confirmSilence(_ min: Int64) throws -> Caption? {
        preview.isEmpty && (silence ?? 0) >= min ? Caption(final: text, partial: "") : nil
    }

    func finish() throws -> String {
        if total > 0 {
            let all = total / Self.HOP + 1
            if all > melFrames { try computeMel(until: all, last: true) }
        }
        while mel.count >= Self.NMEL { try encode(min(Self.MEL_CHUNK, mel.count / Self.NMEL)) }
        return text
    }

    /// Computes frames up to `until`, starting two frames early because the graph pads its input with silence.
    private func computeMel(until: Int64, last: Bool) throws {
        let NMEL = Self.NMEL
        let from = max(0, melFrames - 2) * Self.HOP
        let end = last ? buf.count : Int((until - 1) * Self.HOP + Self.HALF - bufStart)
        let seg = Array(buf[Int(from - bufStart)..<end])
        let out = try front.run([
            ("audio", try .f32(seg, 1, Int64(seg.count))),
            ("audio_lens", try .i64([Int64(seg.count)], 1)),
        ])[0].data
        let skip = Int(melFrames - from / Self.HOP)
        let upto = (skip + Int(until - melFrames)) * NMEL
        guard upto <= out.count else { throw OrtError(message: "VISAI front end gave \(out.count / NMEL) frames, expected \(upto / NMEL)") }
        mel.append(contentsOf: out[(skip * NMEL)..<upto])
        melFrames = until
        let keep = max(0, until - 2) * Self.HOP
        buf.removeFirst(min(Int(keep - bufStart), buf.count))
        bufStart = keep
    }

    /// The first `frames` mel frames waiting, padded with silence to a full chunk.
    private func chunk(_ frames: Int) -> [Float] {
        var c = Array(mel.prefix(frames * Self.NMEL))
        c.append(contentsOf: repeatElement(0, count: Self.MEL_CHUNK * Self.NMEL - c.count))
        return c
    }

    /// Encodes the next `n` mel frames; fewer than a full chunk only at the end of a session.
    private func encode(_ n: Int) throws {
        if pos + Self.CHUNK > Self.MAX_POS { clearState() }
        let input = chunk(n)
        mel.removeFirst(n * Self.NMEL)

        let res = try run(input, n)
        // The new state (8 MB) is handed to the next run as it is, without a copy.
        var next: [String: Ort.Value] = [:]
        for name in stateNames {
            guard let v = res["new_\(name)"] else { throw OrtError(message: "VISAI encoder gave no new_\(name)") }
            next[name] = v
        }
        state = next
        clearPreview()
        let ids = try Self.ids(res)
        for (i, id) in ids.enumerated() {
            if id != Self.BLANK {
                let at = frames + Int64(i)
                if wordEnd > 0 && at - wordEnd >= Self.MIN_GAP {
                    found.append(Gap(pos: text.scalarCount, samples: (at - wordEnd) * Self.FRAME, behind: total - at * Self.FRAME))
                }
                wordEnd = at + 1
                if id != lastId { Self.write(id, pieces, &text, &bytes) }
            }
            lastId = id
        }
        pos += ids.count; frames += Int64(ids.count)
    }

    /// Reads the first `n` encoder frames of the unfinished chunk without keeping the new state.
    private func showPreview(_ n: Int) throws {
        if pos + Self.CHUNK > Self.MAX_POS { return }
        let ids = try Self.ids(try run(chunk(n * 8), n * 8))
        clearPreview()
        previewed = n
        var out = text.isEmpty ? "" : "…" // so a leading space is kept only after other text
        let start = out.scalarCount
        var b = bytes
        var last = lastId
        for (i, id) in ids.enumerated() {
            if id != Self.BLANK {
                previewWordEnd = frames + Int64(i) + 1
                if id != last { Self.write(id, pieces, &out, &b) }
            }
            last = id
        }
        preview = out.droppingScalars(start)
    }

    private static func ids(_ res: [String: Ort.Value]) throws -> [Int] {
        guard let ids = res["ctc_ids"], let n = res["n_out"] else { throw OrtError(message: "VISAI encoder gave no ids") }
        let count = Int(try n.int64s().first ?? 0)
        return try ids.int64s().prefix(count).map { Int($0) }
    }

    private func run(_ chunk: [Float], _ n: Int) throws -> [String: Ort.Value] {
        if state.isEmpty { state = try zeroState() }
        let t0 = Date()
        var inputs: [(String, Ort.Value)] = [
            ("mel", try .f32(chunk, 1, Int64(Self.MEL_CHUNK), Int64(Self.NMEL))),
            ("n_valid", try .scalarI64(Int64(n))),
            ("pos", try .scalarI64(Int64(pos))),
        ]
        for name in stateNames { inputs.append((name, state[name]!)) }
        let res = try enc.runValues(inputs)
        let ms = Date().timeIntervalSince(t0) * 1000
        runMs = runMs == 0 ? ms : runMs * 0.7 + ms * 0.3
        return res
    }

    /// Characters missing from the vocabulary come as single UTF-8 bytes, ids 256 to 511.
    private static func write(_ id: Int, _ pieces: [String], _ text: inout String, _ bytes: inout [UInt8]) {
        if id < 256 || (512..<FIRST_TEXT).contains(id) || id >= pieces.count { return }
        if id < 512 {
            bytes.append(UInt8(id - 256))
            let lead = bytes[0]
            let need = lead >= 0xf0 ? 4 : lead >= 0xe0 ? 3 : lead >= 0xc0 ? 2 : 1
            if bytes.count < need { return }
            let s = String(decoding: bytes, as: UTF8.self)
            bytes.removeAll()
            if !s.contains("\u{FFFD}") { text += s }
        } else {
            bytes.removeAll()
            let s = pieces[id].replacingOccurrences(of: "\u{2581}", with: " ")
            text += text.isEmpty ? s.trimmedStart : s
        }
    }

    private func zeroState() throws -> [String: Ort.Value] {
        var out: [String: Ort.Value] = [:]
        for name in stateNames {
            let shape = try enc.inputShape(name)
            out[name] = name == "kv_len"
                ? try .scalarI64(0)
                : try .f32([Float](repeating: 0, count: Int(shape.reduce(1, *))), shape: shape)
        }
        return out
    }

    private func clearState() { state = [:]; pos = 0; lastId = Self.BLANK }
}
