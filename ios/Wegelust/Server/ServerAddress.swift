import Darwin
import Foundation

enum ServerAddress {

	enum Problem: LocalizedError, Equatable {
		case invalid
		case notEncrypted

		var errorDescription: String? {
			switch self {
			case .invalid:
				"Das ist keine gültige Adresse. Beispiel: https://wegelust.example.org"
			case .notEncrypted:
				"Mit http ginge dein Token ungeschützt durchs Internet. Nimm https, http geht nur im eigenen Netz, z. B. http://192.168.1.20:8080 oder mit einem Namen auf .local."
			}
		}
	}

	/// Accepts addresses without a scheme and allows plain http only in the local network.
	static func parse(_ text: String) throws -> URL {
		let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
		if !text.contains("://") {
			let host = URLComponents(string: "https://" + text).flatMap(host)
			return try parse((host.map(isLocal) == true ? "http://" : "https://") + text)
		}
		guard var components = URLComponents(string: text),
			let scheme = components.scheme?.lowercased(), scheme == "http" || scheme == "https",
			let host = host(components),
			components.user == nil, components.password == nil,
			components.query == nil, components.fragment == nil
		else {
			throw Problem.invalid
		}
		guard scheme == "https" || isLocal(host) else {
			throw Problem.notEncrypted
		}
		components.scheme = scheme
		while components.path.hasSuffix("/") {
			components.path.removeLast()
		}
		guard let url = components.url else {
			throw Problem.invalid
		}
		return url
	}

	private static func host(_ components: URLComponents) -> String? {
		guard let host = components.host?.trimmingCharacters(in: CharacterSet(charactersIn: "[]")), !host.isEmpty else {
			return nil
		}
		return host.lowercased()
	}

	static func isLocal(_ host: String) -> Bool {
		if let bytes = ipv4(host) {
			switch (bytes[0], bytes[1]) {
			case (10, _), (127, _), (169, 254), (172, 16...31), (192, 168): return true
			default: return false
			}
		}
		if host.contains(":") {
			guard let bytes = ipv6(host) else {
				return false
			}
			let isLoopback = bytes.dropLast().allSatisfy { $0 == 0 } && bytes[15] == 1
			let isLinkLocal = bytes[0] == 0xfe && bytes[1] & 0xc0 == 0x80
			let isUniqueLocal = bytes[0] & 0xfe == 0xfc
			return isLoopback || isLinkLocal || isUniqueLocal
		}
		if host.contains(".") {
			return host.hasSuffix(".local")
		}
		// a name like "macbook". A plain number would be another notation of an IP address, maybe a public one.
		return host.first?.isLetter == true
	}

	private static func ipv4(_ host: String) -> [UInt8]? {
		var address = in_addr()
		return inet_pton(AF_INET, host, &address) == 1 ? withUnsafeBytes(of: address, Array.init) : nil
	}

	private static func ipv6(_ host: String) -> [UInt8]? {
		var address = in6_addr()
		let withoutZone = String(host.prefix { $0 != "%" })
		return inet_pton(AF_INET6, withoutZone, &address) == 1 ? withUnsafeBytes(of: address, Array.init) : nil
	}
}
