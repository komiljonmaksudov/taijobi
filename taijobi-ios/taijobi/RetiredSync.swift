import Foundation
import Security

/// sync.taijobi.com was switched off on 2026-12-09. The sync key that older
/// builds kept in the Keychain could decrypt the server's copy, so it is
/// deleted on launch together with the last-sync timestamp.
enum RetiredSync {
    static func forget() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "com.taijobi.app",
            kSecAttrAccount as String: "sync_key",
        ]
        SecItemDelete(query as CFDictionary)
        UserDefaults.standard.removeObject(forKey: "taijobi_sync_last_ts")
    }
}
