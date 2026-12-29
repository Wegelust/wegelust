import CoreLocation
import Foundation
import Testing
@testable import Wegelust

private struct FakeRides: RideSource {

	var count = 5
	var withoutRoute: Set<UUID> = []

	static func id(_ number: Int) -> UUID {
		UUID(uuidString: "00000000-0000-4000-8000-00000000000\(number)")!
	}

	func requestAccess() async throws {
	}

	/// Ride 0 is the newest.
	func rides() async throws -> [Ride] {
		(0..<count).map { number in
			let start = Date(timeIntervalSince1970: 1_798_542_000 - Double(number) * 86400)
			return Ride(
				id: Self.id(number), start: start, end: start + 60, duration: 60, distance: nil,
				sourceName: "Watch", device: nil)
		}
	}

	func hasRoute(_ id: Ride.ID) async throws -> Bool {
		!withoutRoute.contains(id)
	}

	func route(_ id: Ride.ID) async throws -> Route {
		Route(recorded: [[CLLocation(latitude: 49, longitude: 8), CLLocation(latitude: 49, longitude: 8)]
			.enumerated().map { index, location in
				CLLocation(
					coordinate: location.coordinate, altitude: 0, horizontalAccuracy: 1, verticalAccuracy: 1,
					timestamp: Date(timeIntervalSince1970: Double(index)))
			}])
	}
}

@MainActor
struct RideStoreTests {

	private let settings: ServerSettings

	init() {
		let name = "test-\(UUID())"
		settings = ServerSettings(defaults: UserDefaults(suiteName: name)!, keychainService: name)
	}

	/// - Parameter known: the numbers of the rides the server already has
	private func store(
		_ rides: FakeRides = FakeRides(), known: [Int] = [],
		upload: @escaping @Sendable (UUID) async -> StubServer.Answer = { _ in .init(body: #"{"outcome": "NEW"}"#) }
	) async throws -> (RideStore, StubServer) {
		let ids = known.map { "\"\(FakeRides.id($0))\"" }.joined(separator: ",")
		let server = StubServer { received in
			if received.request.httpMethod == "GET" {
				return .init(body: "{\"ids\": [\(ids)]}")
			}
			let items = URLComponents(url: received.request.url!, resolvingAgainstBaseURL: false)!.queryItems!
			return await upload(UUID(uuidString: items.first { $0.name == "id" }!.value!)!)
		}
		settings.address = server.url.absoluteString
		try settings.saveToken("secret")
		let store = RideStore(source: rides, settings: settings, session: server.session)
		await store.refresh()
		return (store, server)
	}

	private func states(_ store: RideStore) -> [RideStore.RideState] {
		store.rides.map(store.state)
	}

	private func uploads(_ server: StubServer) -> Int {
		server.requests.count { $0.request.httpMethod == "POST" }
	}

	@Test func storesTheTokenInTheKeychain() throws {
		#expect(try settings.token() == nil)
		try settings.saveToken("one")
		try settings.saveToken("two")
		#expect(try settings.token() == "two")
		try settings.saveToken(nil)
		#expect(try settings.token() == nil)
	}

	@Test func showsWhatIsNew() async throws {
		let (store, _) = try await store(FakeRides(count: 3, withoutRoute: [FakeRides.id(1)]), known: [2])
		#expect(store.connection == .ready)
		#expect(states(store) == [.new, .noRoute, .known])
	}

	@Test func needsAServer() async {
		let store = RideStore(source: FakeRides(count: 1), settings: settings)
		await store.refresh()
		#expect(store.connection == .missing)
		#expect(states(store) == [.unknown])
		#expect(!store.canSend(store.rides[0]))
	}

	@Test func sendsAllNewRides() async throws {
		let (store, server) = try await store(FakeRides(count: 4), known: [0]) { id in
			.init(body: id == FakeRides.id(1) ? #"{"outcome": "DUPLICATE"}"# : #"{"outcome": "NEW"}"#)
		}
		store.sendAll()
		await store.waitUntilSent()
		#expect(states(store) == [.known, .known, .sent, .sent])
		#expect(uploads(server) == 3)
		#expect(store.message == "Fertig: 2 gesendet, 1 schon vorhanden.")
		#expect(store.progress == nil)
	}

	@Test func continuesAfterARejectedRide() async throws {
		let (store, _) = try await store(FakeRides(count: 2)) { id in
			id == FakeRides.id(1)
				? .init(status: 422, body: #"{"detail": "Nicht lesbar."}"#) : .init(body: #"{"outcome": "NEW"}"#)
		}
		store.sendAll()
		await store.waitUntilSent()
		#expect(states(store) == [.sent, .failed("Nicht lesbar.")])
		#expect(store.canSend(store.rides[1]))
	}

	@Test func stopsAfterThreeFailuresInARow() async throws {
		let (store, server) = try await store { _ in .init(status: 422, body: #"{"detail": "Voll."}"#) }
		store.sendAll()
		await store.waitUntilSent()
		#expect(uploads(server) == 3)
		#expect(states(store) == [.new, .new, .failed("Voll."), .failed("Voll."), .failed("Voll.")])
	}

	@Test(arguments: [401, 429])
	func stopsIfTheNextRideWouldFailToo(_ status: Int) async throws {
		let (store, server) = try await store { _ in .init(status: status) }
		store.sendAll()
		await store.waitUntilSent()
		#expect(uploads(server) == 1)
		#expect(store.newRides.count == 5)
		#expect(store.message?.hasSuffix("Nichts gesendet.") == true)
	}

	@Test func canBeCancelled() async throws {
		let (store, server) = try await store { _ in
			try? await Task.sleep(for: .seconds(60))
			return .init()
		}
		store.sendAll()
		while uploads(server) == 0 {
			try await Task.sleep(for: .milliseconds(10))
		}
		store.cancelSending()
		await store.waitUntilSent()
		#expect(store.newRides.count == 5)
		#expect(store.message == "Abgebrochen: Nichts gesendet.")
	}
}
