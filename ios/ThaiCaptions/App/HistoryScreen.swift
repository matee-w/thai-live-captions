import SwiftUI
import UniformTypeIdentifiers

private func fmtDuration(_ sec: Int) -> String { String(format: "%d:%02d", sec / 60, sec % 60) }

private func dateText(_ d: Date, _ s: Strings) -> String {
    let f = DateFormatter()
    f.locale = s.locale
    f.dateStyle = .medium
    f.timeStyle = .short
    return f.string(from: d)
}

struct HistoryScreen: View {
    @Environment(AppModel.self) private var app
    let onBack: () -> Void
    @State private var sessions: [Session] = []
    @State private var path: [Session] = []
    @State private var toDelete: Session?
    @State private var confirmAll = false

    var body: some View {
        let s = app.settings.strings
        NavigationStack(path: $path) {
            List {
                Section {
                    ForEach(sessions) { session in
                        NavigationLink(value: session) {
                            VStack(alignment: .leading, spacing: 4) {
                                Text("\(dateText(session.startedAt, s)) · \(fmtDuration(session.durationSec))")
                                    .font(.system(size: 15)).foregroundStyle(Color.accentColor)
                                Text(session.preview).font(.system(size: 19)).lineLimit(2)
                            }
                            .padding(.vertical, 4)
                        }
                        .swipeActions {
                            Button(s.delete) { toDelete = session }.tint(.red)
                        }
                    }
                } header: {
                    Text(s.historyKept(History.keepDays)).textCase(nil)
                }
            }
            .overlay {
                if sessions.isEmpty { Text(s.historyEmpty).font(.system(size: 20)).foregroundStyle(.secondary) }
            }
            .navigationTitle(s.history)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { Button(s.done, action: onBack) }
                ToolbarItem(placement: .topBarTrailing) {
                    if !sessions.isEmpty { Button(s.deleteAll, role: .destructive) { confirmAll = true }.tint(.red) }
                }
            }
            .navigationDestination(for: Session.self) { session in
                HistoryDetailScreen(session: session) { reload(); path.removeAll() }
            }
            .alert(s.deleteConfirm, isPresented: Binding(get: { toDelete != nil }, set: { if !$0 { toDelete = nil } }), presenting: toDelete) { session in
                Button(s.delete, role: .destructive) { app.history.delete(session); reload() }
                Button(s.cancel, role: .cancel) {}
            } message: { session in
                Text("\(dateText(session.startedAt, s))\n\(String(session.preview.prefix(60)))")
            }
            .alert(s.deleteAllConfirm(sessions.count), isPresented: $confirmAll) {
                Button(s.deleteAll, role: .destructive) { app.history.deleteAll(); reload() }
                Button(s.cancel, role: .cancel) {}
            } message: { Text(s.deleteAllWarning) }
        }
        .onAppear(perform: reload)
    }

    private func reload() { sessions = app.history.list() }
}

/// Plain text for "Save as .txt".
struct TextFile: FileDocument {
    static var readableContentTypes: [UTType] { [.plainText] }
    let text: String
    init(text: String) { self.text = text }
    init(configuration: ReadConfiguration) throws {
        text = configuration.file.regularFileContents.map { String(decoding: $0, as: UTF8.self) } ?? ""
    }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: Data(text.utf8)) }
}

struct HistoryDetailScreen: View {
    @Environment(AppModel.self) private var app
    let session: Session
    let onDeleted: () -> Void
    @State private var exporting = false
    @State private var saved = false
    @State private var confirmDelete = false

    var body: some View {
        let s = app.settings.strings
        let text = session.text
        ScrollView {
            Text(text)
                .font(captionFont(app.settings.captionFont, size: app.settings.fontSize * 0.75, fonts: app.fonts))
                .lineSpacing(app.settings.fontSize * 0.15)
                .textSelection(.enabled)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(20)
        }
        .navigationTitle("\(dateText(session.startedAt, s)) · \(fmtDuration(session.durationSec))")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .bottomBar) {
                ShareLink(item: text) { Label(s.share, systemImage: "square.and.arrow.up") }
                Spacer()
                Button { exporting = true } label: { Label(saved ? s.saved : s.saveTxt, systemImage: saved ? "checkmark" : "doc.text") }
                Spacer()
                Button(role: .destructive) { confirmDelete = true } label: { Label(s.delete, systemImage: "trash") }.tint(.red)
            }
        }
        .fileExporter(isPresented: $exporting, document: TextFile(text: text), contentType: .plainText,
                      defaultFilename: session.url.deletingPathExtension().lastPathComponent) { result in
            if case .success = result { saved = true }
        }
        .alert(s.deleteConfirm, isPresented: $confirmDelete) {
            Button(s.delete, role: .destructive) { app.history.delete(session); onDeleted() }
            Button(s.cancel, role: .cancel) {}
        }
    }
}
