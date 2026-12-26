import Foundation

struct Session: Identifiable, Hashable {
    let url: URL
    let startedAt: Date
    let durationSec: Int
    let preview: String

    var id: String { url.lastPathComponent }
    var fileName: String { url.lastPathComponent }

    var text: String {
        guard let raw = try? String(contentsOf: url, encoding: .utf8), let r = raw.range(of: "\n\n") else { return "" }
        return String(raw[r.upperBound...])
    }
}

/// Caption transcripts, saved as plain text on the device only. Audio is never saved.
/// Transcripts older than `keepDays` days are deleted. Used from the UI and the caption thread.
final class History {
    static let keepDays = 30

    private let dir: URL
    private let lock = NSLock()
    private let fmt: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.calendar = Calendar(identifier: .gregorian)
        f.dateFormat = "yyyyMMdd-HHmmss"
        return f
    }()

    init(dir: URL) {
        self.dir = dir
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    }

    private func file(_ startedAt: Date) -> URL { dir.appendingPathComponent(fmt.string(from: startedAt) + ".txt") }
    private func startOf(_ url: URL) -> Date? { fmt.date(from: url.deletingPathExtension().lastPathComponent) }
    private func files() -> [URL] {
        ((try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)) ?? [])
            .filter { $0.pathExtension == "txt" }
    }

    private func locked<T>(_ body: () throws -> T) rethrows -> T {
        lock.lock(); defer { lock.unlock() }
        return try body()
    }

    /// Saves a session, replacing an earlier save of the same one.
    func save(startedAt: Date, durationSec: Int, text: String) {
        if text.trimmed.isEmpty { return }
        locked {
            try? "duration=\(durationSec)\n\n\(text)".write(to: file(startedAt), atomically: true, encoding: .utf8)
            pruneLocked(now: Date())
        }
    }

    func exists(_ startedAt: Date) -> Bool {
        locked { FileManager.default.fileExists(atPath: file(startedAt).path) }
    }

    func list() -> [Session] {
        locked {
            pruneLocked(now: Date())
            return files().sorted { $0.lastPathComponent > $1.lastPathComponent }.compactMap { url in
                guard let start = startOf(url), let raw = try? String(contentsOf: url, encoding: .utf8) else { return nil }
                let firstLine = raw.split(separator: "\n", maxSplits: 1, omittingEmptySubsequences: false).first ?? ""
                let dur = Int(firstLine.replacingOccurrences(of: "duration=", with: "")) ?? 0
                let body = raw.range(of: "\n\n").map { String(raw[$0.upperBound...]) } ?? ""
                return Session(url: url, startedAt: start, durationSec: dur, preview: String(body.prefix(120)))
            }
        }
    }

    func delete(_ s: Session) { locked { try? FileManager.default.removeItem(at: s.url) } }

    func deleteAll() { locked { files().forEach { try? FileManager.default.removeItem(at: $0) } } }

    func prune(now: Date = Date()) { locked { pruneLocked(now: now) } }

    private func pruneLocked(now: Date) {
        guard let oldest = Calendar.current.date(byAdding: .day, value: -Self.keepDays, to: now) else { return }
        for f in files() where (startOf(f).map { $0 < oldest } ?? false) {
            try? FileManager.default.removeItem(at: f)
        }
    }
}
