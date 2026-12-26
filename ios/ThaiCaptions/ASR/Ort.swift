import COnnxRuntime
import Foundation

struct OrtError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
}

/// A thin Swift layer over the ONNX Runtime C API: sessions, tensors in, float arrays or tensors out.
enum Ort {
    static let api: OrtApi = OrtGetApiBase().pointee.GetApi(UInt32(ORT_API_VERSION))!.pointee

    static func check(_ status: OpaquePointer?) throws {
        guard let status else { return }
        let msg = String(cString: api.GetErrorMessage(status)!)
        api.ReleaseStatus(status)
        throw OrtError(message: msg)
    }

    static let env: OpaquePointer = {
        var e: OpaquePointer?
        try! check(api.CreateEnv(ORT_LOGGING_LEVEL_WARNING, "captions", &e))
        return e!
    }()

    static let allocator: UnsafeMutablePointer<OrtAllocator> = {
        var a: UnsafeMutablePointer<OrtAllocator>?
        try! check(api.GetAllocatorWithDefaultOptions(&a))
        return a!
    }()

    /// One output, converted to floats whatever its element type.
    struct Output {
        let data: [Float]
        let shape: [Int64]
    }

    /// A tensor owned by Swift: one made here (its data is copied in) or one that came out of a run.
    /// Values from a run can be passed straight into the next one, without copying.
    final class Value {
        let ptr: OpaquePointer

        init(owning ptr: OpaquePointer) { self.ptr = ptr }

        private convenience init<T>(_ data: [T], _ shape: [Int64], _ type: ONNXTensorElementDataType) throws {
            var v: OpaquePointer?
            try shape.withUnsafeBufferPointer { sp in
                try check(api.CreateTensorAsOrtValue(allocator, sp.baseAddress, shape.count, type, &v))
            }
            self.init(owning: v!)
            if !data.isEmpty {
                var p: UnsafeMutableRawPointer?
                try check(api.GetTensorMutableData(ptr, &p))
                data.withUnsafeBytes { src in p!.copyMemory(from: src.baseAddress!, byteCount: src.count) }
            }
        }

        deinit { api.ReleaseValue(ptr) }

        static func f32(_ data: [Float], _ shape: Int64...) throws -> Value { try Value(data, shape, ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT) }
        static func f32(_ data: [Float], shape: [Int64]) throws -> Value { try Value(data, shape, ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT) }
        static func i64(_ data: [Int64], _ shape: Int64...) throws -> Value { try Value(data, shape, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64) }
        static func i32(_ data: [Int32], _ shape: Int64...) throws -> Value { try Value(data, shape, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT32) }
        static func scalarI64(_ v: Int64) throws -> Value { try Value([v], [], ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64) }

        /// The contents as floats, with the shape.
        func read() throws -> Output {
            var info: OpaquePointer?
            try check(api.GetTensorTypeAndShape(ptr, &info))
            defer { api.ReleaseTensorTypeAndShapeInfo(info) }
            var type = ONNX_TENSOR_ELEMENT_DATA_TYPE_UNDEFINED
            try check(api.GetTensorElementType(info, &type))
            var n = 0
            try check(api.GetDimensionsCount(info, &n))
            var shape = [Int64](repeating: 0, count: n)
            try check(api.GetDimensions(info, &shape, n))
            var count = 0
            try check(api.GetTensorShapeElementCount(info, &count))
            if count == 0 { return Output(data: [], shape: shape) }
            var p: UnsafeMutableRawPointer?
            try check(api.GetTensorMutableData(ptr, &p))
            let data: [Float]
            switch type {
            case ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT:
                data = Array(UnsafeBufferPointer(start: p!.assumingMemoryBound(to: Float.self), count: count))
            case ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64:
                data = UnsafeBufferPointer(start: p!.assumingMemoryBound(to: Int64.self), count: count).map { Float($0) }
            case ONNX_TENSOR_ELEMENT_DATA_TYPE_INT32:
                data = UnsafeBufferPointer(start: p!.assumingMemoryBound(to: Int32.self), count: count).map { Float($0) }
            default:
                data = []
            }
            return Output(data: data, shape: shape)
        }

        /// The contents of an int64 tensor.
        func int64s() throws -> [Int64] {
            var info: OpaquePointer?
            try check(api.GetTensorTypeAndShape(ptr, &info))
            var count = 0
            let status = api.GetTensorShapeElementCount(info, &count)
            api.ReleaseTensorTypeAndShapeInfo(info)
            try check(status)
            if count == 0 { return [] }
            var p: UnsafeMutableRawPointer?
            try check(api.GetTensorMutableData(ptr, &p))
            return Array(UnsafeBufferPointer(start: p!.assumingMemoryBound(to: Int64.self), count: count))
        }
    }

    /// Models compiled for Core ML, kept between starts. iOS may clear it when space runs low.
    static let coreMLCache = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("coreml", isDirectory: true)

    /// Where a session runs: ONNX Runtime's own CPU code, or Core ML (Neural Engine, GPU or CPU, as
    /// Core ML decides) with the given open input sizes fixed, as Core ML needs for most of its speed.
    enum Device {
        case cpu
        case coreML(dims: [String: Int64])
    }

    final class Session {
        private let ptr: OpaquePointer
        let inputNames: [String]
        let outputNames: [String]

        init(_ url: URL, threads: Int, device: Device = .cpu) throws {
            guard FileManager.default.fileExists(atPath: url.path) else { throw OrtError(message: "Missing model file: \(url.lastPathComponent)") }
            var opts: OpaquePointer?
            try check(api.CreateSessionOptions(&opts))
            defer { api.ReleaseSessionOptions(opts) }
            try check(api.SetIntraOpNumThreads(opts, Int32(threads)))
            try check(api.SetInterOpNumThreads(opts, 1))
            try check(api.SetSessionGraphOptimizationLevel(opts, ORT_ENABLE_ALL))
            if case .coreML(let dims) = device {
                for (name, size) in dims { try check(api.AddFreeDimensionOverrideByName(opts, name, size)) }
                // What Core ML cannot do stays with ONNX Runtime's CPU code. Compiling the model for Core ML
                // takes long, so the result is kept for the next start.
                try? FileManager.default.createDirectory(at: coreMLCache, withIntermediateDirectories: true)
                let keys = ["ModelFormat", "MLComputeUnits", "ModelCacheDirectory"], values = ["MLProgram", "ALL", coreMLCache.path]
                try withCStrings(keys) { k in
                    try withCStrings(values) { v in
                        try check(api.SessionOptionsAppendExecutionProvider(opts, "CoreML", k, v, keys.count))
                    }
                }
            }
            var s: OpaquePointer?
            try check(api.CreateSession(env, url.path, opts, &s))
            ptr = s!

            func names(_ count: (OpaquePointer?, UnsafeMutablePointer<Int>?) -> OpaquePointer?,
                       _ name: (OpaquePointer?, Int, UnsafeMutablePointer<OrtAllocator>?, UnsafeMutablePointer<UnsafeMutablePointer<CChar>?>?) -> OpaquePointer?) throws -> [String] {
                var n = 0
                try check(count(s, &n))
                return try (0..<n).map { i in
                    var c: UnsafeMutablePointer<CChar>?
                    try check(name(s, i, allocator, &c))
                    defer { _ = api.AllocatorFree(allocator, c) }
                    return String(cString: c!)
                }
            }
            inputNames = try names(api.SessionGetInputCount, api.SessionGetInputName)
            outputNames = try names(api.SessionGetOutputCount, api.SessionGetOutputName)
        }

        deinit { api.ReleaseSession(ptr) }

        /// The declared shape of an input, with unknown dimensions set to 1.
        func inputShape(_ name: String) throws -> [Int64] {
            guard let i = inputNames.firstIndex(of: name) else { throw OrtError(message: "No input named \(name)") }
            var ti: OpaquePointer?
            try check(api.SessionGetInputTypeInfo(ptr, i, &ti))
            defer { api.ReleaseTypeInfo(ti) }
            var tsi: OpaquePointer?
            try check(api.CastTypeInfoToTensorInfo(ti, &tsi))
            var n = 0
            try check(api.GetDimensionsCount(tsi, &n))
            var dims = [Int64](repeating: 0, count: n)
            try check(api.GetDimensions(tsi, &dims, n))
            return dims.map { $0 < 0 ? 1 : $0 }
        }

        /// Runs the model and returns every output as a tensor, by name.
        func runValues(_ inputs: [(String, Value)]) throws -> [String: Value] {
            var outValues = [OpaquePointer?](repeating: nil, count: outputNames.count)
            try withCStrings(inputs.map(\.0)) { inC in
                try withCStrings(outputNames) { outC in
                    let inValues: [OpaquePointer?] = inputs.map { $0.1.ptr }
                    try check(api.Run(ptr, nil, inC, inValues, inputs.count, outC, outputNames.count, &outValues))
                }
            }
            var out: [String: Value] = [:]
            for (i, v) in outValues.enumerated() { if let v { out[outputNames[i]] = Value(owning: v) } }
            return out
        }

        /// Runs the model and copies every output (in the model's order) to a float array.
        func run(_ inputs: [(String, Value)]) throws -> [Output] {
            let out = try runValues(inputs)
            return try outputNames.map { name in
                guard let v = out[name] else { throw OrtError(message: "No output \(name)") }
                return try v.read()
            }
        }
    }

    /// Calls `body` with the strings as an array of C strings, valid only during the call.
    private static func withCStrings<R>(_ strings: [String], _ body: ([UnsafePointer<CChar>?]) throws -> R) rethrows -> R {
        let copies = strings.map { strdup($0) }
        defer { copies.forEach { free($0) } }
        return try body(copies.map { UnsafePointer($0) })
    }
}
