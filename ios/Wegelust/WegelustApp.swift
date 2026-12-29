import SwiftUI

@main
struct WegelustApp: App {

	@State private var store = RideStore.forLaunch()

	var body: some Scene {
		WindowGroup {
			if isRunningUnitTests {
				// the tests must not trigger the permission dialogs
				Color.clear
			} else {
				RideListView(store: store)
			}
		}
	}

	private var isRunningUnitTests: Bool {
		#if DEBUG
		NSClassFromString("XCTestCase") != nil
		#else
		false
		#endif
	}
}

private extension RideStore {

	static func forLaunch() -> RideStore {
		#if DEBUG
		if ProcessInfo.processInfo.arguments.contains("-demo") {
			return RideStore(source: DemoRides(), settings: DemoRides.settings())
		}
		#endif
		return RideStore(source: HealthRides(), settings: ServerSettings())
	}
}
