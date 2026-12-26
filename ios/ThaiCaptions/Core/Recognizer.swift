import Foundation

/// Finalised text plus provisional text that may still change.
struct Caption: Equatable {
    var final: String
    var partial: String
}

/// `samples` without a word at `pos` (in scalars) in the final text, up to `behind` samples before the newest audio.
struct Gap: Equatable {
    let pos: Int
    let samples: Int64
    let behind: Int64
}

/// A streaming recognizer fed with 16 kHz mono audio of any length.
protocol Recognizer: AnyObject {
    func reset()
    func accept(_ samples: [Float]) throws -> Caption
    /// Samples since the last recognised word ended, or nil if the model has no word times.
    var silence: Int64? { get }
    /// Samples received that no text reflects yet, beyond the model's normal delay.
    var undecoded: Int64 { get }
    /// Silences between words finalised by the last `accept`, for models that finalise several words at once.
    var gaps: [Gap] { get }
    /// If nobody has spoken for `min` samples, finalises all text and returns it; otherwise nil.
    func confirmSilence(_ min: Int64) throws -> Caption?
    /// Flush the tail and return the complete final text.
    func finish() throws -> String
}

enum ModelId: String, CaseIterable, Identifiable {
    case visai = "VISAI"
    case paxaInt8 = "PAXA_INT8"
    case openthaiEdge = "OPENTHAI_EDGE"

    var id: String { rawValue }

    var dirName: String {
        switch self {
        case .visai: return "visai"
        case .paxaInt8: return "paxa"
        case .openthaiEdge: return "openthai-edge"
        }
    }

    /// Whether Core ML can take over any real work; see Accelerator.
    var acceleratorCapable: Bool { self == .openthaiEdge }

    /// Model files with their exact sizes. Licences are listed in Settings, About.
    var spec: ModelSpec {
        switch self {
        case .paxaInt8:
            return ModelSpec(
                base: "https://huggingface.co/pythainlp/pythaiasr-paxa-poopeyasr-50m-onnx/resolve/main",
                files: [
                    ("config.json", 1_109),
                    ("front.fp32.onnx", 1_615_657),
                    ("pos.fp32.onnx", 1_146_067),
                    ("cut.fp32.onnx", 5_254_751),
                    ("frame_encoder.int8.onnx", 14_459_287),
                    ("syllable_reader.int8.onnx", 34_775_520),
                ])
        case .openthaiEdge:
            return ModelSpec(
                base: "https://huggingface.co/iapp/OpenThai2.1-ASR-Edge-20261205/resolve/3791e157165e9f72d1c7010858de5228203be860/onnx",
                files: [
                    ("tokenizer.model", 41_929),
                    ("decoder_joint.onnx", 25_941_828),
                    ("encoder.onnx", 115_283_854),
                ])
        case .visai:
            return ModelSpec(
                base: "https://huggingface.co/pythainlp/pythaiasr-visai-openspeech-streaming-flash-preview-onnx/resolve/b35abbf0f09cd01d791ca58be16138ba3caad6d6",
                files: [
                    ("tokenizer.model", 437_113),
                    ("frontend.fp32.onnx", 1_147_710),
                    ("encoder_chunk_c14.int8.onnx", 266_346_058),
                ])
        }
    }
}

struct ModelSpec {
    let base: String
    let files: [(name: String, size: Int64)]
    var totalBytes: Int64 { files.reduce(0) { $0 + $1.size } }
}

extension Recognizer {
    var silence: Int64? { nil }
    var undecoded: Int64 { 0 }
    var gaps: [Gap] { [] }
}
