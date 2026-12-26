// Shows one screen in an iPhone-sized Mac Catalyst window, saves a picture of it and quits, to check
// the layout without a device. Run by scripts/snapshots.sh (built with -D DEBUG for engine.preview).
//   SNAP=<scenario> OUT=<file.png> snapshots.app/Contents/MacOS/snapshots
import SwiftUI
import UIKit

let env = ProcessInfo.processInfo.environment
let scenario = env["SNAP"] ?? "running"
let outFile = URL(fileURLWithPath: env["OUT"] ?? "snap.png")
let landscape = scenario.contains("landscape")
let size = scenario.contains("tall") ? CGSize(width: 390, height: 2900) : scenario.contains("small") ? CGSize(width: 375, height: 667)
    : landscape ? CGSize(width: 844, height: 390) : CGSize(width: 390, height: 844)

let text = "สวัสดีครับ วันนี้อากาศดีมาก\nเราไปกินข้าวที่ร้านกาแฟกันไหม ร้านนี้"
let running = CaptionState(status: .running, final: text, partial: "กาแฟอร่อย", elapsedSec: 83, level: 0.7)

struct SnapApp: App {
    @State private var app = AppModel()
    var body: some Scene {
        WindowGroup { SnapRoot().environment(app) }
    }
}

struct SnapRoot: View {
    @Environment(AppModel.self) private var app
    @State private var ready = false

    var body: some View {
        let s = app.settings
        ZStack {
            captionColors(s.theme).background.ignoresSafeArea()
            if ready {
                switch scenario {
                case "settings", "settings-tall": SettingsScreen(onBack: {})
                case "history": HistoryScreen(onBack: {})
                case "setup": SetupScreen(id: .paxaInt8, onReady: {}, onCancel: {})
                default: CaptionScreen(onHistory: {}, onSettings: {})
                }
            }
        }
        .tint(captionColors(s.theme).accent)
        .preferredColorScheme(s.theme == .light ? .light : .dark)
        .onAppear(perform: setUp)
    }

    private func setUp() {
        let s = app.settings
        s.fontSize = 44; s.split = scenario.contains("split"); s.language = scenario.contains("-en") ? "en" : "th"
        s.theme = scenario.contains("light") ? .light : scenario.contains("hc") ? .highContrast : .dark
        s.captionFont = scenario.contains("noto") ? .notoLooped : .system
        s.orientation = .auto
        let e = app.engine
        switch scenario {
        case let x where x.hasPrefix("idle"): e.preview(CaptionState())
        case let x where x.hasPrefix("stopped"): e.preview(CaptionState(status: .idle, final: text, elapsedSec: 83, autoStopped: true))
        case let x where x.hasPrefix("loading"): e.preview(CaptionState(status: .loading))
        case let x where x.hasPrefix("lag"): e.preview(CaptionState(status: .running, final: "", elapsedSec: 3, lagMs: 2100, level: 0.2))
        case let x where x.hasPrefix("error"): e.preview(CaptionState(status: .error, final: text, error: "Microphone could not be opened"))
        case "history":
            app.history.save(startedAt: Date().addingTimeInterval(-3600), durationSec: 83, text: text)
            app.history.save(startedAt: Date().addingTimeInterval(-90000), durationSec: 245, text: "ขอบคุณมากครับ เจอกันพรุ่งนี้")
        default: e.preview(running)
        }
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return }
        scene.sizeRestrictions?.minimumSize = size
        scene.sizeRestrictions?.maximumSize = size
        ready = true
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.5) {
            guard let w = scene.windows.first else { exit(1) }
            let img = UIGraphicsImageRenderer(bounds: w.bounds).image { _ in _ = w.drawHierarchy(in: w.bounds, afterScreenUpdates: true) }
            try? img.pngData()?.write(to: outFile)
            if scenario == "history" { app.history.deleteAll() }
            exit(0)
        }
    }
}

SnapApp.main()
