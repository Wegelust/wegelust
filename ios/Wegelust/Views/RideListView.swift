import SwiftUI

struct RideListView: View {

	let store: RideStore
	let onSettingsChange: () -> Void
	@Environment(\.scenePhase) private var scenePhase
	@State private var showsSettings = false
	@State private var wasInBackground = false

	var body: some View {
		NavigationStack {
			List {
				Section {
					ConnectionRow(connection: store.connection) { showsSettings = true }
					SendRow(store: store)
				}
				ridesSection
			}
			.navigationTitle("Wegelust")
			.navigationDestination(for: Ride.self) { RideDetailView(store: store, ride: $0) }
			.toolbar {
				Button("Einstellungen", systemImage: "gearshape") { showsSettings = true }
					.disabled(store.progress != nil)
			}
			.refreshable { await store.refresh() }
			.sheet(isPresented: $showsSettings) {
				SettingsView(settings: store.settings) {
					onSettingsChange()
					Task { await store.refresh() }
				}
			}
		}
		.task { await store.refresh() }
		.onChange(of: scenePhase) { _, phase in
			// dialogs of the system also make the app inactive, but that is not a return
			if phase == .background {
				wasInBackground = true
			} else if phase == .active, wasInBackground {
				wasInBackground = false
				Task { await store.refresh() }
			}
		}
		.onChange(of: store.progress != nil) { _, isSending in
			// a locked iPhone pauses the app and closes Health
			UIApplication.shared.isIdleTimerDisabled = isSending
		}
	}

	@ViewBuilder
	private var ridesSection: some View {
		if let error = store.healthError {
			Section("Fahrten aus Health") {
				Label(error, systemImage: "exclamationmark.triangle")
			}
		} else if store.rides.isEmpty {
			Section("Fahrten aus Health") {
				if store.isLoading {
					ProgressView()
				} else {
					VStack(alignment: .leading, spacing: 8) {
						Text("Keine Radfahrten gefunden").font(.headline)
						Text("Hast du schon welche mit der Watch aufgenommen? \(HealthHint.text)")
							.foregroundStyle(.secondary)
					}
				}
			}
		} else {
			Section {
				ForEach(store.rides) { ride in
					NavigationLink(value: ride) {
						RideRow(ride: ride, state: store.state(of: ride))
					}
				}
			} header: {
				Text("Fahrten aus Health")
			} footer: {
				if store.rides.allSatisfy({ store.state(of: $0) == .noRoute }) {
					Text("Alle ohne GPS? Vielleicht darf Wegelust die Trainingsstrecken nicht lesen. \(HealthHint.text)")
				}
			}
		}
	}
}

/// Health does not tell whether the user has denied the access.
enum HealthHint {
	static let text = "Prüfe den Zugriff in der App „Einstellungen“ unter Apps → Health → Datenzugriff & Geräte → Wegelust und erlaube dort alles."
}

private struct ConnectionRow: View {

	let connection: RideStore.Connection
	let openSettings: () -> Void

	var body: some View {
		switch connection {
		case .missing:
			Button("Server und Token eintragen", systemImage: "server.rack", action: openSettings)
		case .checking:
			Label {
				Text("Frage den Server …")
			} icon: {
				ProgressView()
			}
		case .ready:
			Label("Mit Wegelust verbunden", systemImage: "checkmark.circle")
		case .failed(let reason):
			Label {
				Text(reason)
			} icon: {
				Image(systemName: "exclamationmark.triangle").foregroundStyle(.red)
			}
		}
	}
}

private struct SendRow: View {

	let store: RideStore

	var body: some View {
		if let progress = store.progress {
			VStack(alignment: .leading, spacing: 8) {
				ProgressView(value: Double(progress.done), total: Double(progress.total)) {
					Text("Sende Fahrt \(min(progress.done + 1, progress.total)) von \(progress.total) …")
				}
				Button("Abbrechen", role: .cancel) { store.cancelSending() }
			}
		} else if store.connection == .ready {
			let count = store.newRides.count
			if store.isLoading {
				Text("Suche neue Fahrten …").foregroundStyle(.secondary)
			} else if count > 0 {
				Button(count == 1 ? "1 neue Fahrt senden" : "\(count) neue Fahrten senden", systemImage: "arrow.up.circle") {
					store.sendAll()
				}
			} else if !store.rides.isEmpty {
				Text("Keine neuen Fahrten").foregroundStyle(.secondary)
			}
		}
		if let message = store.message {
			Text(message)
		}
	}
}

private struct RideRow: View {

	let ride: Ride
	let state: RideStore.RideState

	var body: some View {
		VStack(alignment: .leading, spacing: 4) {
			Text(Format.dayAndTime(ride.start)).font(.headline)
			HStack {
				Text([ride.distance.map(Format.distance), Format.duration(ride.duration)]
					.compactMap(\.self).joined(separator: " · "))
					.foregroundStyle(.secondary)
				Spacer()
				StateLabel(state: state)
			}
			.font(.subheadline)
			if case .failed(let reason) = state {
				Text(reason).font(.footnote).foregroundStyle(.red)
			}
		}
	}
}

struct StateLabel: View {

	let state: RideStore.RideState

	var body: some View {
		Text(text).foregroundStyle(color)
	}

	private var text: String {
		switch state {
		case .checking: "…"
		case .unknown: "nicht geprüft"
		case .new: "neu"
		case .sending: "wird gesendet"
		case .sent: "gesendet"
		case .known: "schon vorhanden"
		case .noRoute: "ohne GPS"
		case .failed: "Fehler"
		}
	}

	private var color: Color {
		switch state {
		case .new, .sending, .sent: .accentColor
		case .failed: .red
		default: .secondary
		}
	}
}
