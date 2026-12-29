import Foundation
import Testing
@testable import Wegelust

struct ServerAddressTests {

	@Test(arguments: [
		("https://wegelust.example.org", "https://wegelust.example.org"),
		(" https://wegelust.example.org/ ", "https://wegelust.example.org"),
		("HTTPS://example.org/touren/", "https://example.org/touren"),
		("example.org", "https://example.org"),
		("example.org:8443", "https://example.org:8443"),
		("192.168.1.20:8080", "http://192.168.1.20:8080"),
		("macbook.local:8080", "http://macbook.local:8080"),
		("https://192.168.1.20", "https://192.168.1.20"),
		("http://localhost:8080", "http://localhost:8080"),
		("http://10.0.0.1", "http://10.0.0.1"),
		("http://172.31.0.1", "http://172.31.0.1"),
		("http://macbook:8080", "http://macbook:8080"),
		("http://[fe80::1]:8080", "http://[fe80::1]:8080"),
		("http://[fd00::1]", "http://[fd00::1]"),
		("http://[::1]", "http://[::1]"),
	])
	func accepts(_ text: String, _ expected: String) throws {
		#expect(try ServerAddress.parse(text).absoluteString == expected)
	}

	@Test(arguments: [
		"http://example.org", "http://8.8.8.8", "http://172.32.0.1", "http://192.169.0.1", "http://[2001:db8::1]",
		"http://[::ffff:8.8.8.8]", "http://134744072", "http://0x08080808", "http://example.local.org",
		"http://192.168.1.20.example.org", "http://10.evil.example",
	])
	func rejectsPlainHttpOutsideTheLocalNetwork(_ text: String) {
		#expect(throws: ServerAddress.Problem.notEncrypted) { try ServerAddress.parse(text) }
	}

	@Test(arguments: [
		"", "  ", "https://", "ftp://example.org", "http://192.168.1.20@example.org", "https://user:pw@example.org",
		"https://example.org?a=b", "https://example.org#a", "https://exa mple.org",
	])
	func rejectsWhatIsNoServerAddress(_ text: String) {
		#expect(throws: ServerAddress.Problem.invalid) { try ServerAddress.parse(text) }
	}
}
