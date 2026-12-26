import AppIntents
import SwiftUI
import WidgetKit

/// Opens the app and starts captions; the app handles this address in RootView.
let startURL = URL(string: "thaicaptions://start")!

@main
struct CaptionWidgets: WidgetBundle {
    var body: some Widget {
        CaptionWidget()
        if #available(iOS 18.0, *) { StartControl() }
    }
}

/// Home Screen and Lock Screen button: one tap opens the app and starts captions.
/// Its text follows the phone's language (widgets can't read the app's own language setting).
struct CaptionWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "CaptionWidget", provider: Provider()) { _ in
            WidgetView()
        }
        .configurationDisplayName("Live Captions")
        .description("One tap opens the app and starts captions")
        .supportedFamilies([.systemSmall, .systemMedium, .accessoryCircular, .accessoryRectangular, .accessoryInline])
    }

    /// The widget never changes, so it has a single entry.
    struct Provider: TimelineProvider {
        struct Entry: TimelineEntry { let date = Date() }
        func placeholder(in context: Context) -> Entry { Entry() }
        func getSnapshot(in context: Context, completion: @escaping (Entry) -> Void) { completion(Entry()) }
        func getTimeline(in context: Context, completion: @escaping (Timeline<Entry>) -> Void) {
            completion(Timeline(entries: [Entry()], policy: .never))
        }
    }
}

struct WidgetView: View {
    @Environment(\.widgetFamily) private var family

    var body: some View {
        content
            .widgetURL(startURL)
            .containerBackground(for: .widget) {
                LinearGradient(colors: [Color(red: 0.118, green: 0.533, blue: 0.898), Color(red: 0.051, green: 0.235, blue: 0.549)],
                               startPoint: .topLeading, endPoint: .bottomTrailing)
            }
            .accessibilityElement(children: .combine)
            .accessibilityLabel(Text("One tap opens the app and starts captions"))
            .accessibilityAddTraits(.isButton)
    }

    @ViewBuilder private var content: some View {
        switch family {
        case .accessoryCircular:
            ZStack {
                AccessoryWidgetBackground()
                Image(systemName: "mic.fill").font(.title2)
            }
        case .accessoryRectangular:
            HStack(spacing: 8) {
                Image(systemName: "mic.fill").font(.title2)
                VStack(alignment: .leading) {
                    Text("Live Captions").font(.headline).lineLimit(1).minimumScaleFactor(0.7)
                    Text("Tap to start").font(.caption)
                }
            }
        case .accessoryInline:
            Label("Live Captions", systemImage: "mic.fill")
        case .systemMedium:
            HStack(spacing: 16) {
                Image(systemName: "mic.fill").font(.system(size: 44)).foregroundStyle(.white)
                VStack(alignment: .leading, spacing: 4) {
                    Text("Live Captions").font(.title2.bold()).foregroundStyle(.white)
                    Text("Tap to start").font(.headline).foregroundStyle(.white.opacity(0.85))
                }
                .lineLimit(1).minimumScaleFactor(0.6)
            }
        default:
            VStack(spacing: 6) {
                Image(systemName: "mic.fill").font(.system(size: 40)).foregroundStyle(.white)
                Text("Live Captions").font(.headline.bold()).foregroundStyle(.white)
                Text("Tap to start").font(.subheadline).foregroundStyle(.white.opacity(0.85))
            }
            .lineLimit(1).minimumScaleFactor(0.6).multilineTextAlignment(.center)
        }
    }
}

/// A button for Control Center, and for the Lock Screen in place of the camera or torch (iOS 18).
@available(iOS 18.0, *)
struct StartControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "th.captions.start") {
            ControlWidgetButton(action: OpenURLIntent(startURL)) {
                Label("Live Captions", systemImage: "captions.bubble.fill")
            }
        }
        .displayName("Live Captions")
        .description("One tap opens the app and starts captions")
    }
}
