import Foundation

/// Answers the requests of a session without a network. Each stub has its own host, so tests can run in parallel.
final class StubServer: Sendable {

	struct Answer: Sendable {
		var status = 200
		var body = ""
		var headers: [String: String] = [:]
		var error: URLError.Code?
	}

	struct Received: Sendable {
		let request: URLRequest
		let body: Data
	}

	let url: URL
	let session: URLSession

	init(_ handler: @escaping @Sendable (Received) async -> Answer) {
		let host = "\(UUID().uuidString.lowercased()).example.org"
		url = URL(string: "https://\(host)/app")!
		let configuration = URLSessionConfiguration.ephemeral
		configuration.protocolClasses = [StubProtocol.self]
		session = URLSession(configuration: configuration)
		StubProtocol.register(host) { [self] in
			received.append($0)
			return await handler($0)
		}
	}

	private let received = Log()

	var requests: [Received] {
		received.all
	}
}

private final class Log: @unchecked Sendable {
	private let lock = NSLock()
	private var entries: [StubServer.Received] = []

	func append(_ entry: StubServer.Received) {
		lock.withLock { entries.append(entry) }
	}

	var all: [StubServer.Received] {
		lock.withLock { entries }
	}
}

private final class StubProtocol: URLProtocol, @unchecked Sendable {

	typealias Handler = @Sendable (StubServer.Received) async -> StubServer.Answer

	private static let lock = NSLock()
	nonisolated(unsafe) private static var handlers: [String: Handler] = [:]
	private var answering: Task<Void, Never>?

	static func register(_ host: String, handler: @escaping Handler) {
		lock.withLock { handlers[host] = handler }
	}

	override class func canInit(with request: URLRequest) -> Bool {
		true
	}

	override class func canonicalRequest(for request: URLRequest) -> URLRequest {
		request
	}

	override func startLoading() {
		let url = request.url!
		guard let handler = Self.lock.withLock({ Self.handlers[url.host()!] }) else {
			client?.urlProtocol(self, didFailWithError: URLError(.cannotFindHost))
			return
		}
		let received = StubServer.Received(request: request, body: Self.body(of: request))
		answering = Task {
			let answer = await handler(received)
			guard !Task.isCancelled else {
				return
			}
			if let error = answer.error {
				client?.urlProtocol(self, didFailWithError: URLError(error))
				return
			}
			let response = HTTPURLResponse(
				url: url, statusCode: answer.status, httpVersion: nil, headerFields: answer.headers)!
			client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
			client?.urlProtocol(self, didLoad: Data(answer.body.utf8))
			client?.urlProtocolDidFinishLoading(self)
		}
	}

	override func stopLoading() {
		answering?.cancel()
	}

	/// The session hands the body over as a stream.
	private static func body(of request: URLRequest) -> Data {
		guard let stream = request.httpBodyStream else {
			return request.httpBody ?? Data()
		}
		stream.open()
		defer { stream.close() }
		var data = Data()
		var buffer = [UInt8](repeating: 0, count: 4096)
		while case let count = stream.read(&buffer, maxLength: buffer.count), count > 0 {
			data.append(contentsOf: buffer.prefix(count))
		}
		return data
	}
}
