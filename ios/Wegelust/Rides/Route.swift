import CoreLocation

/// The usable points of a ride in chronological order.
struct Route: Equatable, Sendable {

	/// Never contains an empty segment.
	let segments: [[RoutePoint]]
	let droppedPoints: Int

	/// - Parameter recorded: the locations of each route sample, in any order
	init(recorded: [[CLLocation]]) {
		var segments: [[RoutePoint]] = []
		var last = Int64.min
		let samples = recorded
			.map { $0.sorted { $0.timestamp < $1.timestamp } }
			.filter { !$0.isEmpty }
			.sorted { $0[0].timestamp < $1[0].timestamp }

		for sample in samples {
			var segment: [RoutePoint] = []
			for location in sample {
				guard location.horizontalAccuracy >= 0, CLLocationCoordinate2DIsValid(location.coordinate) else {
					continue
				}
				let point = RoutePoint(
					latitude: location.coordinate.latitude,
					longitude: location.coordinate.longitude,
					elevation: location.verticalAccuracy > 0 && location.altitude.isFinite ? location.altitude : nil,
					time: location.timestamp)
				// also covers samples that overlap
				if point.milliseconds > last {
					segment.append(point)
					last = point.milliseconds
				}
			}
			if !segment.isEmpty {
				segments.append(segment)
			}
		}
		self.segments = segments
		self.droppedPoints = recorded.joined().count - segments.joined().count
	}

	var points: [RoutePoint] {
		Array(segments.joined())
	}

	/// The watch may still be transferring the rest. Without GPS at the end this can not be told apart.
	func isComplete(until end: Date) -> Bool {
		guard let last = segments.last?.last else {
			return false
		}
		return end.timeIntervalSince(last.time) < 120
	}

	/// A single point is not a track, the server would reject it.
	var isUsable: Bool {
		segments.joined().count > 1
	}
}

/// Shows whether a recording is good enough.
struct RouteQuality: Equatable, Sendable {

	struct Gap: Equatable, Sendable {
		let start: Date
		let duration: TimeInterval
	}

	let points: Int
	let droppedPoints: Int
	let pointsWithElevation: Int
	let start: Date?
	let end: Date?
	/// In meters. Joins the segments like the server does.
	let length: Double
	let largestGap: Gap?

	init(_ route: Route) {
		let points = route.points
		var length = 0.0
		var largestGap: Gap?
		for (previous, next) in zip(points, points.dropFirst()) {
			length += previous.distance(to: next)
			let duration = Double(next.milliseconds - previous.milliseconds) / 1000
			if duration > largestGap?.duration ?? 0 {
				largestGap = Gap(start: previous.time, duration: duration)
			}
		}
		self.points = points.count
		self.droppedPoints = route.droppedPoints
		self.pointsWithElevation = points.count { $0.elevation != nil }
		self.start = points.first?.time
		self.end = points.last?.time
		self.length = length
		self.largestGap = largestGap
	}
}
