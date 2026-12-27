import Foundation
import RikkaHubSharedUI

/// Stores complete conversation JSON snapshots inside the app's private Application Support area.
final class AppleConversationSnapshotStore: NSObject, ConversationSnapshotStore {
    private let directory: URL

    override init() {
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        directory = support.appendingPathComponent("RikkaHub/Conversations", isDirectory: true)
        super.init()
    }

    func read(conversationId: String) -> String? {
        guard let url = fileURL(conversationId: conversationId) else { return nil }
        guard FileManager.default.fileExists(atPath: url.path) else { return nil }
        return (try? String(contentsOf: url, encoding: .utf8)) ?? "{invalid local conversation snapshot}"
    }

    func write(conversationId: String, serializedConversation: String) -> Bool {
        guard let url = fileURL(conversationId: conversationId) else { return false }
        do {
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            try serializedConversation.write(to: url, atomically: true, encoding: .utf8)
            try FileManager.default.setAttributes(
                [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication],
                ofItemAtPath: url.path
            )
            return true
        } catch {
            return false
        }
    }

    func delete(conversationId: String) -> Bool {
        guard let url = fileURL(conversationId: conversationId) else { return false }
        do {
            try FileManager.default.removeItem(at: url)
            return true
        } catch let error as NSError where error.code == NSFileNoSuchFileError {
            return true
        } catch {
            return false
        }
    }

    private func fileURL(conversationId: String) -> URL? {
        guard !conversationId.isEmpty,
              conversationId.unicodeScalars.allSatisfy({
                  CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-_" )).contains($0)
              }) else { return nil }
        return directory.appendingPathComponent(conversationId).appendingPathExtension("json")
    }
}
