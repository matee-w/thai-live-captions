import AppIntents

/// "Start live captions" for Siri, Shortcuts and the Action button: opens the app and starts captions.
struct StartCaptionsIntent: AppIntent {
    static let title: LocalizedStringResource = "Start live captions"
    static let description = IntentDescription("Opens Live Captions and starts listening.")
    static let openAppWhenRun = true

    @MainActor
    func perform() async throws -> some IntentResult {
        AppModel.shared?.startRequested = true
        return .result()
    }
}

struct CaptionShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: StartCaptionsIntent(),
                    phrases: ["Start \(.applicationName)", "Start captions in \(.applicationName)"],
                    shortTitle: "Start captions", systemImageName: "captions.bubble")
    }
}
