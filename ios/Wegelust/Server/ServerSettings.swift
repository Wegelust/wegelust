import Foundation
import Security

/// The address is in the user defaults, the token only in the keychain.
@MainActor
final class ServerSettings {

	private static let addressKey = "serverAddress"

	private let defaults: UserDefaults
	private let keychainService: String

	init(defaults: UserDefaults = .standard, keychainService: String = "server-token") {
		self.defaults = defaults
		self.keychainService = keychainService
	}

	var address: String? {
		get { defaults.string(forKey: Self.addressKey) }
		set { defaults.set(newValue, forKey: Self.addressKey) }
	}

	func token() throws -> String? {
		var query = item
		query[kSecReturnData] = true
		var result: CFTypeRef?
		let status = SecItemCopyMatching(query as CFDictionary, &result)
		if status == errSecItemNotFound {
			return nil
		}
		try check(status)
		return (result as? Data).map { String(decoding: $0, as: UTF8.self) }
	}

	/// - Parameter token: nil removes it
	func saveToken(_ token: String?) throws {
		let status = SecItemDelete(item as CFDictionary)
		if status != errSecItemNotFound {
			try check(status)
		}
		guard let token else {
			return
		}
		var new = item
		new[kSecValueData] = Data(token.utf8)
		// stays on this iPhone and out of backups for other devices
		new[kSecAttrAccessible] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
		try check(SecItemAdd(new as CFDictionary, nil))
	}

	private var item: [CFString: Any] {
		[kSecClass: kSecClassGenericPassword, kSecAttrService: keychainService, kSecAttrAccount: "wegelust"]
	}

	private func check(_ status: OSStatus) throws {
		if status != errSecSuccess {
			throw KeychainError(status: status)
		}
	}
}

struct KeychainError: LocalizedError {
	let status: OSStatus

	var errorDescription: String? {
		"Der Schlüsselbund des iPhones ist nicht erreichbar (\(status))."
	}
}
