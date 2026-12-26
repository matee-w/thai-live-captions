// Runs a recogniser over a WAV file the way the app does: 100 ms pieces through CaptionPipeline.
// Built by scripts/check.sh as a Mac Catalyst command-line tool, to test the Swift port on a Mac.
//
//   transcribe <models dir> <visai|paxa|openthai> <file.wav> [threads] [coreml]
import AVFoundation
import Foundation

let args = CommandLine.arguments
guard args.count >= 4 else {
    print("usage: transcribe <models dir> <visai|paxa|openthai> <file.wav> [threads] [coreml]")
    exit(2)
}
let model: ModelId = ["paxa": .paxaInt8, "openthai": .openthaiEdge][args[2]] ?? .visai
let accelerator: Accelerator? = args.count > 5 && args[5] == "coreml" ? Accelerator(defaults: UserDefaults(suiteName: "transcribe")!) : nil
accelerator?.forget()
let threads = args.count > 4 ? Int(args[4]) ?? 2 : 2

func load16k(_ url: URL) throws -> [Float] {
    let file = try AVAudioFile(forReading: url)
    let target = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: 16000, channels: 1, interleaved: false)!
    let input = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(file.length))!
    try file.read(into: input)
    let conv = AVAudioConverter(from: file.processingFormat, to: target)!
    let out = AVAudioPCMBuffer(pcmFormat: target, frameCapacity: AVAudioFrameCount(Double(file.length) * 16000 / file.processingFormat.sampleRate) + 1024)!
    var fed = false
    var err: NSError?
    conv.convert(to: out, error: &err) { _, status in
        if fed { status.pointee = .endOfStream; return nil }
        fed = true; status.pointee = .haveData; return input
    }
    if let err { throw err }
    return Array(UnsafeBufferPointer(start: out.floatChannelData![0], count: Int(out.frameLength)))
}

do {
    let audio = try load16k(URL(fileURLWithPath: args[3]))
    let t0 = Date()
    let asr = try model.create(modelsDir: URL(fileURLWithPath: args[1]), threads: threads, accelerator: accelerator)
    if let a = accelerator { print("Core ML check: \(a.result)") }
    let loadSec = Date().timeIntervalSince(t0)
    asr.reset()
    let pipe = CaptionPipeline(recognizer: asr, resumedText: nil, autoStopSec: 0, spaceAfterMs: 500, lineAfterMs: 3000, pressWindow: 12800)
    let t1 = Date()
    var lastShown = ""
    var i = 0
    while i < audio.count {
        let piece = Array(audio[i..<min(i + 1600, audio.count)])
        let out = try pipe.accept(piece)
        let shown = out.final + "[" + out.partial + "]"
        if shown != lastShown { print(String(format: "%5.1fs  ", Double(i + piece.count) / 16000) + shown); lastShown = shown }
        i += 1600
    }
    let text = try pipe.finish()
    let runSec = Date().timeIntervalSince(t1)
    print("FINAL: \(text)")
    print(String(format: "load %.2fs · audio %.1fs · RTF %.3f (threads %d)", loadSec, Double(audio.count) / 16000, runSec / (Double(audio.count) / 16000), threads))
} catch {
    print("error: \(error.localizedDescription)")
    exit(1)
}
