import CoreLocation
import HealthKit

protocol RideSource: Sendable {
	/// Asks the user only the first time.
	func requestAccess() async throws
	/// Newest first.
	func rides() async throws -> [Ride]
	func hasRoute(_ id: Ride.ID) async throws -> Bool
	func route(_ id: Ride.ID) async throws -> Route
}

enum RideSourceError: LocalizedError {
	case notAvailable
	case locked
	case rideMissing

	var errorDescription: String? {
		switch self {
		case .notAvailable: "Health gibt es auf diesem Gerät nicht."
		case .locked: "Health ist gesperrt. Entsperre das iPhone und versuche es noch einmal."
		case .rideMissing: "Die Fahrt ist nicht mehr in Health."
		}
	}
}

/// Reads the workouts that Apple's workout app has recorded on the watch.
actor HealthRides: RideSource {

	private let store = HKHealthStore()
	private var workouts: [UUID: HKWorkout] = [:]

	func requestAccess() async throws {
		guard HKHealthStore.isHealthDataAvailable() else {
			throw RideSourceError.notAvailable
		}
		// the workouts contain their total distance, so its own type is not needed
		try await store.requestAuthorization(toShare: [], read: [HKObjectType.workoutType(), HKSeriesType.workoutRoute()])
	}

	func rides() async throws -> [Ride] {
		let query = HKSampleQueryDescriptor(
			predicates: [.workout(HKQuery.predicateForWorkouts(with: .cycling))],
			sortDescriptors: [SortDescriptor(\.startDate, order: .reverse)])
		let found = try await translatingErrors { try await query.result(for: store) }
		workouts = Dictionary(found.map { ($0.uuid, $0) }, uniquingKeysWith: { first, _ in first })
		return found.map(Ride.init)
	}

	func hasRoute(_ id: Ride.ID) async throws -> Bool {
		try await !routeSamples(id, limit: 1).isEmpty
	}

	func route(_ id: Ride.ID) async throws -> Route {
		var recorded: [[CLLocation]] = []
		for sample in try await routeSamples(id) {
			let locations = try await translatingErrors {
				var locations: [CLLocation] = []
				for try await location in HKWorkoutRouteQueryDescriptor(sample).results(for: store) {
					locations.append(location)
				}
				return locations
			}
			recorded.append(locations)
		}
		return Route(recorded: recorded)
	}

	private func routeSamples(_ id: Ride.ID, limit: Int? = nil) async throws -> [HKWorkoutRoute] {
		guard let workout = workouts[id] else {
			throw RideSourceError.rideMissing
		}
		let query = HKSampleQueryDescriptor(
			predicates: [.workoutRoute(HKQuery.predicateForObjects(from: workout))],
			sortDescriptors: [SortDescriptor(\.startDate)],
			limit: limit)
		return try await translatingErrors { try await query.result(for: store) }
	}

	private func translatingErrors<T>(_ read: () async throws -> T) async throws -> T {
		do {
			return try await read()
		} catch let error as HKError where error.code == .errorDatabaseInaccessible {
			throw RideSourceError.locked
		}
	}
}

private extension Ride {

	init(_ workout: HKWorkout) {
		let revision = workout.sourceRevision
		self.init(
			id: workout.uuid,
			start: workout.startDate,
			end: workout.endDate,
			duration: workout.duration,
			distance: workout.statistics(for: HKQuantityType(.distanceCycling))?
				.sumQuantity()?.doubleValue(for: .meter()),
			sourceName: revision.source.name,
			device: workout.device?.hardwareVersion ?? revision.productType ?? workout.device?.name)
	}
}
