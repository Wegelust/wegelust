import SwiftUI

@main
struct WegelustApp: App {

	@UIApplicationDelegateAdaptor private var delegate: AppDelegate
	@Environment(\.scenePhase) private var scenePhase

	var body: some Scene {
		WindowGroup {
			if AppDelegate.isRunningUnitTests {
				// the tests must not trigger the permission dialogs
				Color.clear
			} else {
				RideListView(store: delegate.store) { delegate.background?.update() }
			}
		}
		.onChange(of: scenePhase) { _, phase in
			if phase == .background {
				delegate.background?.scheduleRefresh()
			}
		}
		.backgroundTask(.appRefresh(BackgroundSync.refreshTask)) {
			await delegate.background?.refresh()
		}
	}
}

/// iOS may start the app without showing it, then only this is called.
@MainActor
final class AppDelegate: NSObject, UIApplicationDelegate {

	let store: RideStore
	/// Nil with made-up rides and in unit tests.
	let background: BackgroundSync?

	override init() {
		#if DEBUG
		if ProcessInfo.processInfo.arguments.contains("-demo") {
			store = RideStore(source: DemoRides(), settings: DemoRides.settings())
			background = nil
			super.init()
			return
		}
		#endif
		store = RideStore(source: HealthRides(), settings: ServerSettings())
		background = Self.isRunningUnitTests ? nil : BackgroundSync(store: store)
		super.init()
	}

	func application(
		_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]? = nil
	) -> Bool {
		// Health only delivers in the background if somebody is listening right after the start
		background?.update()
		return true
	}

	static var isRunningUnitTests: Bool {
		#if DEBUG
		NSClassFromString("XCTestCase") != nil
		#else
		false
		#endif
	}
}
