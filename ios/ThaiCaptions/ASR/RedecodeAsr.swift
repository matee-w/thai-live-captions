import Foundation

/// OpenThai 2.1 ASR Edge: a NeMo FastConformer TDT transducer exported to ONNX without streaming caches.
/// It takes 80 log-mel features and gives one frame per 80 ms.
///
/// Without caches this runs "re-decode" pseudo-streaming: the whole current segment (up to `maxSegSec`)
/// is re-encoded and re-decoded every 1.04 s, or less often when the device is too slow for that.
/// When the segment hits the cap, or speech pauses, its text is committed and a new segment starts.
///
/// Files in `dir`: `encoder`, `decoder`, `vocab` (a SentencePiece .model)
final class RedecodeAsr: Recognizer {
    static let PAUSE_TAIL = 4800   // 0.3 s
    static let QUIET: Float = 0.02 // -34 dB
    static let QUIET_MAX = 48000   // 3 s; anything longer is always decoded
    /// Room for the longest segment: 8 s, plus up to 1.04 s and one buffer until it is next decoded.
    static let GPU_FRAMES = 928
    /// The open input sizes of the OpenThai encoder, as its file names them.
    static let GPU_DIMS: [String: Int64] = ["audio_signal_dynamic_axes_1": 1, "audio_signal_dynamic_axes_2": Int64(GPU_FRAMES), "length_dynamic_axes_1": 1]
    static let FRAME: Int64 = 1280 // one encoder frame: 80 ms
    static let NFFT = 512, WIN = 400, HOP = 160, NMEL = 80
    private static let GUARD = Float(pow(2.0, -24.0))

    private let chunkSamples = 16640 // 1.04 s
    private let maxSegSec: Double
    private let threads: Int
    private let accelerator: Accelerator?

    private let encFile: URL
    private var enc: Ort.Session
    private var onAccelerator = false
    private let dec: Ort.Session
    private let pieces: [String]
    private let blank: Int
    private let stateShape1: [Int64]
    private let stateShape2: [Int64]

    private static let fft = Dsp.Fft(NFFT)
    private static let fb = Dsp.melFilters(nFft: NFFT, nMels: NMEL, sr: 16000, fMax: 8000)
    private static let window: [Float] = {
        var w = [Float](repeating: 0, count: NFFT)
        let off = (NFFT - WIN) / 2
        for i in 0..<WIN { w[off + i] = Float(0.5 - 0.5 * cos(2.0 * Double.pi * Double(i) / Double(WIN - 1))) }
        return w
    }()

    private var seg: [Float] = []
    private var committed = ""
    private var pending = 0
    private var hyp = ""
    private var total: Int64 = 0      // samples received
    private var wordEnd: Int64 = 0    // where the last recognised word ended, on the same scale
    private var interval: Int         // new audio to wait for before decoding again
    private var speechPeak: Float = 0 // loudest moment of the last segment that had words

    init(dir: URL, encoder: String, decoder: String, vocab: String, threads: Int, accelerator: Accelerator? = nil, maxSegSec: Double = 8.0) throws {
        self.maxSegSec = maxSegSec
        self.threads = threads
        self.accelerator = accelerator
        interval = chunkSamples
        encFile = dir.appendingPathComponent(encoder)
        dec = try Ort.Session(dir.appendingPathComponent(decoder), threads: threads)
        pieces = try SentencePiece.load(dir.appendingPathComponent(vocab))
        blank = pieces.count
        stateShape1 = try dec.inputShape("input_states_1")
        stateShape2 = try dec.inputShape("input_states_2")
        let fast = accelerator?.open(encFile, threads: threads, dims: Self.GPU_DIMS) { session, sec, fixed in
            var r = Noise(seed: 1)
            let e = try Self.encode(session, (0..<(sec * 16000)).map { _ in Float(r.gaussian() * 0.05) }, fixed: fixed)
            return (0..<(e.d * e.valid)).map { e.data[$0 / e.valid * e.stride + $0 % e.valid] }
        }
        onAccelerator = fast != nil
        enc = try fast ?? Ort.Session(encFile, threads: threads)
    }

    func reset() {
        seg.removeAll(); committed = ""; pending = 0; hyp = ""; total = 0; wordEnd = 0
        interval = chunkSamples; speechPeak = 0
    }

    /// Re-decodes the segment every `interval` of new audio; the segment's text is shown as provisional until committed.
    func accept(_ samples: [Float]) throws -> Caption {
        seg.append(contentsOf: samples); pending += samples.count; total += Int64(samples.count)
        if pending >= interval {
            try decode()
            if Double(seg.count) >= maxSegSec * 16000 { commit(hyp); hyp = "" }
        }
        return Caption(final: committed, partial: joint(hyp) + hyp)
    }

    /// Counts audio not decoded yet as silence only if checking it is quick.
    var silence: Int64? { wordEnd == 0 ? nil : total - wordEnd - (interval > chunkSamples ? Int64(pending) : 0) }

    var undecoded: Int64 { Int64(pending) }

    /// Reads any audio not decoded yet, so a word that has just started isn't mistaken for silence.
    func confirmSilence(_ min: Int64) throws -> Caption? {
        if pending > 0 { try decode() }
        if total - wordEnd < min { return nil }
        if !hyp.isEmpty {
            let audio = seg
            commit(hyp); hyp = ""
            // Keep a little audio so the start of the next word isn't clipped.
            seg.append(contentsOf: audio.suffix(Self.PAUSE_TAIL))
        }
        return Caption(final: committed, partial: "")
    }

    func finish() throws -> String {
        if pending > 0 { try decode() }
        commit(hyp); hyp = ""
        return committed.trimmed
    }

    private func decode() throws {
        pending = 0
        // Right after a pause the segment is only room noise, which the model may hear as "อะ" or "อืม".
        if seg.count < Self.QUIET_MAX && Self.peak(seg) < speechPeak * Self.QUIET { hyp = ""; return }
        let t0 = Date()
        hyp = try transcribe(seg)
        // Leave a third of the time free, so a slow device shows text less often instead of falling behind.
        let took = Int(Date().timeIntervalSince(t0) * 16000) // samples of audio that passed meanwhile
        interval = min(max(took * 3 / 2, chunkSamples), Int(maxSegSec * 16000))
    }

    /// RMS of the loudest 50 ms.
    private static func peak(_ x: [Float]) -> Float {
        var best: Float = 0
        var i = 0
        while i < x.count {
            let to = min(i + 800, x.count)
            var sum: Float = 0
            for k in i..<to { sum += x[k] * x[k] }
            best = max(best, (sum / 800).squareRoot())
            i = to
        }
        return best
    }

    private func commit(_ hyp: String) {
        if !hyp.trimmed.isEmpty {
            committed += joint(hyp) + hyp.trimmed
            speechPeak = Self.peak(seg)
        }
        seg.removeAll(keepingCapacity: true)
    }

    /// Segments are cut by length, not meaning, so Thai joins directly; only Latin words need a space.
    private func joint(_ next: String) -> String {
        func latin(_ c: Unicode.Scalar?) -> Bool { c?.isAsciiLetterOrDigit ?? false }
        return latin(committed.unicodeScalars.last) && latin(next.unicodeScalars.first) ? " " : ""
    }

    /// NeMo FilterbankFeatures: preemph 0.97, n_fft 512, win 400 (symmetric Hann), hop 160, 80 Slaney mels, ln(x+2^-24), per-feature norm.
    private static func features(_ audio: [Float]) -> (feat: [Float], t: Int) {
        let n = audio.count
        var x = [Float](repeating: 0, count: n)
        for i in 0..<n { x[i] = i == 0 ? audio[0] : audio[i] - 0.97 * audio[i - 1] }
        let pad = NFFT / 2
        func at(_ i: Int) -> Float {
            var j = i - pad
            if j < 0 { j = -j }
            if j >= n { j = 2 * (n - 1) - j }
            return j >= 0 && j < n ? x[j] : 0
        }
        let t = n / HOP + 1
        var out = [Float](repeating: 0, count: NMEL * t) // [80, T]
        var frame = [Float](repeating: 0, count: NFFT)
        var pow = [Float](repeating: 0, count: fft.bins)
        var mel = [Float](repeating: 0, count: NMEL)
        for f in 0..<t {
            for j in 0..<NFFT { frame[j] = at(f * HOP + j) * window[j] }
            fft.power(frame, &pow)
            Dsp.applyMel(pow, fb, &mel)
            for m in 0..<NMEL { out[m * t + f] = log(mel[m] + GUARD) }
        }
        for m in 0..<NMEL {
            var mean = 0.0
            for f in 0..<t { mean += Double(out[m * t + f]) }
            mean /= Double(t)
            var v = 0.0
            for f in 0..<t { let d = Double(out[m * t + f]) - mean; v += d * d }
            let std = (v / Double(max(1, t - 1))).squareRoot() + 1e-5
            for f in 0..<t { out[m * t + f] = Float((Double(out[m * t + f]) - mean) / std) }
        }
        return (out, t)
    }

    /// `d` channels of `stride` frames each, of which the first `valid` are speech and the rest padding.
    private struct Encoded { let data: [Float]; let d: Int; let stride: Int; let valid: Int }

    /// `fixed`: pad with silence to the one size the Core ML session takes.
    private static func encode(_ session: Ort.Session, _ audio: [Float], fixed: Bool) throws -> Encoded {
        var (feat, t) = features(audio)
        let width = fixed ? GPU_FRAMES : t
        if t > width { throw OrtError(message: "Segment of \(t) frames is too long for Core ML") }
        if width > t {
            let short = feat
            feat = [Float](repeating: 0, count: NMEL * width)
            for m in 0..<NMEL { copyFloats(short, from: m * t, count: t, into: &feat, at: m * width) }
        }
        let out = try session.run([
            ("audio_signal", try .f32(feat, 1, Int64(NMEL), Int64(width))),
            ("length", try .i64([Int64(t)], 1)),
        ])
        let stride = Int(out[0].shape[2])
        let valid = out.count > 1 ? min(out[1].data.first.map { Int($0) } ?? stride, stride) : stride
        return Encoded(data: out[0].data, d: Int(out[0].shape[1]), stride: stride, valid: valid)
    }

    private func transcribe(_ audio: [Float]) throws -> String {
        if audio.count < Self.HOP * 2 { return "" }
        let e: Encoded
        do {
            e = try Self.encode(enc, audio, fixed: onAccelerator)
        } catch {
            guard onAccelerator else { throw error }
            // Core ML gave up in the middle of a conversation: carry on with the CPU.
            accelerator?.failed()
            onAccelerator = false
            enc = try Ort.Session(encFile, threads: threads)
            e = try Self.encode(enc, audio, fixed: false)
        }
        return try decodeTransducer(e.data, d: e.d, tt: e.stride, valid: e.valid)
    }

    /// Greedy decoding. After the token scores come the scores for how many frames to jump.
    private func decodeTransducer(_ e: [Float], d: Int, tt: Int, valid: Int) throws -> String {
        var s1 = [Float](repeating: 0, count: Int(stateShape1.reduce(1, *)))
        var s2 = [Float](repeating: 0, count: Int(stateShape2.reduce(1, *)))
        var lastTok = blank
        var toks: [Int] = []
        var frame = [Float](repeating: 0, count: d)
        var t = 0
        while t < valid {
            for c in 0..<d { frame[c] = e[c * tt + t] }
            var symbols = 0
            while true {
                let out = try dec.run([
                    ("encoder_outputs", try .f32(frame, 1, Int64(d), 1)),
                    ("targets", try .i32([Int32(lastTok)], 1, 1)),
                    ("target_length", try .i32([1], 1)),
                    ("input_states_1", try .f32(s1, shape: stateShape1)),
                    ("input_states_2", try .f32(s2, shape: stateShape2)),
                ])
                let logits = out[0].data
                var tok = 0, bv = logits[0]
                for i in 1...blank where logits[i] > bv { bv = logits[i]; tok = i }
                var dur = 0 // the scores are for jumps of 0, 1, 2… frames
                if logits.count - blank - 1 > 1 {
                    for i in 1..<(logits.count - blank - 1) where logits[blank + 1 + i] > logits[blank + 1 + dur] { dur = i }
                }
                if tok == blank { t += max(dur, 1); break }
                toks.append(tok); lastTok = tok
                wordEnd = max(wordEnd, min(total, total - Int64(seg.count) + Int64(t + 2) * Self.FRAME))
                s1 = out[2].data; s2 = out[3].data
                symbols += 1
                if dur > 0 { t += dur; break }
                if symbols >= 10 { t += 1; break }
            }
        }
        return toks.map { $0 < pieces.count ? pieces[$0] : "" }.joined()
            .replacingOccurrences(of: "\u{2581}", with: " ").trimmed
    }
}

/// Repeatable test noise for the accelerator check.
struct Noise {
    private var state: UInt64
    init(seed: UInt64) { state = seed &* 0x9E3779B97F4A7C15 | 1 }
    private mutating func next() -> Double {
        state ^= state << 13; state ^= state >> 7; state ^= state << 17
        return Double(state >> 11) / Double(1 << 53)
    }
    /// Normally distributed, mean 0 and standard deviation 1 (Box–Muller).
    mutating func gaussian() -> Double {
        let u = max(next(), 1e-12), v = next()
        return (-2 * log(u)).squareRoot() * cos(2 * Double.pi * v)
    }
}

extension ModelId {
    func create(modelsDir: URL, threads: Int, accelerator: Accelerator? = nil) throws -> Recognizer {
        let dir = modelsDir.appendingPathComponent(dirName)
        switch self {
        case .paxaInt8: return try PaxaAsr(dir: dir, precision: "int8", threads: threads)
        case .openthaiEdge:
            return try RedecodeAsr(dir: dir, encoder: "encoder.onnx", decoder: "decoder_joint.onnx", vocab: "tokenizer.model",
                                   threads: threads, accelerator: accelerator)
        case .visai: return try VisaiAsr(dir: dir, threads: threads)
        }
    }
}
