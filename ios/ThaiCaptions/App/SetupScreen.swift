import SwiftUI
import UIKit

struct SetupScreen: View {
    @Environment(AppModel.self) private var app
    let id: ModelId
    let onReady: () -> Void
    let onCancel: (() -> Void)?
    @State private var progress: Double?
    @State private var error: String?

    var body: some View {
        let s = app.settings.strings
        VStack(spacing: 0) {
            Text(s.setupTitle).font(.system(size: 30, weight: .semibold))
            Text(s.setupBody(s.modelName(id), app.models.sizeMB(id)))
                .font(.system(size: 19)).multilineTextAlignment(.center).padding(.top, 16).frame(maxWidth: 560)
            Group {
                if let p = progress {
                    ProgressView(value: p).frame(maxWidth: 420)
                    Text(s.downloading(Int(p * 100))).font(.system(size: 17)).padding(.top, 12)
                } else {
                    if let error {
                        Text(s.downloadFailed(error)).foregroundStyle(.red).font(.system(size: 17)).padding(.bottom, 12)
                    }
                    Button { download() } label: {
                        Text(error == nil ? s.download : s.retry).font(.system(size: 20, weight: .semibold)).padding(.horizontal, 24).padding(.vertical, 8)
                    }
                    .buttonStyle(.borderedProminent)
                    if let onCancel {
                        Button(s.cancel, action: onCancel).font(.system(size: 18)).padding(.top, 12)
                    }
                    Text(s.setupImportHint(id)).font(.footnote).foregroundStyle(.secondary)
                        .multilineTextAlignment(.center).frame(maxWidth: 480).padding(.top, 28)
                }
            }
            .padding(.top, 32)
        }
        .padding(32)
        // Keep the screen, and so the download, awake.
        .onChange(of: progress != nil) { _, downloading in UIApplication.shared.isIdleTimerDisabled = downloading }
        .onDisappear { if progress != nil { UIApplication.shared.isIdleTimerDisabled = false } }
        .task(id: id) {
            // Model files copied in with Finder or the Files app skip the download.
            let models = app.models
            if await Task.detached(operation: { models.importFromDocuments(id) }).value { onReady() }
        }
    }

    private func download() {
        error = nil
        progress = 0
        let models = app.models
        Task {
            do {
                try await models.download(id) { p in DispatchQueue.main.async { if progress != nil { progress = p } } }
                progress = nil
                if models.isReady(id) { onReady() }
            } catch {
                progress = nil
                self.error = error.localizedDescription
            }
        }
    }
}
