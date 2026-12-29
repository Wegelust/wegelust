#if DEBUG
import CoreLocation

/// Made-up rides for the simulator, whose Health is empty. Launch arguments:
/// `-demo -serverAddress http://localhost:8123 -demoToken secret`
struct DemoRides: RideSource {

	private static let all = (0..<8).map { number in
		let start = Date(timeIntervalSince1970: 1_798_000_000 - Double(number) * 190_000)
		let duration = 1500 + Double(number) * 700
		return Ride(
			id: UUID(uuidString: "00000000-0000-4000-8000-00000000000\(number)")!,
			start: start,
			end: start.addingTimeInterval(duration),
			duration: duration,
			distance: number == 5 ? nil : duration * 5.6,
			sourceName: "Apple Watch",
			device: "Watch7,1")
	}

	@MainActor
	static func settings() -> ServerSettings {
		let settings = ServerSettings(keychainService: "demo")
		try? settings.saveToken(UserDefaults.standard.string(forKey: "demoToken"))
		return settings
	}

	func requestAccess() async throws {
	}

	func rides() async throws -> [Ride] {
		Self.all
	}

	func hasRoute(_ id: Ride.ID) async throws -> Bool {
		id != Self.all[2].id
	}

	func route(_ id: Ride.ID) async throws -> Route {
		guard let ride = Self.all.first(where: { $0.id == id }), try await hasRoute(id) else {
			return Route(recorded: [])
		}
		let locations = (0..<Int(ride.duration)).filter { !(600..<645).contains($0) }.map { second in
			CLLocation(
				coordinate: CLLocationCoordinate2D(
					latitude: 49 + Double(second) * 0.00005,
					longitude: 8.4 + sin(Double(second) / 200) * 0.002),
				altitude: 115 + sin(Double(second) / 300) * 20,
				horizontalAccuracy: second < 4 ? -1 : 5,
				verticalAccuracy: 3,
				timestamp: ride.start.addingTimeInterval(Double(second)))
		}
		return Route(recorded: [locations])
	}
}
#endif
