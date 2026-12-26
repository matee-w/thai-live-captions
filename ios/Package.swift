// swift-tools-version:5.9
// Unit tests for the platform-independent caption logic (no ONNX Runtime, no UI): `swift test`.
// The app itself is built from ThaiCaptions.xcodeproj.
import PackageDescription

let package = Package(
    name: "CaptionsCore",
    platforms: [.macOS(.v13), .iOS(.v17)],
    targets: [
        .target(name: "CaptionsCore", path: "ThaiCaptions/Core"),
        .testTarget(name: "CoreTests", dependencies: ["CaptionsCore"], path: "Tests/CoreTests"),
    ]
)
