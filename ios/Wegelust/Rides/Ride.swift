import Foundation

/// A cycling workout without its route.
struct Ride: Identifiable, Hashable, Sendable {
	let id: UUID
	let start: Date
	let end: Date
	/// Without pauses.
	let duration: TimeInterval
	/// In meters, as recorded by the device.
	let distance: Double?
	let sourceName: String
	let device: String?
}

struct RoutePoint: Equatable, Sendable {
	let latitude: Double
	let longitude: Double
	/// Nil if the device had no valid elevation.
	let elevation: Double?
	let milliseconds: Int64

	/// Whole milliseconds, so that two points never get the same time in the GPX file.
	init(latitude: Double, longitude: Double, elevation: Double?, time: Date) {
		self.latitude = latitude
		self.longitude = longitude
		self.elevation = elevation
		self.milliseconds = Int64((time.timeIntervalSince1970 * 1000).rounded())
	}

	var time: Date {
		Date(timeIntervalSince1970: Double(milliseconds) / 1000)
	}

	func distance(to other: RoutePoint) -> Double {
		let earthRadius = 6_371_008.8
		let lat1 = latitude * .pi / 180
		let lat2 = other.latitude * .pi / 180
		let sinLat = sin((lat2 - lat1) / 2)
		let sinLon = sin((other.longitude - longitude) * .pi / 360)
		let a = sinLat * sinLat + cos(lat1) * cos(lat2) * sinLon * sinLon
		return 2 * earthRadius * asin(min(1, a.squareRoot()))
	}
}
