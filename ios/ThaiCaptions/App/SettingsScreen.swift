import SwiftUI
import UniformTypeIdentifiers

struct SettingsScreen: View {
    @Environment(AppModel.self) private var app
    let onBack: () -> Void
    @State private var importing = false
    @State private var importFailed = false

    var body: some View {
        @Bindable var settings = app.settings
        let s = settings.strings
        let models = app.models
        NavigationStack {
            Form {
                Section {
                    // An inline picker shows its choices as rows only when it is directly in the section.
                    Picker(s.model, selection: $settings.model) {
                        ForEach(ModelId.allCases) { id in
                            Text(models.isReady(id) ? s.modelName(id) : "\(s.modelName(id)) · \(s.needsDownload(models.sizeMB(id)))").tag(id)
                        }
                    }
                    .pickerStyle(.inline)
                    Text(s.modelDesc).font(.footnote).foregroundStyle(.secondary)
                    Described(s.voiceProcessingDesc) { Toggle(s.voiceProcessing, isOn: $settings.voiceProcessing) }
                } header: { GroupTitle(s.groupSpeech) }

                Section {
                    Described(s.autoStartDesc) { Toggle(s.autoStart, isOn: $settings.autoStart) }
                    Described(s.autoStopDesc) {
                        Picker(s.autoStop, selection: $settings.autoStopSec) {
                            Text(s.off).tag(0)
                            ForEach([5, 10, 20, 30], id: \.self) { Text(s.seconds($0)).tag($0) }
                        }
                    }
                    Described(s.screenOnAfterDesc) {
                        Picker(s.screenOnAfter, selection: $settings.screenOnAfterMin) {
                            Text(s.off).tag(0)
                            ForEach([1, 2, 5, 10, 30], id: \.self) { Text(s.minutes($0)).tag($0) }
                        }
                    }
                    Described(s.quickStartDesc) { Text(s.quickStart) }
                } header: { GroupTitle(s.groupStartStop) }

                Section {
                    Described(s.captionFontDesc) {
                        Picker(s.captionFont, selection: $settings.captionFont) {
                            Text(s.fontSystem).tag(CaptionFont.system)
                            Text(s.fontSarabun).tag(CaptionFont.sarabun)
                            Text(s.fontNotoLooped).tag(CaptionFont.notoLooped)
                            Text(s.fontKanit).tag(CaptionFont.kanit)
                            Text(s.fontPrompt).tag(CaptionFont.prompt)
                            if app.fonts.exists { Text(settings.customFontName ?? "font").tag(CaptionFont.custom) }
                        }
                    }
                    Button(s.fontImport) { importing = true }
                    VStack(alignment: .leading, spacing: 8) {
                        Text(s.fontSize)
                        HStack {
                            Slider(value: $settings.fontSize, in: Settings.fontRange, step: 1)
                            Text("\(Int(settings.fontSize))").monospacedDigit().frame(minWidth: 36)
                        }
                        // Live preview in the chosen font and size.
                        Text(s.fontPreview)
                            .font(captionFont(settings.captionFont, size: settings.fontSize, fonts: app.fonts))
                            .lineSpacing(settings.fontSize * 0.25)
                    }
                    VStack(alignment: .leading, spacing: 8) {
                        Text(s.theme)
                        Picker(s.theme, selection: $settings.theme) {
                            Text(s.themeDark).tag(CaptionTheme.dark)
                            Text(s.themeHC).tag(CaptionTheme.highContrast)
                            Text(s.themeLight).tag(CaptionTheme.light)
                        }
                        .pickerStyle(.segmented).labelsHidden()
                    }
                    Described(s.spaceAfterDesc) {
                        Picker(s.spaceAfter, selection: $settings.spaceAfterMs) {
                            Text(s.off).tag(0)
                            Text(s.secondsText("0.5")).tag(500)
                            Text(s.seconds(1)).tag(1000)
                            Text(s.secondsText("1.5")).tag(1500)
                            Text(s.seconds(2)).tag(2000)
                        }
                    }
                    Described(s.lineAfterDesc) {
                        Picker(s.lineAfter, selection: $settings.lineAfterMs) {
                            Text(s.off).tag(0)
                            ForEach([2, 3, 4, 5, 8], id: \.self) { Text(s.seconds($0)).tag($0 * 1000) }
                        }
                    }
                } header: { GroupTitle(s.groupText) }

                Section {
                    Described(s.orientationDesc) {
                        Picker(s.orientation, selection: $settings.orientation) {
                            Text(s.orientationAuto).tag(OrientationSetting.auto)
                            Text(s.orientationLandscape).tag(OrientationSetting.landscape)
                            Text(s.orientationPortrait).tag(OrientationSetting.portrait)
                        }
                    }
                    VStack(alignment: .leading, spacing: 8) {
                        Text(s.language)
                        Picker(s.language, selection: $settings.language) {
                            Text("ไทย").tag("th")
                            Text("English").tag("en")
                        }
                        .pickerStyle(.segmented).labelsHidden()
                    }
                } header: { GroupTitle(s.groupApp) }

                Section {
                    Described(s.threadsDesc) {
                        VStack(alignment: .leading, spacing: 8) {
                            Text(s.threads)
                            let cores = ProcessInfo.processInfo.activeProcessorCount
                            Picker(s.threads, selection: $settings.threads) {
                                ForEach([2, 4, 6].filter { $0 < cores || $0 == settings.threads }, id: \.self) { Text("\($0)").tag($0) }
                                Text(s.threadsAll(cores)).tag(0)
                            }
                            .pickerStyle(.segmented).labelsHidden()
                        }
                    }
                    Described(s.acceleratorDesc) {
                        Toggle(s.accelerator, isOn: Binding(get: { settings.accelerate }, set: { on in
                            if on { app.accelerator.forget() }
                            settings.accelerate = on
                        }))
                    }
                    if settings.accelerate { Text(acceleratorStatus(s)).font(.callout) }
                } header: { GroupTitle(s.groupPerformance) }

                Section {
                    Text(s.designedBy("Matee Witawasiri"))
                    VStack(alignment: .leading, spacing: 4) {
                        Text(s.version(AppInfo.version))
                        if let date = AppInfo.releaseDate { Text(s.released(date.formatted(Date.FormatStyle(date: .long, time: .omitted).locale(s.locale)))).font(.callout) }
                    }
                    Text(s.aboutText).font(.footnote)
                } header: { GroupTitle(s.about) }
            }
            .navigationTitle(s.settings)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .topBarLeading) { Button(s.done, action: onBack) } }
            .fileImporter(isPresented: $importing, allowedContentTypes: [.font, UTType("public.truetype-ttf-font"), UTType("public.opentype-font")].compactMap { $0 }) { result in
                guard case .success(let url) = result else { return }
                if let name = app.fonts.importFont(from: url) {
                    settings.customFontName = name
                    settings.captionFont = .custom
                } else {
                    importFailed = true
                }
            }
            .alert(s.fontImportFailed, isPresented: $importFailed) { Button("OK") {} }
        }
    }

    private func acceleratorStatus(_ s: Strings) -> String {
        let r = app.accelerator.result
        if !app.settings.model.acceleratorCapable { return s.acceleratorNotForModel }
        switch r.outcome {
        case .untested: return s.acceleratorUntested
        case .accelerated: return s.acceleratorInUse(r.fastMs, r.cpuMs)
        case .slower: return s.acceleratorSlower(r.fastMs, r.cpuMs)
        case .failed: return s.acceleratorFailed
        }
    }
}

/// A group of related settings gets a heading of its own, larger than the system's section headers.
private struct GroupTitle: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        Text(text).font(.title3.bold()).foregroundStyle(.primary).textCase(nil)
            .accessibilityAddTraits(.isHeader)
    }
}

/// A setting with its explanation underneath.
private struct Described<Content: View>: View {
    let description: String
    @ViewBuilder let content: Content
    init(_ description: String, @ViewBuilder content: () -> Content) { self.description = description; self.content = content() }
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            content
            Text(description).font(.footnote).foregroundStyle(.secondary)
        }
    }
}

/// Version and release date from Info.plist.
enum AppInfo {
    static var version: String { Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?" }
    /// The day this version is published (Info.plist `ReleaseDate`, yyyy-MM-dd).
    static var releaseDate: Date? {
        guard let s = Bundle.main.object(forInfoDictionaryKey: "ReleaseDate") as? String else { return nil }
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f.date(from: s)
    }
}
