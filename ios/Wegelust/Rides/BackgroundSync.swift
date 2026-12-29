import BackgroundTasks
import HealthKit
import OSLog
import UIKit

/// Lets iOS wake the app for new rides. Health does so when they arrive, but that needs a permission of Apple and an
/// unlocked iPhone. The regular refresh finds what was missed, whenever iOS thinks that it is a good time.
@MainActor
final class BackgroundSync {

	nonisolated static let refreshTask = "de.wegelust.rides.refresh"
	private static let log = Logger(subsystem: "de.wegelust.rides", category: "background")
	private static let types: [HKSampleType] = [HKObjectType.workoutType(), HKSeriesType.workoutRoute()]

	private let store: RideStore
	private let health = HKHealthStore()
	private var queries: [HKObserverQuery] = []

	init(store: RideStore) {
		self.store = store
	}

	/// Starts or stops, depending on the settings.
	func update() {
		guard HKHealthStore.isHealthDataAvailable() else {
			return
		}
		guard store.settings.automaticSince != nil else {
			stop()
			return
		}
		guard queries.isEmpty else {
			return
		}
		queries = Self.types.map { type in
			HKObserverQuery(sampleType: type, predicate: nil) { [weak self] _, completion, error in
				let finished = Completion(call: completion)
				Task { @MainActor in
					if error == nil {
						await self?.store.runInBackground(isVisible: UIApplication.shared.applicationState == .active)
					}
					// also after a failure, because Health gives up on apps that do not answer
					finished.call()
				}
			}
		}
		queries.forEach(health.execute)
		Task {
			for type in Self.types {
				do {
					try await health.enableBackgroundDelivery(for: type, frequency: .immediate)
				} catch {
					Self.log.error("No delivery in the background: \(error.localizedDescription, privacy: .public)")
				}
			}
		}
	}

	private func stop() {
		queries.forEach(health.stop)
		queries = []
		BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: Self.refreshTask)
		Task { try? await health.disableAllBackgroundDelivery() }
	}

	func scheduleRefresh() {
		guard store.settings.automaticSince != nil else {
			return
		}
		let request = BGAppRefreshTaskRequest(identifier: Self.refreshTask)
		request.earliestBeginDate = Date(timeIntervalSinceNow: 30 * 60)
		do {
			try BGTaskScheduler.shared.submit(request)
		} catch {
			Self.log.error("No refresh in the background: \(error.localizedDescription, privacy: .public)")
		}
	}

	func refresh() async {
		scheduleRefresh()
		await store.runInBackground()
	}

	/// Health allows to call it from any thread, but does not declare that.
	private struct Completion: @unchecked Sendable {
		let call: HKObserverQueryCompletionHandler
	}
}
