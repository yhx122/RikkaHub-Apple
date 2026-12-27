import Foundation
import RikkaHubSharedUI

/// Stores non-secret provider metadata. API credentials are stored separately in the Keychain.
final class AppleProviderProfileStore: NSObject, ProviderProfileStore {
    private let key = "rikkahub.apple.providerProfiles.v1"

    func read() -> String? {
        UserDefaults.standard.string(forKey: key)
    }

    func write(serializedCatalog: String) -> Bool {
        UserDefaults.standard.set(serializedCatalog, forKey: key)
        return true
    }
}
