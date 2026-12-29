import Foundation
import Observation
import UIKit

/// What the app shows. The server decides which rides are known, the app itself does not remember any.
@MainActor
@Observable
final class RideStore {

	enum Connection: Equatable {
		case missing
		case checking
		case ready
		case failed(String)
	}

	enum RideState: Equatable {
		case checking
		/// The server could not be asked.
		case unknown
		case new
		case sending
		case sent
		case known
		case noRoute
		case failed(String)
	}

	struct Progress: Equatable {
		var done: Int
		let total: Int
	}

	private(set) var rides: [Ride] = []
	private(set) var connection = Connection.checking
	private(set) var isLoading = true
	private(set) var healthError: String?
	/// Nil if nothing is being sent.
	private(set) var progress: Progress?
	/// The result of the last sending.
	private(set) var message: String?

	let settings: ServerSettings

	private var states: [Ride.ID: RideState] = [:]
	private let source: any RideSource
	private let session: URLSession
	private var loading: Task<Void, Never>?
	private var sending: Task<Void, Never>?
	private var running: Task<Void, Never>?
	private var runsAgain = false
	/// After that a ride is sent as it is.
	private static let longestWaitForRoute: TimeInterval = 24 * 60 * 60

	init(source: any RideSource, settings: ServerSettings, session: URLSession = RideApi.defaultSession) {
		self.source = source
		self.settings = settings
		self.session = session
	}

	var newRides: [Ride] {
		rides.filter { state(of: $0) == .new }
	}

	func state(of ride: Ride) -> RideState {
		states[ride.id] ?? .checking
	}

	func canSend(_ ride: Ride) -> Bool {
		guard connection == .ready, progress == nil else {
			return false
		}
		switch state(of: ride) {
		case .new, .failed: return true
		default: return false
		}
	}

	func route(of ride: Ride) async throws -> Route {
		try await source.route(ride.id)
	}

	// MARK: - Loading

	func refresh() async {
		guard progress == nil else {
			return
		}
		loading?.cancel()
		// an own task, because SwiftUI cancels the one of a pull to refresh when the view changes
		let task = Task { await load() }
		loading = task
		await task.value
	}

	/// For everything that happens without the user. Returns when nothing is left to do, because iOS then stops the app.
	/// - Parameter isVisible: Health also reports while the app is open, that does not count as a run in the background
	func runInBackground(isVisible: Bool = false) async {
		guard settings.automaticSince != nil else {
			return
		}
		if let running {
			// Health reports the workout and its route separately, the second one must not get lost
			runsAgain = true
			await running.value
			return
		}
		let task = Task {
			await sending?.value
			message = nil
			repeat {
				runsAgain = false
				await sending?.value
				await refresh()
				await sending?.value
			} while runsAgain
			running = nil
		}
		running = task
		await task.value
		if !isVisible {
			settings.lastBackgroundRun = (Date(), backgroundResult)
		}
	}

	private var backgroundResult: String {
		if let healthError {
			return healthError
		}
		if case .failed(let reason) = connection {
			return reason
		}
		return message ?? "Keine neuen Fahrten."
	}

	private func load() async {
		isLoading = true
		connection = .checking
		message = nil
		await loadRides()
		guard !Task.isCancelled else {
			return
		}
		let known = await loadKnownIds()
		guard !Task.isCancelled else {
			return
		}
		await updateStates(known: known)
		if !Task.isCancelled {
			isLoading = false
			sendAutomatically()
		}
	}

	private func loadRides() async {
		do {
			try await source.requestAccess()
			let found = try await source.rides()
			if !Task.isCancelled {
				rides = found
				healthError = nil
			}
		} catch {
			if !Task.isCancelled {
				healthError = error.localizedDescription
			}
		}
	}

	private func loadKnownIds() async -> Set<UUID>? {
		do {
			guard let api = try api() else {
				connection = .missing
				return nil
			}
			let known = try await api.knownIds()
			if !Task.isCancelled {
				connection = .ready
			}
			return known
		} catch {
			if !Task.isCancelled {
				connection = .failed(error.localizedDescription)
			}
			return nil
		}
	}

	private func updateStates(known: Set<UUID>?) async {
		for ride in rides {
			if let known, known.contains(ride.id) {
				if states[ride.id] != .sent {
					states[ride.id] = .known
				}
				continue
			}
			let state: RideState
			do {
				if try await source.hasRoute(ride.id) {
					state = known == nil ? .unknown : .new
				} else {
					state = .noRoute
				}
			} catch {
				state = .failed(error.localizedDescription)
			}
			guard !Task.isCancelled else {
				return
			}
			states[ride.id] = state
		}
	}

	private func api() throws -> RideApi? {
		guard let address = settings.address, let token = try settings.token() else {
			return nil
		}
		return RideApi(base: try ServerAddress.parse(address), token: token, session: session)
	}

	// MARK: - Sending

	func sendAll() {
		// oldest first, so that a cancelled transfer has no holes
		send(newRides.sorted { $0.start < $1.start })
	}

	private func sendAutomatically() {
		guard let since = settings.automaticSince, connection == .ready, healthError == nil else {
			return
		}
		send(newRides.filter { $0.end >= since }.sorted { $0.start < $1.start }, automatically: true)
	}

	func send(_ ride: Ride) {
		send([ride])
	}

	func cancelSending() {
		sending?.cancel()
	}

	/// For the tests.
	func waitUntilSent() async {
		await sending?.value
	}

	private func send(_ selected: [Ride], automatically: Bool = false) {
		guard progress == nil, !isLoading, !selected.isEmpty else {
			return
		}
		progress = Progress(done: 0, total: selected.count)
		message = nil
		sending = Task {
			// otherwise iOS stops it as soon as the user leaves the app
			let background = UIApplication.shared.beginBackgroundTask { self.sending?.cancel() }
			message = await transfer(selected, automatically: automatically)
			UIApplication.shared.endBackgroundTask(background)
			progress = nil
		}
	}

	private func transfer(_ selected: [Ride], automatically: Bool) async -> String {
		var sent = 0
		var known = 0
		var withoutRoute = 0
		var waiting = 0
		var failed = 0
		var failedInARow = 0
		var stopped: String?

		for ride in selected {
			guard !Task.isCancelled else {
				break
			}
			states[ride.id] = .sending
			do {
				guard let api = try api() else {
					states[ride.id] = .new
					stopped = "Trag zuerst Server und Token ein."
					break
				}
				let route = try await source.route(ride.id)
				let mayGrow = ride.end.timeIntervalSinceNow > -Self.longestWaitForRoute && !route.isComplete(until: ride.end)
				if automatically && mayGrow {
					// the server would not accept the rest later
					states[ride.id] = .new
					waiting += 1
				} else if route.isUsable {
					switch try await api.upload(id: ride.id, gpx: await Self.gpx(route)) {
					case .new, .replaced:
						states[ride.id] = .sent
						sent += 1
					case .duplicate, .known:
						states[ride.id] = .known
						known += 1
					}
				} else {
					states[ride.id] = .noRoute
					withoutRoute += 1
				}
				failedInARow = 0
			} catch {
				if Task.isCancelled {
					states[ride.id] = .new
					break
				}
				if let error = error as? RideApi.Failure, error.affectsAllRides {
					states[ride.id] = .new
					stopped = error.localizedDescription
					break
				}
				states[ride.id] = .failed(error.localizedDescription)
				failed += 1
				failedInARow += 1
			}
			progress?.done += 1
			// the storage may be full, which the server does not tell apart from an unreadable ride
			if failedInARow == 3 {
				stopped = "Drei Fehler nacheinander, deshalb angehalten."
				break
			}
		}

		var counts: [String] = []
		if sent > 0 { counts.append("\(sent) gesendet") }
		if known > 0 { counts.append("\(known) schon vorhanden") }
		if withoutRoute > 0 { counts.append("\(withoutRoute) ohne GPS") }
		if waiting > 0 { counts.append("\(waiting) noch ohne vollständige Route") }
		if failed > 0 { counts.append("\(failed) fehlgeschlagen") }
		let result = counts.isEmpty ? "Nichts gesendet" : counts.joined(separator: ", ")
		if let stopped {
			return "\(stopped) \(result)."
		}
		return Task.isCancelled ? "Abgebrochen: \(result)." : "Fertig: \(result)."
	}

	/// Long rides have tens of thousands of points, too much work for the main thread.
	@concurrent
	private static func gpx(_ route: Route) async -> Data {
		GpxWriter.write(route)
	}
}
