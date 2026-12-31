import Foundation

enum Keychain {
    private static var query: [String: Any] { [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "no.foreningenbs.app",
        kSecAttrAccount as String: "token",
    ] }

    static var token: String? {
        get {
            var result: CFTypeRef?
            let read = query.merging([kSecReturnData as String: true]) { $1 }
            guard SecItemCopyMatching(read as CFDictionary, &result) == errSecSuccess else { return nil }
            return (result as? Data).flatMap { String(data: $0, encoding: .utf8) }
        }
        set {
            SecItemDelete(query as CFDictionary)
            guard let newValue else { return }
            let item = query.merging([
                kSecValueData as String: Data(newValue.utf8),
                // Answering a reminder from the lock screen needs the token.
                kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            ]) { $1 }
            SecItemAdd(item as CFDictionary, nil)
        }
    }
}
