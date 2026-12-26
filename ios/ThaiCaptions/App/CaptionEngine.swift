import AVFoundation
import Foundation
import Observation

enum Status { case idle, loading, running, stopping, error }

struct CaptionState: Equatable {
    var status: Status = .idle
    var final = ""
    var partial = ""
    var elapsedSec = 0
    var lagMs = 0
    var error: String?
    /// True when the last session ended by itself after the silence timeout.
    var autoStopped = false
    /// Mic loudness for the level meter, 0 (≤ -60 dBFS) to 1 (0 dBFS).
    var level: Float = 0

    var busy: Bool { status == .running || status == .loading || status == .stopping }
    var idle: Bool { status == .idle || status == .error }
    var active: Bool { status == .running || status == .loading }
}

/// A Bool shared between threads.
final class AtomicFlag {
    private let lock = NSLock()
    private var value: Bool
    init(_ v: Bool = false) { value = v }
    func get() -> Bool { lock.lock(); defer { lock.unlock() }; return value }
    func set(_ v: Bool) { lock.lock(); value = v; lock.unlock() }
    /// Sets the value to `new` if it is `expected`; returns whether it did.
    func compareAndSet(_ expected: Bool, _ new: Bool) -> Bool {
        lock.lock(); defer { lock.unlock() }
        guard value == expected else { return false }
        value = new
        return true
    }
}

/// Audio pieces waiting to be recognised; its length is the lag behind live speech.
final class PieceQueue {
    private let cond = NSCondition()
    private var items: [[Float]] = []

    func put(_ x: [Float]) { cond.lock(); items.append(x); cond.signal(); cond.unlock() }

    func poll(timeout: TimeInterval) -> [Float]? {
        cond.lock(); defer { cond.unlock() }
        if items.isEmpty { _ = cond.wait(until: Date(timeIntervalSinceNow: timeout)) }
        return items.isEmpty ? nil : items.removeFirst()
    }

    var count: Int { cond.lock(); defer { cond.unlock() }; return items.count }
}

/// Mic → speech model → captions. Capture (the audio thread) and recognition (its own thread) are
/// joined by a queue, so a slow step never drops audio; the queue length is shown as lag.
@Observable
final class CaptionEngine {
    struct Config {
        var model: ModelId
        var inputUID: String?
        var voiceProcessing: Bool
        var threads: Int
        /// Use Core ML through the accelerator, for models that can.
        var accelerate: Bool
        var autoStopSec: Int
        var spaceAfterMs: Int
        var lineAfterMs: Int
    }

    static let pieceSamples = 1600 // 100 ms
    /// Starting again this soon after stopping keeps the text on screen and carries on with it.
    static let resumeSec: TimeInterval = 5
    /// The long press that stops captions (0.5 s) plus a margin, in samples. See StopNoise.
    static let pressWindow: Int64 = 12800

    /// Only changed on the main thread.
    private(set) var state = CaptionState()

    @ObservationIgnored private let modelsDir: URL
    @ObservationIgnored private let history: History
    @ObservationIgnored private let running = AtomicFlag()
    @ObservationIgnored private var workerAlive = false // main thread only
    @ObservationIgnored private var asr: Recognizer?    // worker thread only
    @ObservationIgnored private var asrKey: (ModelId, Int, Bool)?
    @ObservationIgnored private let accelerator: Accelerator

    /// The session that just ended, so starting again within `resumeSec` carries on with it.
    private struct Previous { let startedAt: Date; let durationSec: Int; let text: String; let endedAt: TimeInterval }
    @ObservationIgnored private let previousLock = NSLock()
    @ObservationIgnored private var previous: Previous?

    init(modelsDir: URL, history: History, accelerator: Accelerator) {
        self.modelsDir = modelsDir
        self.history = history
        self.accelerator = accelerator
        let nc = NotificationCenter.default
        // A phone call, Siri or an alarm takes the mic. (A mic plugged in or out is handled by MicCapture.)
        nc.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] n in
            let type = (n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt).flatMap(AVAudioSession.InterruptionType.init)
            if type == .began { self?.stop() }
        }
    }

    private static var now: TimeInterval { ProcessInfo.processInfo.systemUptime }

    func start(_ cfg: Config) {
        dispatchPrecondition(condition: .onQueue(.main))
        if workerAlive { return }
        running.set(true)
        workerAlive = true
        // A transcript deleted from the history must not come back, so then this is a new session.
        previousLock.lock()
        let resumed = previous.flatMap { Self.now - $0.endedAt <= Self.resumeSec && history.exists($0.startedAt) ? $0 : nil }
        previous = nil
        previousLock.unlock()
        state = CaptionState(status: .loading, final: resumed?.text ?? "", elapsedSec: resumed?.durationSec ?? 0)
        var cfg = cfg
        cfg.accelerate = cfg.accelerate && cfg.model.acceleratorCapable
        let t = Thread { [self] in run(resumed, cfg) }
        t.name = "captions"
        t.qualityOfService = .userInitiated
        t.stackSize = 4 << 20
        t.start()
    }

    /// The last session is still closing the microphone, so `start` would do nothing yet.
    var ending: Bool { !running.get() && workerAlive }

    #if DEBUG
    /// Shows a made-up state, for screenshots and SwiftUI previews.
    func preview(_ s: CaptionState) { state = s }
    #endif

    func stop() {
        if running.compareAndSet(true, false) { state.status = .stopping }
    }

    func clear() {
        if workerAlive { return }
        previousLock.lock(); previous = nil; previousLock.unlock()
        state = CaptionState()
    }

    /// Saves a finished session and remembers it in case captions start again right away.
    private func save(_ startedAt: Date, _ durationSec: Int, _ text: String) {
        history.save(startedAt: startedAt, durationSec: durationSec, text: text)
        previousLock.lock()
        previous = text.trimmed.isEmpty ? nil : Previous(startedAt: startedAt, durationSec: durationSec, text: text, endedAt: Self.now)
        previousLock.unlock()
    }

    private func onMain(_ f: @escaping (CaptionEngine) -> Void) {
        DispatchQueue.main.async { [self] in f(self) }
    }

    private func recognizer(_ cfg: Config) throws -> Recognizer {
        if let asr, let k = asrKey, k.0 == cfg.model, k.1 == cfg.threads, k.2 == cfg.accelerate { return asr }
        asr = nil
        let r = try cfg.model.create(modelsDir: modelsDir, threads: cfg.threads, accelerator: cfg.accelerate ? accelerator : nil)
        asr = r; asrKey = (cfg.model, cfg.threads, cfg.accelerate)
        return r
    }

    private func run(_ resumed: Previous?, _ cfg: Config) {
        let startedAt = resumed?.startedAt ?? Date()
        var mic: MicCapture?
        do {
            let engine = try recognizer(cfg)
            engine.reset()
            let queue = PieceQueue()
            mic = try MicCapture(inputUID: cfg.inputUID, voiceProcessing: cfg.voiceProcessing, queue: queue)
            let t0 = Self.now - Double(resumed?.durationSec ?? 0)
            // stop() may have been called while loading; don't overwrite its status.
            onMain { if $0.state.status == .loading { $0.state.status = .running } }
            let pipeline = CaptionPipeline(recognizer: engine, resumedText: resumed?.text, autoStopSec: cfg.autoStopSec,
                                           spaceAfterMs: cfg.spaceAfterMs, lineAfterMs: cfg.lineAfterMs, pressWindow: Self.pressWindow)
            var autoStopped = false
            while running.get() || mic!.isRunning || queue.count > 0 {
                // Once stopped, the last bit of audio still in the mic buffer goes into the queue.
                if !running.get() && mic!.isRunning { mic!.stop() }
                if let e = mic!.failure { throw e }
                guard let piece = queue.poll(timeout: 0.2) else { continue }
                let out = try pipeline.accept(piece)
                if out.silentTooLong && running.compareAndSet(true, false) { autoStopped = true }
                let elapsed = Int(Self.now - t0)
                let lag = queue.count * Self.pieceSamples * 1000 / CaptionPipeline.sampleRate
                let level = mic!.level
                onMain {
                    $0.state.final = out.final; $0.state.partial = out.partial
                    $0.state.elapsedSec = elapsed; $0.state.lagMs = lag; $0.state.level = level
                }
            }
            let text = try pipeline.finish()
            let dur = Int(Self.now - t0)
            save(startedAt, dur, text)
            onMain {
                $0.state.status = .idle; $0.state.final = text; $0.state.partial = ""; $0.state.lagMs = 0
                $0.state.level = 0; $0.state.elapsedSec = dur; $0.state.autoStopped = autoStopped
            }
        } catch {
            mic?.stop()
            let message = error.localizedDescription
            onMain { e in
                // Keep what was already captioned.
                let st = e.state
                let text = (st.final + st.partial).trimmedEnd
                e.save(startedAt, st.elapsedSec, text)
                e.state.status = .error; e.state.final = text; e.state.partial = ""; e.state.level = 0; e.state.error = message
            }
        }
        running.set(false)
        mic = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        onMain { $0.workerAlive = false }
    }
}

/// Records the chosen mic with AVAudioEngine and hands 100 ms pieces of 16 kHz mono audio to a queue.
final class MicCapture {
    struct OpenError: LocalizedError {
        var errorDescription: String? {
            (UserDefaults.standard.string(forKey: "language") == "en" ? Strings.en : Strings.th).micCouldNotOpen
        }
    }

    private let engine = AVAudioEngine()
    private let queue: PieceQueue
    private var converter: AVAudioConverter?
    private let target = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: 16000, channels: 1, interleaved: false)!
    private let lock = NSLock()
    private var pending: [Float] = []
    private var stopped = false
    private var levelValue: Float = 0
    private var failed: Error?
    private var observer: NSObjectProtocol?

    var isRunning: Bool { lock.lock(); defer { lock.unlock() }; return !stopped }
    var level: Float { lock.lock(); defer { lock.unlock() }; return levelValue }
    /// Set when the mic stopped working and could not be restarted.
    var failure: Error? { lock.lock(); defer { lock.unlock() }; return failed }

    init(inputUID: String?, voiceProcessing: Bool, queue: PieceQueue) throws {
        self.queue = queue
        let session = AVAudioSession.sharedInstance()
        // .measurement turns off the system's own speech processing, like Android's VOICE_RECOGNITION source.
        try session.setCategory(.playAndRecord, mode: voiceProcessing ? .voiceChat : .measurement,
                                options: [.allowBluetoothHFP, .defaultToSpeaker])
        try session.setActive(true)
        let inputs = session.availableInputs ?? []
        let port = inputs.first { $0.uid == inputUID } ?? inputs.first { $0.portType == .builtInMic }
        if let port { try? session.setPreferredInput(port) }
        if voiceProcessing { try engine.inputNode.setVoiceProcessingEnabled(true) }
        try startEngine()
        // The input format changes when a mic is plugged in or out, or a Bluetooth mic finishes
        // connecting; the engine has stopped by then, so it is started again with the new format.
        observer = NotificationCenter.default.addObserver(forName: .AVAudioEngineConfigurationChange, object: engine, queue: nil) { [weak self] _ in
            self?.restart()
        }
    }

    private func startEngine() throws {
        let input = engine.inputNode
        let fmt = input.outputFormat(forBus: 0)
        guard fmt.sampleRate > 0, fmt.channelCount > 0, let conv = AVAudioConverter(from: fmt, to: target) else { throw OpenError() }
        lock.lock(); converter = conv; lock.unlock()
        input.installTap(onBus: 0, bufferSize: 4096, format: fmt) { [weak self] buf, _ in self?.handle(buf) }
        engine.prepare()
        try engine.start()
    }

    private func restart() {
        guard isRunning else { return }
        engine.inputNode.removeTap(onBus: 0)
        engine.stop()
        do { try startEngine() } catch {
            lock.lock(); failed = error; lock.unlock()
        }
    }

    private func handle(_ buf: AVAudioPCMBuffer) {
        lock.lock()
        let conv = converter
        lock.unlock()
        guard let conv else { return }
        let cap = AVAudioFrameCount(Double(buf.frameLength) * 16000 / buf.format.sampleRate) + 32
        guard let out = AVAudioPCMBuffer(pcmFormat: target, frameCapacity: cap) else { return }
        var fed = false
        var err: NSError?
        conv.convert(to: out, error: &err) { _, status in
            if fed { status.pointee = .noDataNow; return nil }
            fed = true
            status.pointee = .haveData
            return buf
        }
        guard err == nil, out.frameLength > 0, let ch = out.floatChannelData else { return }
        let samples = UnsafeBufferPointer(start: ch[0], count: Int(out.frameLength))
        lock.lock(); defer { lock.unlock() }
        if stopped { return }
        pending.append(contentsOf: samples)
        let n = CaptionEngine.pieceSamples
        while pending.count >= n {
            let piece = Array(pending[0..<n])
            pending.removeFirst(n)
            var sum: Float = 0
            for x in piece { sum += x * x }
            let db = 10 * log10(Double(sum) / Double(n) + 1e-10)
            levelValue = Float(min(max((db + 60) / 60, 0), 1))
            queue.put(piece)
        }
    }

    /// Stops recording and passes on the audio that didn't fill a whole piece. Safe to call twice.
    func stop() {
        lock.lock()
        if stopped { lock.unlock(); return }
        stopped = true
        lock.unlock()
        if let observer { NotificationCenter.default.removeObserver(observer) }
        engine.inputNode.removeTap(onBus: 0)
        engine.stop()
        lock.lock()
        if !pending.isEmpty { queue.put(pending); pending = [] }
        levelValue = 0
        lock.unlock()
    }

    deinit { stop() }
}
