import Foundation
import Security
import RikkaHubSharedUI

/// Stores provider credentials in the app's Keychain service. Values never enter app preferences.
final class AppleKeychainCredentialVault: NSObject, CredentialVault {
    private let service: String

    override init() {
        service = Bundle.main.bundleIdentifier ?? "me.rerere.rikkahub.apple"
        super.init()
    }

    func getSecret(providerId: String, credentialName: String) -> String? {
        var query = baseQuery(providerId: providerId, credentialName: credentialName)
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne

        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data else {
            return nil
        }
        return String(data: data, encoding: .utf8)
    }

    func setSecret(providerId: String, credentialName: String, value: String) -> Bool {
        let query = baseQuery(providerId: providerId, credentialName: credentialName)
        let data = Data(value.utf8)
        let updateAttributes = [kSecValueData as String: data] as CFDictionary
        let updateStatus = SecItemUpdate(query as CFDictionary, updateAttributes)
        if updateStatus == errSecSuccess {
            return true
        }
        guard updateStatus == errSecItemNotFound else { return false }

        var addQuery = query
        addQuery[kSecValueData as String] = data
        addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        return SecItemAdd(addQuery as CFDictionary, nil) == errSecSuccess
    }

    func removeSecret(providerId: String, credentialName: String) -> Bool {
        let status = SecItemDelete(baseQuery(providerId: providerId, credentialName: credentialName) as CFDictionary)
        return status == errSecSuccess || status == errSecItemNotFound
    }

    private func baseQuery(providerId: String, credentialName: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: "\(providerId):\(credentialName)",
        ]
    }
}
