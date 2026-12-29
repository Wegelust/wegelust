import SwiftUI

struct RideDetailView: View {

	private enum Content {
		case loading
		case loaded(RouteQuality)
		case failed(String)
	}

	let store: RideStore
	let ride: Ride
	@State private var content = Content.loading

	var body: some View {
		List {
			Section {
				LabeledContent("Status") { StateLabel(state: store.state(of: ride)) }
				if case .failed(let reason) = store.state(of: ride) {
					Text(reason).foregroundStyle(.red)
				}
				if store.state(of: ride) == .sending {
					Button("Abbrechen", role: .cancel) { store.cancelSending() }
				} else if store.canSend(ride) {
					Button("Diese Fahrt senden", systemImage: "arrow.up.circle") { store.send(ride) }
				}
				if store.progress == nil, let message = store.message {
					Text(message)
				}
			}
			Section("Laut Health") {
				LabeledContent("Start", value: Format.time(ride.start))
				LabeledContent("Ende", value: Format.time(ride.end))
				LabeledContent("Dauer ohne Pausen", value: Format.duration(ride.duration))
				LabeledContent("Strecke", value: ride.distance.map(Format.distance) ?? "unbekannt")
				LabeledContent("Quelle", value: ride.sourceName)
				if let device = ride.device {
					LabeledContent("Gerät", value: device)
				}
			}
			Section("GPS-Route") {
				switch content {
				case .loading:
					ProgressView()
				case .failed(let reason):
					Text(reason).foregroundStyle(.red)
				case .loaded(let quality) where quality.points == 0:
					Text("Keine Route in Health. Vielleicht kommt sie noch von der Watch.")
				case .loaded(let quality):
					QualityRows(quality: quality, recordedDistance: ride.distance)
				}
			}
		}
		.navigationTitle(Format.day(ride.start))
		.navigationBarTitleDisplayMode(.inline)
		.task {
			do {
				content = .loaded(await Self.quality(of: try await store.route(of: ride)))
			} catch {
				content = .failed(error.localizedDescription)
			}
		}
	}

	/// Long rides have tens of thousands of points, too much work for the main thread.
	@concurrent
	private static func quality(of route: Route) async -> RouteQuality {
		RouteQuality(route)
	}
}

private struct QualityRows: View {

	let quality: RouteQuality
	let recordedDistance: Double?

	var body: some View {
		LabeledContent("Punkte", value: Format.count(quality.points))
		if quality.droppedPoints > 0 {
			LabeledContent("Aussortierte Punkte", value: Format.count(quality.droppedPoints))
		}
		if let start = quality.start, let end = quality.end {
			LabeledContent("Erster Punkt", value: Format.time(start))
			LabeledContent("Letzter Punkt", value: Format.time(end))
		}
		LabeledContent("Länge", value: Format.distance(quality.length))
		if let recordedDistance, recordedDistance > 0 {
			LabeledContent("Abweichung von Health", value: Format.deviation(of: quality.length, from: recordedDistance))
		}
		if let gap = quality.largestGap {
			LabeledContent("Größte Lücke", value: "\(Format.duration(gap.duration)) um \(Format.time(gap.start))")
		}
		LabeledContent("Höhe", value: elevation)
	}

	private var elevation: String {
		switch quality.pointsWithElevation {
		case 0: "fehlt"
		case quality.points: "vorhanden"
		default: "bei \(Format.count(quality.pointsWithElevation)) Punkten"
		}
	}
}
