import AVFoundation
import Observation
import SwiftUI
import UIKit

/// Everything the screens share, like the Android `App` class.
@Observable
final class AppModel {
    let settings = Settings()
    @ObservationIgnored let history: History
    @ObservationIgnored let models = ModelManager()
    @ObservationIgnored let fonts = FontStore()
    let accelerator = Accelerator()
    let engine: CaptionEngine

    /// Set by the widget, the Control Center button, Siri or the Action button; the caption screen
    /// starts captions and clears it.
    var startRequested = false

    /// The one instance, for App Intents, which run outside the view tree.
    static private(set) weak var shared: AppModel?

    init() {
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        history = History(dir: support.appendingPathComponent("sessions", isDirectory: true))
        history.prune()
        models.removeUnused()
        engine = CaptionEngine(modelsDir: models.root, history: history, accelerator: accelerator)
        Self.shared = self
    }

    var micAllowed: Bool { AVAudioApplication.shared.recordPermission == .granted }

    func startCaptions() {
        let s = settings
        engine.start(.init(model: s.model, inputUID: s.inputUID, voiceProcessing: s.voiceProcessing, threads: s.threadCount,
                           accelerate: s.accelerate, autoStopSec: s.autoStopSec, spaceAfterMs: s.spaceAfterMs, lineAfterMs: s.lineAfterMs))
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    /// Which orientations the app allows right now; see `applyOrientation`.
    static var mask: UIInterfaceOrientationMask = .all

    func application(_ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        Self.mask
    }
}

/// Locks or frees screen rotation (Settings and the toolbar's rotation lock button).
func applyOrientation(_ o: OrientationSetting) {
    let mask: UIInterfaceOrientationMask = switch o {
    case .auto: .all
    case .landscape: .landscape
    case .portrait: .portrait
    }
    AppDelegate.mask = mask
    for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
        scene.windows.first?.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
        if o != .auto { scene.requestGeometryUpdate(.iOS(interfaceOrientations: mask)) { _ in } }
    }
}

struct ThaiCaptionsApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @State private var app = AppModel()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(app)
        }
    }
}

struct RootView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.scenePhase) private var scenePhase
    @State private var modelReady = true
    @State private var sheet: Sheet?
    @State private var wasActive = false

    enum Sheet: String, Identifiable { case history, settings; var id: String { rawValue } }

    private struct AwakeKey: Equatable { let active: Bool; let minutes: Int }

    var body: some View {
        let settings = app.settings
        let colors = captionColors(settings.theme)
        ZStack {
            colors.background.ignoresSafeArea()
            if modelReady {
                CaptionScreen(onHistory: { sheet = .history }, onSettings: { sheet = .settings })
            } else {
                // Cancel goes back to another model that is already installed, if any.
                let fallback = ModelId.allCases.first { $0 != settings.model && app.models.isReady($0) }
                SetupScreen(id: settings.model, onReady: { modelReady = true },
                            onCancel: fallback.map { f in { settings.model = f } })
            }
        }
        .tint(colors.accent)
        .preferredColorScheme(settings.theme == .light ? .light : .dark)
        .environment(\.locale, settings.strings.locale)
        .fullScreenCover(item: $sheet) { s in
            Group {
                switch s {
                case .history: HistoryScreen(onBack: { sheet = nil })
                case .settings: SettingsScreen(onBack: { sheet = nil })
                }
            }
            .environment(app)
            .tint(colors.accent)
            .preferredColorScheme(settings.theme == .light ? .light : .dark)
            .environment(\.locale, settings.strings.locale)
        }
        .task(id: settings.model) { modelReady = app.models.isReady(settings.model) }
        // thaicaptions://start comes from the widget and the Control Center button.
        .onOpenURL { url in if url.scheme == "thaicaptions" && url.host == "start" { app.startRequested = true } }
        .onChange(of: app.startRequested, initial: true) { _, requested in
            guard requested else { return }
            // Without a model the download comes first, and starting by itself after that would be a surprise.
            if modelReady && app.models.isReady(settings.model) { sheet = nil } else { app.startRequested = false }
        }
        .onAppear { applyOrientation(settings.orientation) }
        .onChange(of: settings.orientation) { _, o in applyOrientation(o) }
        .onChange(of: scenePhase) { _, phase in
            switch phase {
            // Captions only run while the app is on screen.
            case .background: app.engine.stop()
            case .active: autoStart()
            default: break
            }
        }
        // Keeps the screen awake while captions run, and for a set time after they stop (Settings,
        // default 5 minutes) so the last words can still be read. Then the normal sleep timeout applies.
        .task(id: AwakeKey(active: app.engine.state.busy, minutes: settings.screenOnAfterMin)) {
            let key = AwakeKey(active: app.engine.state.busy, minutes: settings.screenOnAfterMin)
            if key.active {
                wasActive = true
                UIApplication.shared.isIdleTimerDisabled = true
            } else {
                if wasActive {
                    do { try await Task.sleep(for: .seconds(key.minutes * 60)) } catch { return }
                }
                UIApplication.shared.isIdleTimerDisabled = false
            }
        }
    }

    private func autoStart() {
        if !app.startRequested && app.settings.autoStart && app.micAllowed && app.models.isReady(app.settings.model) && app.engine.state.idle && sheet == nil {
            app.startCaptions()
        }
    }
}
