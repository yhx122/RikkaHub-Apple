import SwiftUI
import QuickLook
import UIKit
import RikkaHubSharedUI

@main
struct RikkaHubAppleApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var leftActiveScene = false
    @State private var receivedOAuthCallback = false
    @State private var incomingDocument: IncomingDocumentPreview?
    @State private var previewCopyToRemove: URL?
    @State private var documentImportFailed = false

    var body: some Scene {
        WindowGroup {
            ComposeRootView()
                .ignoresSafeArea(.keyboard)
                .onOpenURL { url in
                    if url.isFileURL {
                        if let previousCopy = previewCopyToRemove {
                            try? FileManager.default.removeItem(at: previousCopy)
                            previewCopyToRemove = nil
                        }
                        if let localCopy = copyIncomingDocumentForPreview(url) {
                            previewCopyToRemove = localCopy
                            incomingDocument = IncomingDocumentPreview(url: localCopy)
                        } else {
                            documentImportFailed = true
                        }
                        return
                    }
                    // Only the scheme registered for provider OAuth may consume the shared
                    // one-shot pending session. Other app links must not burn its state.
                    guard url.scheme?.caseInsensitiveCompare("rikkahub") == .orderedSame else { return }
                    receivedOAuthCallback = true
                    Task {
                        do {
                            _ = try await AppleOAuthCallbackRegistry.shared.deliver(callbackUrl: url.absoluteString)
                        } catch {
                            NSLog("OAuth callback delivery failed: %@", error.localizedDescription)
                        }
                    }
                }
                .sheet(item: $incomingDocument, onDismiss: removeIncomingDocumentCopy) { document in
                    IncomingDocumentQuickLook(url: document.url)
                        .ignoresSafeArea()
                }
                .alert("无法导入文档", isPresented: $documentImportFailed) {
                    Button("关闭", role: .cancel) {}
                } message: {
                    Text("文件无法读取，或文件类型和大小不受支持。请从“文件”重新选择后再试。")
                }
                .onChange(of: scenePhase, perform: { phase in
                    if phase != .active {
                        leftActiveScene = true
                    } else if leftActiveScene {
                        leftActiveScene = false
                        let callbackArrived = receivedOAuthCallback
                        receivedOAuthCallback = false
                        if !callbackArrived {
                            _ = AppleOAuthCallbackRegistry.shared.cancelPending()
                        }
                    }
                })
        }
    }

    private func removeIncomingDocumentCopy() {
        if let previewCopyToRemove {
            try? FileManager.default.removeItem(at: previewCopyToRemove)
        }
        previewCopyToRemove = nil
    }
}

private struct IncomingDocumentPreview: Identifiable {
    let id = UUID()
    let url: URL
}

private func copyIncomingDocumentForPreview(_ sourceURL: URL) -> URL? {
    guard sourceURL.isFileURL else { return nil }
    let hasSecurityScope = sourceURL.startAccessingSecurityScopedResource()
    defer {
        if hasSecurityScope { sourceURL.stopAccessingSecurityScopedResource() }
    }

    do {
        let values = try sourceURL.resourceValues(forKeys: [.isRegularFileKey, .isSymbolicLinkKey, .fileSizeKey])
        guard values.isRegularFile == true,
              values.isSymbolicLink != true,
              let fileSize = values.fileSize,
              fileSize > 0,
              fileSize <= 200 * 1024 * 1024 else { return nil }

        let fileManager = FileManager.default
        guard let cacheDirectory = fileManager.urls(for: .cachesDirectory, in: .userDomainMask).first else {
            return nil
        }
        let previewDirectory = cacheDirectory.appendingPathComponent("IncomingDocumentPreviews", isDirectory: true)
        try fileManager.createDirectory(at: previewDirectory, withIntermediateDirectories: true)
        let extensionPart = sourceURL.pathExtension
            .filter { $0.isASCII && ($0.isLetter || $0.isNumber) }
            .prefix(16)
        let fileName = UUID().uuidString + (extensionPart.isEmpty ? "" : ".\(extensionPart)")
        let destination = previewDirectory.appendingPathComponent(fileName)
        try fileManager.copyItem(at: sourceURL, to: destination)
        return destination
    } catch {
        return nil
    }
}

private struct IncomingDocumentQuickLook: UIViewControllerRepresentable {
    let url: URL

    func makeCoordinator() -> Coordinator { Coordinator(url: url) }

    func makeUIViewController(context: Context) -> QLPreviewController {
        let controller = QLPreviewController()
        controller.dataSource = context.coordinator
        return controller
    }

    func updateUIViewController(_ controller: QLPreviewController, context: Context) {}

    final class Coordinator: NSObject, QLPreviewControllerDataSource {
        private let url: URL

        init(url: URL) { self.url = url }

        func numberOfPreviewItems(in controller: QLPreviewController) -> Int { 1 }

        func previewController(_ controller: QLPreviewController, previewItemAt index: Int) -> QLPreviewItem {
            url as NSURL
        }
    }
}
