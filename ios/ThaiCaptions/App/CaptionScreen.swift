import AVFoundation
import SwiftUI
import UIKit

/// How long after a drag the captions go back to following the newest line.
private let resumeFollowSec = 5.0

/// Captions with one gesture model: tap anywhere to start, press and hold anywhere to stop.
/// A stray tap while running only reminds you how to stop, so it can't end a conversation by accident.
/// A status bar shows what the app is doing: under the toolbar in portrait, inside it in landscape,
/// where height is scarce.
struct CaptionScreen: View {
    @Environment(AppModel.self) private var app
    let onHistory: () -> Void
    let onSettings: () -> Void

    @State private var permissionDenied = false
    @State private var holdHint = 0
    @State private var lastLongPress = Date.distantPast

    var body: some View {
        let settings = app.settings
        let state = app.engine.state
        let colors = captionColors(settings.theme)
        let font = captionFont(settings.captionFont, size: settings.fontSize, fonts: app.fonts)
        GeometryReader { geo in
            let landscape = geo.size.width > geo.size.height
            VStack(spacing: 0) {
                if settings.split {
                    pane(state, font, colors).rotationEffect(.degrees(180))
                    controls(state, landscape: landscape, width: geo.size.width)
                    pane(state, font, colors)
                } else {
                    controls(state, landscape: landscape, width: geo.size.width)
                    pane(state, font, colors)
                }
            }
        }
        // From the widget, Control Center, Siri or the Action button.
        .task(id: app.startRequested) {
            guard app.startRequested else { return }
            while app.engine.ending { try? await Task.sleep(for: .milliseconds(50)) }
            app.startRequested = false
            if app.engine.state.idle { start() }
        }
        .task(id: holdHint) {
            guard holdHint > 0 else { return }
            do { try await Task.sleep(for: .seconds(2.5)) } catch { return }
            holdHint = 0
        }
    }

    private func pane(_ state: CaptionState, _ font: Font, _ colors: CaptionColors) -> some View {
        CaptionPane(state: state, fontSize: app.settings.fontSize, font: font, colors: colors, s: app.settings.strings)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .modifier(gestures(state))
    }

    @ViewBuilder
    private func controls(_ state: CaptionState, landscape: Bool, width: CGFloat) -> some View {
        let s = app.settings.strings
        if landscape {
            // Mic, status and buttons in one row.
            HStack(spacing: 8) {
                MicPicker(enabled: !state.busy, iconOnly: true)
                StatusBar(state: state, autoStopSec: app.settings.autoStopSec, permissionDenied: permissionDenied,
                          holdHint: holdHint > 0, merged: true, showLevel: width >= 700, s: s)
                    .modifier(gestures(state))
                ToolbarButtons(state: state, onHistory: onHistory, onSettings: onSettings, landscape: true)
            }
            .padding(.horizontal, 8).padding(.vertical, 4)
            .background(captionColors(app.settings.theme).surface)
        } else {
            VStack(spacing: 0) {
                HStack(spacing: 6) {
                    MicPicker(enabled: !state.busy, iconOnly: width < 430)
                    Spacer(minLength: 0)
                    ToolbarButtons(state: state, onHistory: onHistory, onSettings: onSettings, landscape: false)
                }
                .padding(.horizontal, 8).padding(.vertical, 4)
                .background(captionColors(app.settings.theme).surface)
                StatusBar(state: state, autoStopSec: app.settings.autoStopSec, permissionDenied: permissionDenied,
                          holdHint: holdHint > 0, merged: false, shortNote: width < 600, showLevel: true, s: s)
                    .modifier(gestures(state))
            }
        }
    }

    private func gestures(_ state: CaptionState) -> CaptionGestures {
        CaptionGestures(state: state, s: app.settings.strings,
                        onTap: {
                            // The finger that ends a long press must not start captions again.
                            guard Date().timeIntervalSince(lastLongPress) > 0.6 else { return }
                            if state.idle { start() } else if state.active { holdHint += 1 }
                        },
                        onLongPress: {
                            guard state.active else { return }
                            lastLongPress = Date()
                            // Stop first, so the mic does not record the vibration.
                            app.engine.stop()
                            UIImpactFeedbackGenerator(style: .heavy).impactOccurred()
                        })
    }

    private func start() {
        permissionDenied = false
        switch AVAudioApplication.shared.recordPermission {
        case .granted: app.startCaptions()
        case .undetermined:
            AVAudioApplication.requestRecordPermission { ok in
                DispatchQueue.main.async {
                    permissionDenied = !ok
                    if ok { app.startCaptions() }
                }
            }
        default: permissionDenied = true
        }
    }
}

/// Tap to start (or, while running, to show how to stop); press and hold to stop.
/// Added alongside scrolling, so dragging the captions still scrolls them.
struct CaptionGestures: ViewModifier {
    let state: CaptionState
    let s: Strings
    let onTap: () -> Void
    let onLongPress: () -> Void

    func body(content: Content) -> some View {
        content
            .contentShape(Rectangle())
            .simultaneousGesture(TapGesture().onEnded(onTap))
            .simultaneousGesture(LongPressGesture(minimumDuration: 0.5).onEnded { _ in onLongPress() })
            .accessibilityAddTraits(.isButton)
            .accessibilityAction(named: state.idle ? s.start : s.stop) { if state.idle { onTap() } else { onLongPress() } }
    }
}

/// `merged` is the smaller, rounded version that sits inside the landscape toolbar.
struct StatusBar: View {
    let state: CaptionState
    let autoStopSec: Int
    let permissionDenied: Bool
    let holdHint: Bool
    let merged: Bool
    var shortNote = false
    let showLevel: Bool
    let s: Strings

    var body: some View {
        let titleSize: CGFloat = merged ? 17 : 21
        let noteSize: CGFloat = merged ? 13 : 16
        let time = String(format: "%d:%02d", state.elapsedSec / 60, state.elapsedSec % 60)
        let lagging = state.status == .running && state.lagMs > 1500
        let bg: Color = permissionDenied || state.status == .error ? Bar.error
            : state.status == .loading ? Bar.loading
            : state.status == .running ? Bar.listening : Bar.idle
        let fg: Color = state.status == .loading ? .black : .white

        HStack(spacing: merged ? 8 : 12) {
            // Left: what is happening now.
            Group {
                if permissionDenied {
                    title(s.micPermission, fg, titleSize)
                } else if state.status == .error {
                    title(s.error(state.error ?? ""), fg, titleSize)
                } else if state.status == .loading {
                    ProgressView().tint(fg)
                    title(s.loading, fg, titleSize)
                } else if state.status == .stopping {
                    title(s.stopping, fg, titleSize)
                } else if state.status == .running {
                    PulsingDot()
                    title(s.statusListening, fg, titleSize).layoutPriority(1)
                    // Hidden from VoiceOver, which would otherwise read the row again every second.
                    Text(time).font(.system(size: titleSize).monospacedDigit()).foregroundStyle(fg).lineLimit(1).accessibilityHidden(true)
                    if showLevel { LevelMeter(level: state.level) }
                } else {
                    Image(systemName: "mic.fill").font(.system(size: titleSize)).foregroundStyle(fg)
                    title(s.tapAnywhere, fg, titleSize)
                }
            }
            Spacer(minLength: 4)
            // Right: how to stop, or why it stopped.
            if let (note, color) = note(lagging: lagging, time: time, fg: fg) {
                Text(note)
                    .font(.system(size: holdHint && !merged ? 18 : noteSize, weight: holdHint ? .bold : .regular))
                    .foregroundStyle(color)
                    .multilineTextAlignment(.trailing)
                    .lineLimit(2)
                    .minimumScaleFactor(0.8)
                    .frame(maxWidth: merged ? 200 : 220, alignment: .trailing)
            }
        }
        .padding(.horizontal, merged ? 12 : 16)
        .padding(.vertical, merged ? 4 : 8)
        .frame(maxWidth: .infinity, minHeight: merged ? 44 : 60)
        .background(bg)
        .clipShape(RoundedRectangle(cornerRadius: merged ? 12 : 0))
        .animation(.easeInOut(duration: 0.3), value: bg)
        .accessibilityElement(children: .combine)
    }

    private func title(_ text: String, _ color: Color, _ size: CGFloat) -> some View {
        Text(text).font(.system(size: size, weight: .semibold)).foregroundStyle(color).lineLimit(2).minimumScaleFactor(0.8)
    }

    private func note(lagging: Bool, time: String, fg: Color) -> (String, Color)? {
        if lagging { return (s.lagWarning(Double(state.lagMs) / 1000), Bar.amber) }
        switch state.status {
        case .running: return holdHint ? (s.holdToStopHint, Bar.amber) : (s.holdToStop, fg.opacity(0.85))
        case .error: return (s.tapToRetry, fg)
        case .idle where state.autoStopped: return (merged || shortNote ? s.autoStoppedShort : s.autoStopped(autoStopSec), Bar.amber)
        case .idle where state.elapsedSec > 0: return (s.stoppedAfter(time), fg.opacity(0.7))
        default: return nil
        }
    }
}

private struct PulsingDot: View {
    @State private var dim = false
    var body: some View {
        Circle().fill(Color(hex: 0xFF5252)).frame(width: 14, height: 14)
            .opacity(dim ? 0.25 : 1)
            .onAppear { withAnimation(.easeInOut(duration: 0.8).repeatForever(autoreverses: true)) { dim = true } }
    }
}

/// Five bars that light up with loudness, so you can see the mic is hearing something.
private struct LevelMeter: View {
    let level: Float
    var body: some View {
        HStack(alignment: .bottom, spacing: 3) {
            ForEach(0..<5, id: \.self) { i in
                RoundedRectangle(cornerRadius: 2)
                    .fill(level > 0.25 + Float(i) * 0.13 ? Color.white : Color.white.opacity(0.25))
                    .frame(width: 6, height: CGFloat(8 + i * 4))
            }
        }
        .animation(.linear(duration: 0.12), value: level)
        .accessibilityHidden(true)
    }
}

/// Icon buttons: clear, text size, split view, history, rotation lock, settings.
private struct ToolbarButtons: View {
    @Environment(AppModel.self) private var app
    let state: CaptionState
    let onHistory: () -> Void
    let onSettings: () -> Void
    let landscape: Bool

    var body: some View {
        let settings = app.settings
        let s = settings.strings
        let enabled = !state.busy
        HStack(spacing: 2) {
            // First, so the other buttons stay where they are when it comes and goes.
            if enabled && !state.final.isEmpty {
                IconButton(system: "eraser", label: s.clear) { app.engine.clear() }
            }
            IconButton(system: "textformat.size.smaller", label: s.fontSmaller) { settings.changeFont(by: -6) }
            IconButton(system: "textformat.size.larger", label: s.fontLarger) { settings.changeFont(by: 6) }
            IconButton(system: "rectangle.split.1x2", label: s.splitView, on: settings.split) { settings.split.toggle() }
            IconButton(system: "clock.arrow.circlepath", label: s.history, action: onHistory).disabled(!enabled)
            RotationLockButton(landscape: landscape)
            IconButton(system: "gearshape", label: s.settings, action: onSettings).disabled(!enabled)
        }
    }
}

private struct IconButton: View {
    let system: String
    let label: String
    var on = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: system)
                .font(.system(size: 20, weight: .medium))
                .frame(width: 40, height: 40)
                .foregroundStyle(on ? Color.black : Color.accentColor)
                .background(on ? Bar.amber : Color.clear, in: RoundedRectangle(cornerRadius: 10))
        }
        .accessibilityLabel(label)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// Holds the screen in its current orientation; tap again to let it rotate. Same setting as in Settings.
private struct RotationLockButton: View {
    @Environment(AppModel.self) private var app
    let landscape: Bool

    var body: some View {
        let settings = app.settings
        let locked = settings.orientation != .auto
        IconButton(system: locked ? "lock.rotation" : "rotate.right", label: settings.strings.rotationLock, on: locked) {
            settings.orientation = locked ? .auto : (landscape ? .landscape : .portrait)
        }
    }
}

private struct MicPicker: View {
    @Environment(AppModel.self) private var app
    let enabled: Bool
    let iconOnly: Bool
    @State private var devices: [InputDevice] = []

    var body: some View {
        let settings = app.settings
        let s = settings.strings
        let current = devices.first { $0.uid == settings.inputUID }
        let name = s.mic(current?.kind ?? .builtin)
        Menu {
            Button { settings.inputUID = nil } label: {
                Label(s.micDefault, systemImage: settings.inputUID == nil ? "checkmark" : "")
            }
            ForEach(devices.filter { $0.kind != .builtin }) { d in
                Button { settings.inputUID = d.uid } label: {
                    Label(s.mic(d.kind) + (d.name.isEmpty ? "" : " · \(d.name)"), systemImage: settings.inputUID == d.uid ? "checkmark" : "")
                }
            }
            Section(s.micTip) {}
        } label: {
            HStack(spacing: 6) {
                Image(systemName: "mic.fill")
                if !iconOnly { Text(name).lineLimit(1) }
            }
            .font(.system(size: 17, weight: .medium))
            .padding(.horizontal, 12).frame(height: 40)
            .overlay(RoundedRectangle(cornerRadius: 20).stroke(Color.accentColor.opacity(enabled ? 0.6 : 0.2)))
        }
        .disabled(!enabled)
        .accessibilityLabel(name)
        .onAppear { devices = AudioInputs.list() }
        .simultaneousGesture(TapGesture().onEnded { devices = AudioInputs.list() })
    }
}

/// Watches for the user's finger dragging the captions.
private struct DragWatcher: ViewModifier {
    @Binding var dragging: Bool

    func body(content: Content) -> some View {
        if #available(iOS 18.0, *) {
            content.onScrollPhaseChange { _, phase in dragging = phase == .interacting }
        } else {
            content.simultaneousGesture(DragGesture(minimumDistance: 10)
                .onChanged { _ in dragging = true }
                .onEnded { _ in dragging = false })
        }
    }
}

struct CaptionPane: View {
    let state: CaptionState
    let fontSize: Double
    let font: Font
    let colors: CaptionColors
    let s: Strings

    @State private var dragging = false
    @State private var reading = false

    private struct FollowKey: Equatable { let dragging: Bool; let idle: Bool }

    var body: some View {
        let empty = state.final.isEmpty && state.partial.isEmpty
        Group {
            if empty && state.idle {
                EmptyState(colors: colors, s: s)
            } else {
                ScrollViewReader { proxy in
                    ScrollView {
                        VStack(alignment: .leading, spacing: 0) {
                            Text(captionText(empty: empty))
                                .font(font)
                                .lineSpacing(fontSize * 0.25)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .accessibilityAddTraits(.updatesFrequently)
                            Color.clear.frame(height: 1).id("end")
                        }
                        .padding(.horizontal, 20).padding(.vertical, 12)
                    }
                    .modifier(DragWatcher(dragging: $dragging))
                    // Follow the newest line. Dragging pauses that so earlier text can be read; it
                    // resumes shortly after the finger lifts.
                    // Glide to a new line rather than jump.
                    .onChange(of: state.final + state.partial) {
                        if !reading { withAnimation(.easeOut(duration: 0.5)) { proxy.scrollTo("end", anchor: .bottom) } }
                    }
                    .onChange(of: reading) { _, r in if !r { proxy.scrollTo("end", anchor: .bottom) } }
                    .onAppear { proxy.scrollTo("end", anchor: .bottom) }
                    .task(id: FollowKey(dragging: dragging, idle: state.idle)) {
                        if dragging { reading = true }
                        else if reading && !state.idle {
                            do { try await Task.sleep(for: .seconds(resumeFollowSec)) } catch { return }
                            reading = false
                        }
                    }
                }
            }
        }
        .background(colors.background)
    }

    private func captionText(empty: Bool) -> AttributedString {
        if empty {
            var a = AttributedString(state.status == .running ? s.hintListening : state.status == .stopping ? s.stopping : s.loading)
            a.foregroundColor = colors.partial
            return a
        }
        var f = AttributedString(state.final)
        f.foregroundColor = colors.text
        // Thai has no true italic, so words still being recognised are shown dimmer, not slanted.
        var p = AttributedString(state.partial)
        p.foregroundColor = colors.partial
        return f + p
    }
}

/// What an idle, empty screen shows: the whole area is tappable, so this is a prompt, not another button.
private struct EmptyState: View {
    let colors: CaptionColors
    let s: Strings

    var body: some View {
        GeometryReader { geo in
            VStack(spacing: 0) {
                // Half of a split landscape screen has no room for the picture.
                if geo.size.height >= 260 {
                    ZStack {
                        Circle().fill(colors.accent.opacity(0.16)).frame(width: 104, height: 104)
                        Image(systemName: "mic.fill").font(.system(size: 48)).foregroundStyle(colors.accent)
                    }
                    .padding(.bottom, 24)
                }
                Text(s.tapAnywhere).font(.system(size: 30, weight: .semibold)).foregroundStyle(colors.text)
                    .multilineTextAlignment(.center)
                Text(s.hintIdleHold).font(.system(size: 19)).foregroundStyle(colors.partial)
                    .multilineTextAlignment(.center).padding(.top, 10)
            }
            .padding(.horizontal, 24)
            .frame(width: geo.size.width, height: geo.size.height)
        }
    }
}
