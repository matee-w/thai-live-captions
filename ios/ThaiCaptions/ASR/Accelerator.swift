import Foundation
import Observation

/// Runs a model's encoder through Core ML (the Neural Engine or GPU) when that really helps.
/// The iOS counterpart of the Android app's NNAPI check.
///
/// Core ML may be slower than ONNX Runtime's own CPU code for a given model and device, or give different
/// numbers. So the first time, both are run on the same audio, and Core ML is used only if it agrees with the
/// CPU and is faster. The outcome is remembered until the switch in Settings is turned on again or something
/// it depends on changes. If the check itself takes the app down, it is not tried again.
@Observable
final class Accelerator {
    enum Outcome: String { case untested = "UNTESTED", accelerated = "GPU", slower = "SLOWER", failed = "FAILED" }
    struct Result: Equatable { var outcome: Outcome; var fastMs = 0; var cpuMs = 0 }

    @ObservationIgnored private let d: UserDefaults
    private static let keyKey = "accelerator.key", tryingKey = "accelerator.trying", outcomeKey = "accelerator.outcome"

    /// Observable from SwiftUI; changed on the main thread.
    private(set) var result: Result

    init(defaults: UserDefaults = .standard) {
        d = defaults
        result = Result(outcome: Outcome(rawValue: d.string(forKey: Self.outcomeKey) ?? "") ?? .untested,
                        fastMs: d.integer(forKey: "accelerator.fastMs"), cpuMs: d.integer(forKey: "accelerator.cpuMs"))
        // Still set from last time: Core ML took the whole app down.
        if d.bool(forKey: Self.tryingKey) {
            save(Result(outcome: .failed))
            d.set(false, forKey: Self.tryingKey)
        }
    }

    /// Tests again at the next start.
    func forget() { save(Result(outcome: .untested)) }

    func failed() { save(Result(outcome: .failed)) }

    /// Opens `file` through Core ML if that is worth it, otherwise nil. `dims` are the input sizes to fix there.
    /// `run` encodes some seconds of test audio; its last argument says whether the sizes are fixed.
    func open(_ file: URL, threads: Int, dims: [String: Int64], run: (Ort.Session, Int, Bool) throws -> [Float]) -> Ort.Session? {
        let key = "\(file.lastPathComponent)|\(threads)|\(Self.deviceKey)"
        if d.string(forKey: Self.keyKey) != key { forget(); d.set(key, forKey: Self.keyKey) }
        let known = Outcome(rawValue: d.string(forKey: Self.outcomeKey) ?? "") ?? .untested
        if known == .slower || known == .failed { return nil }

        d.set(true, forKey: Self.tryingKey)
        defer { d.set(false, forKey: Self.tryingKey) }
        do {
            let fast = try Ort.Session(file, threads: threads, device: .coreML(dims: dims))
            if known == .accelerated {
                _ = try run(fast, 2, true)
                return fast
            }
            let cpu = try Ort.Session(file, threads: threads)
            guard try [2, 6].allSatisfy({ sec in Self.agree(try run(cpu, sec, false), try run(fast, sec, true)) }) else {
                failed()
                return nil
            }
            // 4 s is a typical length. The CPU takes less time for less audio; Core ML always works on the full size.
            let cpuMs = try Self.time { _ = try run(cpu, 4, false) }
            let fastMs = try Self.time { _ = try run(fast, 4, true) }
            let keep = Double(fastMs) < Double(cpuMs) * 0.9
            save(Result(outcome: keep ? .accelerated : .slower, fastMs: fastMs, cpuMs: cpuMs))
            return keep ? fast : nil
        } catch {
            failed()
            return nil
        }
    }

    private static func time(_ block: () throws -> Void) throws -> Int {
        var best = Int.max
        for _ in 0..<3 {
            let t0 = Date()
            try block()
            best = min(best, Int(Date().timeIntervalSince(t0) * 1000))
        }
        return best
    }

    /// The device model and system version; a new iOS version can change what Core ML does.
    private static var deviceKey: String {
        var info = utsname()
        uname(&info)
        let machine = withUnsafeBytes(of: &info.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
        return "\(machine)|\(ProcessInfo.processInfo.operatingSystemVersionString)"
    }

    private func save(_ r: Result) {
        d.set(r.outcome.rawValue, forKey: Self.outcomeKey)
        d.set(r.fastMs, forKey: "accelerator.fastMs")
        d.set(r.cpuMs, forKey: "accelerator.cpuMs")
        if Thread.isMainThread { result = r } else { DispatchQueue.main.async { self.result = r } }
    }

    /// Within 5% on average; the Neural Engine computes in 16 bits. False for NaN.
    static func agree(_ a: [Float], _ b: [Float]) -> Bool {
        if a.count != b.count || a.isEmpty { return false }
        var diff = 0.0, size = 0.0
        for i in a.indices { diff += Double(abs(a[i] - b[i])); size += Double(abs(a[i])) }
        return diff <= size * 0.05
    }
}
