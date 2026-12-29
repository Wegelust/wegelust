import SwiftUI

struct SettingsView: View {

	private enum TestResult {
		case running
		case succeeded(Int)
		case failed(String)
	}

	let settings: ServerSettings
	let onChange: () -> Void

	@Environment(\.dismiss) private var dismiss
	@State private var address = ""
	@State private var newToken = ""
	@State private var hasToken = false
	@State private var isAutomatic = false
	@State private var problem: String?
	@State private var testResult: TestResult?
	@State private var test: Task<Void, Never>?

	var body: some View {
		NavigationStack {
			Form {
				Section {
					TextField("https://wegelust.example.org", text: $address)
						.keyboardType(.URL)
						.textContentType(.URL)
						.textInputAutocapitalization(.never)
						.autocorrectionDisabled()
						.accessibilityLabel("Adresse")
				} header: {
					Text("Adresse des Servers")
				} footer: {
					// verbatim, otherwise the example becomes a link
					Text(verbatim: "http geht nur im eigenen Netz, z. B. http://192.168.1.20:8080.")
				}
				Section {
					// not a SecureField, because iOS would offer to save the token as a password
					TextField(hasToken ? "Gespeichert, neuen eingeben" : "Token einfügen", text: $newToken)
						.keyboardType(.asciiCapable)
						.textInputAutocapitalization(.never)
						.autocorrectionDisabled()
						.accessibilityLabel("Token")
					if hasToken {
						Button("Token entfernen", role: .destructive, action: removeToken)
					}
				} header: {
					Text("Token")
				} footer: {
					Text("Den Token erstellst du in Wegelust unter „Einstellungen → Verbundene Dienste → Apple Watch“.")
				}
				Section {
					Button("Verbindung testen", action: runTest)
						.disabled(isIncomplete)
					switch testResult {
					case .running: ProgressView()
					case .succeeded(let count):
						Label("Verbunden, \(count) \(count == 1 ? "Fahrt" : "Fahrten") bekannt", systemImage: "checkmark.circle")
					case .failed(let reason): Text(reason).foregroundStyle(.red)
					case nil: EmptyView()
					}
				}
				Section {
					Toggle("Neue Fahrten automatisch senden", isOn: $isAutomatic)
					if isAutomatic, UIApplication.shared.backgroundRefreshStatus != .available {
						// Health then also denies the access
						Text("Im Hintergrund geht es erst, wenn du in der App „Einstellungen“ unter Allgemein → Hintergrundaktualisierung Wegelust einschaltest.")
							.foregroundStyle(.red)
					}
					if isAutomatic, let last = settings.lastBackgroundRun {
						LabeledContent("Zuletzt im Hintergrund", value: Format.dayAndTime(last.date))
						Text(last.result).foregroundStyle(.secondary)
					}
				} footer: {
					Text("Gilt für Fahrten ab dem Einschalten, ältere sendest du in der Übersicht. Beim Öffnen der App gehen sie sofort raus, im Hintergrund bestimmt iOS den Zeitpunkt.")
				}
				if let problem {
					Section { Text(problem).foregroundStyle(.red) }
				}
			}
			.navigationTitle("Einstellungen")
			.navigationBarTitleDisplayMode(.inline)
			.toolbar {
				ToolbarItem(placement: .cancellationAction) {
					Button("Abbrechen") { dismiss() }
				}
				ToolbarItem(placement: .confirmationAction) {
					Button("Speichern", action: save).disabled(isIncomplete)
				}
			}
			.onAppear {
				address = settings.address ?? ""
				isAutomatic = settings.automaticSince != nil
				attempt { hasToken = try settings.token() != nil }
			}
			.onChange(of: address) { clearResult() }
			.onChange(of: newToken) { clearResult() }
			.onDisappear { test?.cancel() }
		}
	}

	private var trimmedToken: String {
		newToken.trimmingCharacters(in: .whitespacesAndNewlines)
	}

	private var isIncomplete: Bool {
		address.isEmpty || trimmedToken.isEmpty && !hasToken
	}

	/// The result belongs to what was entered before.
	private func clearResult() {
		test?.cancel()
		testResult = nil
		problem = nil
	}

	private func runTest() {
		clearResult()
		testResult = .running
		test = Task {
			let result: TestResult
			do {
				let token = trimmedToken.isEmpty ? try settings.token() ?? "" : trimmedToken
				let known = try await RideApi(base: ServerAddress.parse(address), token: token).knownIds()
				result = .succeeded(known.count)
			} catch {
				result = .failed(error.localizedDescription)
			}
			if !Task.isCancelled {
				testResult = result
			}
		}
	}

	private func save() {
		attempt {
			let url = try ServerAddress.parse(address)
			if !trimmedToken.isEmpty {
				try settings.saveToken(trimmedToken)
			}
			settings.address = url.absoluteString
			settings.automaticSince = isAutomatic ? settings.automaticSince ?? Date() : nil
			onChange()
			dismiss()
		}
	}

	private func removeToken() {
		attempt {
			try settings.saveToken(nil)
			hasToken = false
			onChange()
		}
	}

	private func attempt(_ action: () throws -> Void) {
		do {
			try action()
		} catch {
			problem = error.localizedDescription
		}
	}
}
