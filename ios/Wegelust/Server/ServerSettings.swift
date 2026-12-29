import Foundation
import Security

/// The address is in the user defaults, the token only in the keychain.
@MainActor
final class ServerSettings {

	private static let addressKey = "serverAddress"
	private static let automaticSinceKey = "automaticSince"
	private static let lastBackgroundRunKey = "lastBackgroundRun"
	private static let lastBackgroundResultKey = "lastBackgroundResult"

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

	/// Rides that ended later are sent without a tap. Nil if the user has not switched that on.
	var automaticSince: Date? {
		get { defaults.object(forKey: Self.automaticSinceKey) as? Date }
		set { defaults.set(newValue, forKey: Self.automaticSinceKey) }
	}

	/// Shows the user whether iOS wakes the app at all.
	var lastBackgroundRun: (date: Date, result: String)? {
		get {
			guard let date = defaults.object(forKey: Self.lastBackgroundRunKey) as? Date,
				let result = defaults.string(forKey: Self.lastBackgroundResultKey)
			else {
				return nil
			}
			return (date, result)
		}
		set {
			defaults.set(newValue?.date, forKey: Self.lastBackgroundRunKey)
			defaults.set(newValue?.result, forKey: Self.lastBackgroundResultKey)
		}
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
