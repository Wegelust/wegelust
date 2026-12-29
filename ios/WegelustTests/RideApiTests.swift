import Foundation
import Testing
@testable import Wegelust

struct RideApiTests {

	private let id = UUID(uuidString: "0B2F6C1E-7C1B-4E0A-9A43-2D7A5F1C9E10")!

	private func api(_ server: StubServer) -> RideApi {
		RideApi(base: server.url, token: "secret", session: server.session)
	}

	@Test func asksForTheKnownRides() async throws {
		let server = StubServer { _ in
			.init(body: #"{"ids": ["0b2f6c1e-7c1b-4e0a-9a43-2d7a5f1c9e10", "not from Health"]}"#)
		}
		#expect(try await api(server).knownIds() == [id])

		let request = try #require(server.requests.first).request
		#expect(request.httpMethod == "GET")
		#expect(request.url?.absoluteString == "\(server.url)/api/rides?source=APPLE_HEALTH")
		#expect(request.value(forHTTPHeaderField: "Authorization") == "Bearer secret")
	}

	@Test(arguments: ["NEW", "DUPLICATE", "REPLACED", "KNOWN"])
	func uploadsARide(_ outcome: String) async throws {
		let server = StubServer { _ in .init(body: #"{"outcome": "\#(outcome)"}"#) }
		#expect(try await api(server).upload(id: id, gpx: Data("<gpx/>".utf8)).rawValue == outcome)

		let received = try #require(server.requests.first)
		#expect(received.request.httpMethod == "POST")
		#expect(received.request.url?.query() == "source=APPLE_HEALTH&id=\(id.uuidString)")
		#expect(received.request.value(forHTTPHeaderField: "Authorization") == "Bearer secret")
		#expect(received.request.value(forHTTPHeaderField: "Content-Type") == "application/gpx+xml")
		#expect(received.body == Data("<gpx/>".utf8))
	}

	@Test(arguments: [
		(.init(status: 401), .unauthorized),
		(.init(status: 422, body: #"{"title": "x", "detail": "Kein Platz."}"#), .rejected("Kein Platz.")),
		(.init(status: 422, body: "?"), .rejected(nil)),
		(.init(status: 429), .tooManyRequests),
		(.init(status: 404), .unexpectedStatus(404)),
		(.init(status: 500), .unexpectedStatus(500)),
		(.init(body: "<html>"), .unexpectedAnswer),
		(.init(body: #"{"outcome": "OTHER"}"#), .unexpectedAnswer),
		(.init(status: 302, headers: ["Location": "https://other.example.org/x"]), .redirected("other.example.org")),
		(.init(error: .cannotConnectToHost), .notReachable),
		(.init(error: .serverCertificateUntrusted), .notSecure),
	] as [(StubServer.Answer, RideApi.Failure)])
	func explainsFailures(_ answer: StubServer.Answer, _ expected: RideApi.Failure) async {
		let server = StubServer { _ in answer }
		await #expect(throws: expected) { try await api(server).upload(id: id, gpx: Data()) }
	}

	@Test func doesNotSendMoreThanTheServerTakes() async {
		let server = StubServer { _ in .init() }
		await #expect(throws: RideApi.Failure.tooLarge) {
			try await api(server).upload(id: id, gpx: Data(count: RideApi.maximumSize + 1))
		}
		#expect(server.requests.isEmpty)
	}
}
