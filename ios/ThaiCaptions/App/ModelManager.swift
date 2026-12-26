import Foundation

/// Speech model files (PyThaiNLP ONNX exports, CC-BY-SA-4.0), kept in Application Support and left out of backups.
/// A model is ready when all its files are present with the expected sizes.
/// Sources, in order: already installed → copied into the app's Documents/models with Finder or Files → downloaded once.
final class ModelManager {
    let root: URL
    private let importRoot: URL

    init() {
        let fm = FileManager.default
        root = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("models", isDirectory: true)
        importRoot = fm.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("models", isDirectory: true)
        try? fm.createDirectory(at: root, withIntermediateDirectories: true)
        var url = root
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
    }

    func dir(_ id: ModelId) -> URL { root.appendingPathComponent(id.dirName, isDirectory: true) }

    private static func size(_ url: URL) -> Int64 {
        ((try? FileManager.default.attributesOfItem(atPath: url.path))?[.size] as? NSNumber)?.int64Value ?? -1
    }

    func isReady(_ id: ModelId) -> Bool {
        id.spec.files.allSatisfy { Self.size(dir(id).appendingPathComponent($0.name)) == $0.size }
    }

    func sizeMB(_ id: ModelId) -> Int { Int(id.spec.totalBytes / 1_000_000) }

    /// Moves in model files copied to Documents/models/<name> with Finder or the Files app, if all are there.
    func importFromDocuments(_ id: ModelId) -> Bool {
        let src = importRoot.appendingPathComponent(id.dirName, isDirectory: true)
        let fm = FileManager.default
        guard id.spec.files.allSatisfy({ Self.size(src.appendingPathComponent($0.name)) == $0.size }) else { return false }
        try? fm.createDirectory(at: dir(id), withIntermediateDirectories: true)
        for f in id.spec.files {
            let dst = dir(id).appendingPathComponent(f.name)
            try? fm.removeItem(at: dst)
            try? fm.moveItem(at: src.appendingPathComponent(f.name), to: dst)
        }
        try? fm.removeItem(at: src)
        return isReady(id)
    }

    /// Deletes files of models this version no longer offers.
    func removeUnused() {
        let used = Set(ModelId.allCases.map(\.dirName))
        let fm = FileManager.default
        for url in (try? fm.contentsOfDirectory(at: root, includingPropertiesForKeys: nil)) ?? [] where !used.contains(url.lastPathComponent) {
            try? fm.removeItem(at: url)
        }
    }

    /// Downloads the missing files, reporting progress from 0 to 1. A large file goes on from where an
    /// interrupted download stopped.
    func download(_ id: ModelId, progress: @escaping (Double) -> Void) async throws {
        let spec = id.spec
        let dir = dir(id)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let total = Double(spec.totalBytes)
        var done = spec.files.reduce(Int64(0)) { $0 + (Self.size(dir.appendingPathComponent($1.name)) == $1.size ? $1.size : 0) }
        for f in spec.files {
            let dst = dir.appendingPathComponent(f.name)
            if Self.size(dst) == f.size { continue }
            let tmp = dir.appendingPathComponent(f.name + ".part")
            if Self.size(tmp) >= f.size { try? FileManager.default.removeItem(at: tmp) }
            let before = done
            try await FileDownload.run(URL(string: "\(spec.base)/\(f.name)")!, to: tmp) { bytes in
                progress(Double(before + bytes) / total)
            }
            let got = Self.size(tmp)
            guard got == f.size else {
                if got > f.size { try? FileManager.default.removeItem(at: tmp) }
                throw OrtError(message: "Size mismatch for \(f.name): \(got) != \(f.size)")
            }
            try? FileManager.default.removeItem(at: dst)
            try FileManager.default.moveItem(at: tmp, to: dst)
            done += f.size
        }
    }
}

/// One file download with progress, written straight to `dest`. If `dest` already holds the start of
/// the file, only the rest is asked for.
private final class FileDownload: NSObject, URLSessionDataDelegate {
    private let dest: URL
    private let onBytes: (Int64) -> Void
    private var cont: CheckedContinuation<Void, Error>?
    private var failure: Error?
    private var file: FileHandle?
    private var written: Int64 = 0

    private init(dest: URL, onBytes: @escaping (Int64) -> Void) { self.dest = dest; self.onBytes = onBytes }

    static func run(_ url: URL, to dest: URL, onBytes: @escaping (Int64) -> Void) async throws {
        let d = FileDownload(dest: dest, onBytes: onBytes)
        let have = ((try? FileManager.default.attributesOfItem(atPath: dest.path))?[.size] as? NSNumber)?.int64Value ?? 0
        var request = URLRequest(url: url)
        if have > 0 { request.setValue("bytes=\(have)-", forHTTPHeaderField: "Range") }
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 30
        let session = URLSession(configuration: config, delegate: d, delegateQueue: nil)
        defer { session.finishTasksAndInvalidate() }
        try await withCheckedThrowingContinuation { (c: CheckedContinuation<Void, Error>) in
            d.cont = c
            session.dataTask(with: request).resume()
        }
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse,
                    completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        let fm = FileManager.default
        do {
            if code == 206 {
                // The server goes on from where the last try stopped.
                file = try FileHandle(forWritingTo: dest)
                written = try file!.seekToEnd().asInt64
            } else if code == 200 {
                try? fm.removeItem(at: dest)
                fm.createFile(atPath: dest.path, contents: nil)
                file = try FileHandle(forWritingTo: dest)
                written = 0
            } else {
                throw OrtError(message: "HTTP \(code) for \(dest.deletingPathExtension().lastPathComponent)")
            }
            onBytes(written)
            completionHandler(.allow)
        } catch {
            failure = error
            completionHandler(.cancel)
        }
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        do {
            try file?.write(contentsOf: data)
            written += Int64(data.count)
            onBytes(written)
        } catch {
            failure = error
            dataTask.cancel()
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        try? file?.close()
        if let e = failure ?? error { cont?.resume(throwing: e) } else { cont?.resume() }
        cont = nil
    }
}

private extension UInt64 {
    var asInt64: Int64 { Int64(self) }
}
