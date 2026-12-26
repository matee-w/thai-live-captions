import Foundation

/// Copies `count` floats from `src[from...]` into `dst[at...]`.
@inline(__always)
func copyFloats(_ src: [Float], from: Int = 0, count: Int, into dst: inout [Float], at: Int) {
    if count <= 0 { return }
    src.withUnsafeBufferPointer { s in
        dst.withUnsafeMutableBufferPointer { d in
            (d.baseAddress! + at).update(from: s.baseAddress! + from, count: count)
        }
    }
}

/// Paxa PoopeyASR-50M streaming, ported from PyThaiNLP's `PaxaPoopeyStream`
/// (pythaiasr/paxa_poopeyasr.py, Apache-2.0) via the Android app's PaxaAsr.kt.
/// 640 ms chunks; text is final 0.64–1.28 s after the audio.
///
/// Files in `dir`: front.fp32.onnx, pos.fp32.onnx, cut.fp32.onnx,
/// frame_encoder.<precision>.onnx, syllable_reader.<precision>.onnx, config.json
final class PaxaAsr: Recognizer {
    static let SR = 16000, NFFT = 400, HOP = 160, NMEL = 128
    static let BACK = 12, SLOTS = 8
    static let PEAK_ROWS = 200 // 2 s

    private let front: Ort.Session
    private let pos: Ort.Session
    private let cut: Ort.Session
    private let fe: Ort.Session
    private let reader: Ort.Session

    private let chars: [String]
    private let df: Int
    private let lf: Int
    private let up: Int
    private let upmax: Int
    private let ch: Int

    private let window: [Float]
    private let dft = Dsp.Dft(NFFT)
    private let fb = Dsp.melFilters(nFft: NFFT, nMels: NMEL, sr: SR, fMax: 8000)

    // ---- stream state ----
    private var buf: [Float] = []
    private var rows: [[Float]] = []        // raw log10 mel rows, 100 fps
    private var peaks: [Float] = []          // loudest value of each row
    private var s = 0
    private var cache: [[Float]] = []       // per 50 fps frame: [lf * df], layer-major
    private var cc: [Int] = []              // chunk index of each cache frame
    private var proj: [[Float]] = []        // front output frames
    private var states: [[Float]] = []      // finalized frame-encoder outputs
    private var v: [Bool] = []              // syllable-end verdicts per frame
    private var done = false
    private var text = ""
    private var prevTok = 0
    private var partial = ""

    init(dir: URL, precision: String, threads: Int) throws {
        front = try Ort.Session(dir.appendingPathComponent("front.fp32.onnx"), threads: threads)
        pos = try Ort.Session(dir.appendingPathComponent("pos.fp32.onnx"), threads: threads)
        cut = try Ort.Session(dir.appendingPathComponent("cut.fp32.onnx"), threads: threads)
        fe = try Ort.Session(dir.appendingPathComponent("frame_encoder.\(precision).onnx"), threads: threads)
        reader = try Ort.Session(dir.appendingPathComponent("syllable_reader.\(precision).onnx"), threads: threads)

        let data = try Data(contentsOf: dir.appendingPathComponent("config.json"))
        guard let cfg = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              let chars = cfg["chars"] as? [String],
              let df = cfg["df"] as? Int, let lf = cfg["lf"] as? Int,
              let up = cfg["up"] as? Int, let upmax = cfg["upmax"] as? Int
        else { throw OrtError(message: "Bad Paxa config.json") }
        self.chars = chars; self.df = df; self.lf = lf; self.up = up; self.upmax = upmax
        ch = ((cfg["chunk_ms"] as? Int) ?? 640) / 20
        window = (0..<Self.NFFT).map { Float(0.5 - 0.5 * cos(2.0 * Double.pi * Double($0) / Double(Self.NFFT))) }
    }

    var chunkSamples: Int { ch * 2 * Self.HOP }

    func reset() {
        buf.removeAll(keepingCapacity: true); rows.removeAll(); peaks.removeAll(); s = 0
        cache.removeAll(); cc.removeAll(); proj.removeAll(); states.removeAll()
        v = []; done = false; text = ""; prevTok = 0; partial = ""
    }

    /// Feed 16 kHz mono samples of any length.
    func accept(_ samples: [Float]) throws -> Caption {
        buf.append(contentsOf: samples)
        while true {
            let u1 = (s + 1) * ch
            if (2 * u1 + 1) * Self.HOP + 200 > buf.count || (2 * u1 + 2) * Self.HOP > buf.count { break }
            try read(s, u1, nil)
        }
        return Caption(final: text, partial: partial)
    }

    func confirmSilence(_ min: Int64) throws -> Caption? {
        partial.isEmpty ? Caption(final: text, partial: "") : nil
    }

    /// Flush the tail and return the complete final text.
    func finish() throws -> String {
        done = true
        let n = buf.count / Self.HOP
        let olen = n >= 2 ? (n - 1) / 2 + 1 : 0
        if olen > 0 {
            let c = (olen - 1) / ch + 1
            while s < c { try read(s, min((s + 1) * ch, olen), s == c - 1 ? olen : nil) }
        }
        partial = ""
        return text
    }

    // ---- features ----

    /// Sample at index i of the reflect-padded signal, matching `_padded(end)`.
    private func padAt(_ i: Int) -> Float {
        let n = buf.count
        if i < 200 { let j = 200 - i; return j < n ? buf[j] : 0 }
        let t = i - 200
        if !done { return t < n ? buf[t] : 0 }
        let p = ((n + Self.SR - 1) / Self.SR) * Self.SR
        if t < n { return buf[t] }
        if t < p { return 0 }
        let z = p - 2 - (t - p)
        return z >= 0 && z < n ? buf[z] : 0
    }

    private func ensureRows(_ upto: Int) {
        var frame = [Float](repeating: 0, count: Self.NFFT)
        var pow = [Float](repeating: 0, count: dft.bins)
        var mel = [Float](repeating: 0, count: Self.NMEL)
        while rows.count < upto {
            let m = rows.count
            for j in 0..<Self.NFFT { frame[j] = padAt(m * Self.HOP + j) * window[j] }
            dft.power(frame, &pow)
            Dsp.applyMel(pow, fb, &mel)
            let r = mel.map { Float(log10(Double(max($0, 1e-10)))) }
            rows.append(r)
            peaks.append(r.max()!)
        }
    }

    // ---- one streaming step (port of PaxaPoopeyStream._read) ----

    private func read(_ s: Int, _ u1: Int, _ olen: Int?) throws {
        let NMEL = Self.NMEL
        let last = olen != nil
        let u0 = max(0, (s - 1) * ch)
        let n = buf.count / Self.HOP
        let m0 = max(0, 2 * u0 - 4)
        let base = m0 / 2
        let upto = last ? min(n, 2 * u1 + 2) : 2 * u1 + 2
        ensureRows(upto)
        let need = 2 * (u1 + 1) - m0
        // Upstream takes the loudest sound since the start. Here one bang or loud speaker must not hide
        // everyone quieter for the rest of the session, so only the last two seconds count.
        let peak = peaks[max(0, upto - Self.PEAK_ROWS)..<upto].max() ?? -1e9
        var x = [Float](repeating: 0, count: need * NMEL)
        for r in 0..<need {
            let idx = m0 + r
            if idx >= upto { break }
            let row = rows[idx]
            for k in 0..<NMEL { x[r * NMEL + k] = (max(row[k], peak - 8) + 4) / 4 }
        }

        // front -> proj frames u0..u1
        let pOut = try front.run([
            ("mel", try .f32(x, 1, Int64(need), Int64(NMEL))),
            ("olen", try .scalarI64(Int64(olen ?? 1_000_000_000))),
            ("base", try .scalarI64(Int64(base))),
        ])[0]
        guard pOut.shape.count == 3, Int(pOut.shape[2]) == df else { throw OrtError(message: "Unexpected front output") }
        while proj.count > u0 { proj.removeLast() }
        for f in (u0 - base)..<(u1 - base) { proj.append(Array(pOut.data[(f * df)..<((f + 1) * df)])) }

        // pos with up to 30 frames of history
        let lo = max(0, u0 - 30)
        var pr = [Float](repeating: 0, count: (u1 - lo) * df)
        for f in lo..<u1 { copyFloats(proj[f], count: df, into: &pr, at: (f - lo) * df) }
        let posOut = try pos.run([("proj", try .f32(pr, 1, Int64(u1 - lo), Int64(df)))])[0].data
        let q = u1 - u0
        let hIn = Array(posOut[((u0 - lo) * df)..<((u1 - lo) * df)])

        // attention mask over [cache frames + current frames]
        let qc = (0..<q).map { (u0 + $0) / ch }
        let p = cc.count
        let k = p + q
        var mask = [Float](repeating: 0, count: q * k)
        for i in 0..<q {
            for j in 0..<k {
                let kcj = j < p ? cc[j] : qc[j - p]
                var ok = qc[i] - kcj <= Self.BACK
                if let olen, j >= p, u0 + (j - p) >= olen { ok = false }
                mask[i * k + j] = ok ? 0 : -1e9
            }
        }
        var past = [Float](repeating: 0, count: lf * p * df)
        for l in 0..<lf {
            for pi in 0..<p { copyFloats(cache[pi], from: l * df, count: df, into: &past, at: (l * p + pi) * df) }
        }

        let fin = qc.filter { $0 < s }.count
        let feOut = try fe.run([
            ("x", try .f32(hIn, 1, Int64(q), Int64(df))),
            ("mask", try .f32(mask, 1, 1, Int64(q), Int64(k))),
            ("past", try .f32(past, Int64(lf), 1, Int64(p), Int64(df))),
        ])
        let hOut = feOut[0].data
        let li = feOut[1].data
        let hFrames = (0..<q).map { Array(hOut[($0 * df)..<(($0 + 1) * df)]) }

        for qi in 0..<fin {
            var e = [Float](repeating: 0, count: lf * df)
            for l in 0..<lf { copyFloats(li, from: (l * q + qi) * df, count: df, into: &e, at: l * df) }
            cache.append(e); cc.append(qc[qi])
        }
        var w = 0
        for r in cc.indices where cc[r] >= s - Self.BACK { cache[w] = cache[r]; cc[w] = cc[r]; w += 1 }
        cache.removeLast(cache.count - w); cc.removeLast(cc.count - w)
        for qi in 0..<fin { states.append(hFrames[qi]) }

        // syllable-boundary verdicts
        let e = olen ?? u1
        let w0 = max(0, (s - 1) * ch - 1)
        var hh: [[Float]] = []
        if s > 0 && w0 < states.count { hh.append(contentsOf: states[w0...]) }
        let hEnd = fin + e - s * ch
        if hEnd > fin { hh.append(contentsOf: hFrames[fin..<hEnd]) }
        let verd = try verdicts(hh, head: 1, last: last)
        var nv = Array(v.prefix(w0))
        if nv.count < w0 { nv.append(contentsOf: repeatElement(false, count: w0 - nv.count)) }
        nv.append(contentsOf: verd)
        v = nv

        let span = min(e, v.count)
        var ends = (0..<max(span, 0)).filter { v[$0] }
        if last && ends.isEmpty { ends = [span - 1] }
        let m = last ? ends.count : ends.filter { $0 + 1 < e }.count
        let a = s >= 1 ? ends.filter { $0 + 1 < (s - 1) * ch }.count : 0
        let z = last ? m : (s >= 1 ? ends.filter { $0 + 1 < s * ch }.count : 0)

        // Upstream reads only when z > a (new final syllables). We also read when there are
        // provisional syllables [z, m), so they can be shown in grey. Final output is unchanged.
        let s0 = max(a - Self.SLOTS, 0)
        let f0 = s0 > 0 ? ends[s0 - 1] + 1 : 0
        let f1 = m > 0 ? (last ? e : ends[m - 1] + 1) : 0
        if m > a && f1 > f0 {
            let t = f1 - f0
            var st = [Float](repeating: 0, count: t * df)
            for g in f0..<f1 {
                let fr = g < states.count ? states[g] : hFrames[fin + g - states.count]
                copyFloats(fr, count: df, into: &st, at: (g - f0) * df)
            }
            let kk = m - s0
            let seg = (0..<t).map { i -> Int in
                var j = 0
                while j < kk && ends[s0 + j] - f0 < i { j += 1 }
                return min(j, kk - 1)
            }
            var oh = [Float](repeating: 0, count: t * kk)
            var nfr = [Int](repeating: 0, count: kk)
            for i in 0..<t { oh[i * kk + seg[i]] = 1; nfr[seg[i]] += 1 }
            let pl = (0..<kk).map { min(up + 2 * (nfr[$0] / 12), upmax) }
            let total = pl.reduce(0, +)
            var slotIdx = [Int64](repeating: 0, count: total)
            var repIdx = [Int64](repeating: 0, count: total)
            var wi = 0
            for kIdx in 0..<kk { for r in 0..<pl[kIdx] { slotIdx[wi] = Int64(kIdx); repIdx[wi] = Int64(r); wi += 1 } }
            let lOut = try reader.run([
                ("h", try .f32(st, 1, Int64(t), Int64(df))),
                ("oh", try .f32(oh, Int64(t), Int64(kk))),
                ("slot_idx", try .i64(slotIdx, Int64(total))),
                ("rep_idx", try .i64(repIdx, Int64(total))),
            ])[0]
            let logits = lOut.data
            let nv = Int(lOut.shape[1])
            let best = (0..<total).map { r -> Int in
                var b = 0, bv = logits[r * nv]
                for c in 1..<nv where logits[r * nv + c] > bv { bv = logits[r * nv + c]; b = c }
                return b
            }
            for r in 0..<total {
                let slot = Int(slotIdx[r])
                if slot < a - s0 || slot >= z - s0 { continue }
                if best[r] != prevTok && best[r] > 1 { text += chars[best[r]] }
                prevTok = best[r]
            }
            var pb = ""
            var prev = prevTok
            for r in 0..<total {
                let slot = Int(slotIdx[r])
                if slot < z - s0 { continue }
                if best[r] != prev && best[r] > 1 { pb += chars[best[r]] }
                prev = best[r]
            }
            partial = pb
        } else {
            partial = ""
        }
        self.s = s + 1
    }

    /// Boundary classifier over adjacent frame pairs (port of `_run_verdicts`).
    private func verdicts(_ hh: [[Float]], head: Int, last: Bool) throws -> [Bool] {
        let n = hh.count
        if n == 0 { return [] }
        if !last && n < 2 { return [Bool](repeating: false, count: n) }
        let pairs = last ? n : n - 1
        var pair = [Float](repeating: 0, count: pairs * 2 * df)
        for i in 0..<pairs {
            copyFloats(hh[i], count: df, into: &pair, at: i * 2 * df)
            if i + 1 < n { copyFloats(hh[i + 1], count: df, into: &pair, at: i * 2 * df + df) }
        }
        let lg = try cut.run([("pair", try .f32(pair, Int64(pairs), Int64(2 * df)))])[0].data
        var out = [Bool](repeating: false, count: n)
        for i in 0..<pairs { out[i] = lg[i * 2 + head] > 0 }
        return out
    }
}
