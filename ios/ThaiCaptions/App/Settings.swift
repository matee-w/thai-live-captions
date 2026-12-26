import Foundation
import Observation
import UIKit

enum CaptionTheme: String, CaseIterable { case dark = "DARK", highContrast = "HIGH_CONTRAST", light = "LIGHT" }

/// Typeface for caption text. SYSTEM is the phone's own Thai font; CUSTOM is a file the user imported.
enum CaptionFont: String, CaseIterable { case system = "SYSTEM", sarabun = "SARABUN", notoLooped = "NOTO_LOOPED", kanit = "KANIT", prompt = "PROMPT", custom = "CUSTOM" }

/// AUTO follows the device's own rotation lock.
enum OrientationSetting: String, CaseIterable { case auto = "AUTO", landscape = "LANDSCAPE", portrait = "PORTRAIT" }

/// App settings, saved in UserDefaults and observable from SwiftUI.
@Observable
final class Settings {
    @ObservationIgnored private let d = UserDefaults.standard

    static let fontRange: ClosedRange<Double> = 24...120
    /// Default caption size in points: large, but a phone needs a few words per line.
    static var defaultFont: Double { UIDevice.current.userInterfaceIdiom == .pad ? 60 : 44 }

    var fontSize: Double { didSet { d.set(fontSize, forKey: "fontSize") } }
    var theme: CaptionTheme { didSet { d.set(theme.rawValue, forKey: "theme") } }
    var split: Bool { didSet { d.set(split, forKey: "split") } }
    var language: String { didSet { d.set(language, forKey: "language") } }
    /// The chosen microphone's port UID; nil = the built-in mic.
    var inputUID: String? { didSet { d.set(inputUID, forKey: "inputUID") } }
    var voiceProcessing: Bool { didSet { d.set(voiceProcessing, forKey: "voiceProcessing") } }
    /// CPU cores for recognition; 0 = all of them.
    var threads: Int { didSet { d.set(threads, forKey: "threads") } }
    /// Use Core ML where it helps; see Accelerator.
    var accelerate: Bool { didSet { d.set(accelerate, forKey: "accelerate") } }
    var model: ModelId { didSet { d.set(model.rawValue, forKey: "model") } }
    /// Seconds without new speech before captions stop by themselves; 0 = never.
    var autoStopSec: Int { didSet { d.set(autoStopSec, forKey: "autoStopSec") } }
    /// Silence before a space, and before a new line, in the captions. 0 = off.
    var spaceAfterMs: Int { didSet { d.set(spaceAfterMs, forKey: "spaceAfterMs") } }
    var lineAfterMs: Int { didSet { d.set(lineAfterMs, forKey: "lineAfterMs") } }
    /// Minutes the screen stays awake after captions stop; 0 = sleep on the normal timeout right away.
    var screenOnAfterMin: Int { didSet { d.set(screenOnAfterMin, forKey: "screenOnAfterMin") } }
    var orientation: OrientationSetting { didSet { d.set(orientation.rawValue, forKey: "orientation") } }
    var autoStart: Bool { didSet { d.set(autoStart, forKey: "autoStart") } }
    var captionFont: CaptionFont { didSet { d.set(captionFont.rawValue, forKey: "captionFont") } }
    var customFontName: String? { didSet { d.set(customFontName, forKey: "customFontName") } }

    init() {
        d.register(defaults: [
            "fontSize": Self.defaultFont, "split": false, "language": "th", "voiceProcessing": false,
            "threads": 4, "accelerate": false, "autoStopSec": 10, "spaceAfterMs": 500, "lineAfterMs": 3000,
            "screenOnAfterMin": 5, "autoStart": false,
        ])
        fontSize = d.double(forKey: "fontSize")
        theme = CaptionTheme(rawValue: d.string(forKey: "theme") ?? "") ?? .dark
        split = d.bool(forKey: "split")
        language = d.string(forKey: "language") ?? "th"
        inputUID = d.string(forKey: "inputUID")
        voiceProcessing = d.bool(forKey: "voiceProcessing")
        threads = d.integer(forKey: "threads")
        accelerate = d.bool(forKey: "accelerate")
        model = ModelId(rawValue: d.string(forKey: "model") ?? "") ?? .visai
        autoStopSec = d.integer(forKey: "autoStopSec")
        spaceAfterMs = d.integer(forKey: "spaceAfterMs")
        lineAfterMs = d.integer(forKey: "lineAfterMs")
        screenOnAfterMin = d.integer(forKey: "screenOnAfterMin")
        orientation = OrientationSetting(rawValue: d.string(forKey: "orientation") ?? "") ?? .auto
        autoStart = d.bool(forKey: "autoStart")
        captionFont = CaptionFont(rawValue: d.string(forKey: "captionFont") ?? "") ?? .system
        customFontName = d.string(forKey: "customFontName")
    }

    var strings: Strings { language == "en" ? .en : .th }

    /// The number of threads to run recognition on.
    var threadCount: Int { threads > 0 ? threads : ProcessInfo.processInfo.activeProcessorCount }

    func changeFont(by delta: Double) { fontSize = min(max(fontSize + delta, Self.fontRange.lowerBound), Self.fontRange.upperBound) }
}
