import Foundation

struct RideApi: Sendable {

	enum Outcome: String, Decodable, Sendable {
		case new = "NEW"
		case duplicate = "DUPLICATE"
		case replaced = "REPLACED"
		case known = "KNOWN"
	}

	enum Failure: LocalizedError, Equatable {
		case unauthorized
		case rejected(String?)
		case tooManyRequests
		case tooLarge
		case redirected(String?)
		case unexpectedStatus(Int)
		case unexpectedAnswer
		case notReachable
		case notSecure

		/// Then there is no use in trying the next ride.
		var affectsAllRides: Bool {
			switch self {
			case .rejected, .tooLarge, .unexpectedStatus: false
			default: true
			}
		}

		var errorDescription: String? {
			switch self {
			case .unauthorized:
				"Der Token ist falsch oder wurde widerrufen."
			case .rejected(let detail):
				detail ?? "Der Server hat die Fahrt abgelehnt."
			case .tooManyRequests:
				"Zu viele Anfragen. Versuche es später noch einmal."
			case .tooLarge:
				"Die Fahrt ist größer als 25 MB."
			case .redirected(let host):
				"Der Server leitet weiter\(host.map { " auf \($0)" } ?? ""). Prüfe die Adresse."
			case .unexpectedStatus(404):
				"Hier nimmt kein Wegelust Fahrten an. Prüfe die Adresse."
			case .unexpectedStatus(let status):
				"Der Server meldet einen Fehler (\(status))."
			case .unexpectedAnswer:
				"Die Antwort kommt nicht von Wegelust. Prüfe die Adresse."
			case .notReachable:
				"Der Server ist nicht erreichbar. Prüfe Adresse und WLAN und ob Wegelust in den Einstellungen das lokale Netzwerk nutzen darf."
			case .notSecure:
				"Keine sichere Verbindung zum Server. Prüfe sein Zertifikat."
			}
		}
	}

	static let maximumSize = 25_000_000

	/// Keeps neither cookies nor answers.
	static let defaultSession: URLSession = {
		let configuration = URLSessionConfiguration.ephemeral
		configuration.httpShouldSetCookies = false
		configuration.urlCache = nil
		return URLSession(configuration: configuration)
	}()

	let base: URL
	let token: String
	var session = RideApi.defaultSession

	/// The rides that must not be sent again, including the ones the user has deleted in Wegelust.
	func knownIds() async throws -> Set<UUID> {
		struct Answer: Decodable {
			let ids: [String]
		}
		let answer: Answer = try await answer(to: request())
		return Set(answer.ids.compactMap(UUID.init))
	}

	func upload(id: UUID, gpx: Data) async throws -> Outcome {
		struct Answer: Decodable {
			let outcome: Outcome
		}
		guard gpx.count <= Self.maximumSize else {
			throw Failure.tooLarge
		}
		var request = request(URLQueryItem(name: "id", value: id.uuidString))
		request.httpMethod = "POST"
		request.setValue("application/gpx+xml", forHTTPHeaderField: "Content-Type")
		request.httpBody = gpx
		let answer: Answer = try await answer(to: request)
		return answer.outcome
	}

	private func request(_ items: URLQueryItem...) -> URLRequest {
		let url = base.appending(path: "api/rides")
			.appending(queryItems: [URLQueryItem(name: "source", value: "APPLE_HEALTH")] + items)
		var request = URLRequest(url: url)
		request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
		request.setValue("application/json, application/problem+json", forHTTPHeaderField: "Accept")
		return request
	}

	private func answer<T: Decodable>(to request: URLRequest) async throws -> T {
		let (data, response) = try await send(request)
		guard let response = response as? HTTPURLResponse else {
			throw Failure.unexpectedAnswer
		}
		switch response.statusCode {
		case 200:
			guard let answer = try? JSONDecoder().decode(T.self, from: data) else {
				throw Failure.unexpectedAnswer
			}
			return answer
		case 300..<400:
			let target = response.value(forHTTPHeaderField: "Location").flatMap { URL(string: $0) }
			throw Failure.redirected(target?.host())
		case 401:
			throw Failure.unauthorized
		case 422:
			throw Failure.rejected(try? JSONDecoder().decode(Problem.self, from: data).detail)
		case 429:
			throw Failure.tooManyRequests
		default:
			throw Failure.unexpectedStatus(response.statusCode)
		}
	}

	private func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
		do {
			return try await session.data(for: request, delegate: NoRedirects())
		} catch let error as URLError {
			switch error.code {
			case .cancelled:
				throw CancellationError()
			case .secureConnectionFailed, .serverCertificateUntrusted, .serverCertificateHasBadDate,
				.serverCertificateHasUnknownRoot, .serverCertificateNotYetValid,
				.appTransportSecurityRequiresSecureConnection:
				throw Failure.notSecure
			default:
				throw Failure.notReachable
			}
		}
	}

	private struct Problem: Decodable {
		let detail: String?
	}

	/// The token must not reach another server, and a redirected upload would lose its content anyway.
	private final class NoRedirects: NSObject, URLSessionTaskDelegate {
		func urlSession(
			_ session: URLSession, task: URLSessionTask,
			willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest
		) async -> URLRequest? {
			nil
		}
	}
}
