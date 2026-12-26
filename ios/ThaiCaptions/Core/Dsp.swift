import Accelerate
import Foundation

enum Dsp {
    private static func hz2mel(_ f: Double) -> Double {
        f >= 1000 ? 15.0 + log(max(f, 1e-10) / 1000.0) / (log(6.4) / 27.0) : 3.0 * f / 200.0
    }

    private static func mel2hz(_ m: Double) -> Double {
        m >= 15.0 ? 1000.0 * exp((log(6.4) / 27.0) * (m - 15.0)) : 200.0 * m / 3.0
    }

    /// Slaney-scale, Slaney-normalised mel filterbank (librosa default). Returns [nBins][nMels].
    static func melFilters(nFft: Int, nMels: Int, sr: Int, fMax: Double) -> [[Float]] {
        let nBins = nFft / 2 + 1
        let fft = (0..<nBins).map { Double($0) * (Double(sr) / 2.0) / Double(nBins - 1) }
        let lo = hz2mel(0), hi = hz2mel(fMax)
        let pts = (0..<(nMels + 2)).map { mel2hz(lo + (hi - lo) * Double($0) / Double(nMels + 1)) }
        return (0..<nBins).map { b in
            (0..<nMels).map { m in
                let down = -(pts[m] - fft[b]) / (pts[m + 1] - pts[m])
                let up = (pts[m + 2] - fft[b]) / (pts[m + 2] - pts[m + 1])
                return Float(max(0, min(down, up)) * (2.0 / (pts[m + 2] - pts[m])))
            }
        }
    }

    /// Power spectrum of a real frame via a precomputed DFT (any length).
    final class Dft {
        let bins: Int
        private let n: Int
        private var cosT: [Float]
        private var sinT: [Float]

        init(_ n: Int) {
            self.n = n
            bins = n / 2 + 1
            cosT = [Float](repeating: 0, count: bins * n)
            sinT = [Float](repeating: 0, count: bins * n)
            for k in 0..<bins {
                for j in 0..<n {
                    let a = 2.0 * Double.pi * Double((k * j) % n) / Double(n)
                    cosT[k * n + j] = Float(cos(a))
                    sinT[k * n + j] = Float(sin(a))
                }
            }
        }

        func power(_ x: [Float], _ out: inout [Float]) {
            x.withUnsafeBufferPointer { xp in
                cosT.withUnsafeBufferPointer { cp in
                    sinT.withUnsafeBufferPointer { sp in
                        for k in 0..<bins {
                            var re: Float = 0, im: Float = 0
                            vDSP_dotpr(xp.baseAddress!, 1, cp.baseAddress! + k * n, 1, &re, vDSP_Length(n))
                            vDSP_dotpr(xp.baseAddress!, 1, sp.baseAddress! + k * n, 1, &im, vDSP_Length(n))
                            out[k] = re * re + im * im
                        }
                    }
                }
            }
        }
    }

    /// Power spectrum via radix-2 FFT (n must be a power of two).
    final class Fft {
        let bins: Int
        private let n: Int
        private var re: [Float]
        private var im: [Float]
        private let cosT: [Float]
        private let sinT: [Float]
        private let rev: [Int]

        init(_ n: Int) {
            precondition(n > 0 && n & (n - 1) == 0, "FFT size must be a power of two")
            self.n = n
            bins = n / 2 + 1
            re = [Float](repeating: 0, count: n)
            im = [Float](repeating: 0, count: n)
            cosT = (0..<(n / 2)).map { Float(cos(2 * Double.pi * Double($0) / Double(n))) }
            sinT = (0..<(n / 2)).map { Float(sin(2 * Double.pi * Double($0) / Double(n))) }
            let bits = n.trailingZeroBitCount
            rev = (0..<n).map { i in
                var r = 0
                for b in 0..<bits where i & (1 << b) != 0 { r |= 1 << (bits - 1 - b) }
                return r
            }
        }

        func power(_ x: [Float], _ out: inout [Float]) {
            for i in 0..<n { re[rev[i]] = x[i]; im[rev[i]] = 0 }
            var size = 2
            while size <= n {
                let half = size / 2, step = n / size
                var i = 0
                while i < n {
                    for j in 0..<half {
                        let c = cosT[j * step], s = sinT[j * step]
                        let a = i + j, b = i + j + half
                        let tr = re[b] * c + im[b] * s
                        let ti = -re[b] * s + im[b] * c
                        re[b] = re[a] - tr; im[b] = im[a] - ti
                        re[a] += tr; im[a] += ti
                    }
                    i += size
                }
                size *= 2
            }
            for k in 0..<bins { out[k] = re[k] * re[k] + im[k] * im[k] }
        }
    }

    static func applyMel(_ power: [Float], _ fb: [[Float]], _ out: inout [Float]) {
        for i in out.indices { out[i] = 0 }
        let nMels = out.count
        out.withUnsafeMutableBufferPointer { op in
            for b in power.indices {
                var p = power[b]
                if p == 0 { continue }
                fb[b].withUnsafeBufferPointer { row in
                    // out += p * row
                    vDSP_vsma(row.baseAddress!, 1, &p, op.baseAddress!, 1, op.baseAddress!, 1, vDSP_Length(nMels))
                }
            }
        }
    }
}
