import CoreLocation
import Testing
@testable import Wegelust

private let start = Date(timeIntervalSince1970: 1_798_542_000)

private func location(
	_ seconds: Double, latitude: Double = 49, longitude: Double = 8.4,
	altitude: Double = 115, horizontal: Double = 5, vertical: Double = 3
) -> CLLocation {
	CLLocation(
		coordinate: CLLocationCoordinate2D(latitude: latitude, longitude: longitude),
		altitude: altitude, horizontalAccuracy: horizontal, verticalAccuracy: vertical,
		timestamp: start.addingTimeInterval(seconds))
}

private func seconds(_ route: Route) -> [[Double]] {
	route.segments.map { $0.map { $0.time.timeIntervalSince(start) } }
}

struct RouteTests {

	@Test func sortsRouteSamplesByTime() {
		let route = Route(recorded: [[location(10), location(11)], [], [location(0), location(1)]])
		#expect(seconds(route) == [[0, 1], [10, 11]])
		#expect(route.droppedPoints == 0)
	}

	@Test func dropsInvalidAndRepeatedPoints() {
		let route = Route(recorded: [[
			location(0, horizontal: -1), location(1), location(1), location(3), location(2), location(4, latitude: 91),
		]])
		#expect(seconds(route) == [[1, 2, 3]])
		#expect(route.droppedPoints == 3)
	}

	@Test func dropsWhatOverlapsWithTheSampleBefore() {
		let route = Route(recorded: [[location(0), location(5)], [location(4), location(5), location(6)], [location(3)]])
		#expect(seconds(route) == [[0, 5], [6]])
	}

	@Test func keepsElevationOnlyIfValid() {
		let route = Route(recorded: [[location(0), location(1, vertical: -1), location(2, vertical: 0)]])
		#expect(route.points.map(\.elevation) == [115, nil, nil])
	}

	@Test func needsTwoPoints() {
		#expect(!Route(recorded: []).isUsable)
		#expect(!Route(recorded: [[location(0)]]).isUsable)
		#expect(Route(recorded: [[location(0), location(1)]]).isUsable)
	}

	@Test func measuresTheQuality() {
		let quality = RouteQuality(Route(recorded: [
			[location(0), location(1, latitude: 49.001), location(8, latitude: 49.002, vertical: -1)],
			[location(9, latitude: 49.003), location(9)],
		]))
		#expect(quality.points == 4)
		#expect(quality.droppedPoints == 1)
		#expect(quality.pointsWithElevation == 3)
		#expect(quality.start == start)
		#expect(quality.end == start.addingTimeInterval(9))
		#expect(abs(quality.length - 333.6) < 0.1)
		#expect(quality.largestGap == .init(start: start.addingTimeInterval(1), duration: 7))
	}

	@Test func measuresAnEmptyRoute() {
		let quality = RouteQuality(Route(recorded: []))
		#expect(quality.points == 0)
		#expect(quality.largestGap == nil)
	}
}

struct GpxWriterTests {

	@Test func writesSegmentsWithTimeAndElevation() {
		let route = Route(recorded: [
			[location(0, latitude: 49.1234567, longitude: -0.00001), location(0.05, altitude: 115.126)],
			[location(60.5, vertical: -1)],
		])
		#expect(String(decoding: GpxWriter.write(route), as: UTF8.self) == """
			<?xml version="1.0" encoding="UTF-8"?>
			<gpx xmlns="http://www.topografix.com/GPX/1/1" version="1.1" creator="Wegelust iOS">
			<trk>
			<trkseg>
			<trkpt lat="49.1234567" lon="-0.0000100"><ele>115.00</ele><time>2026-12-29T11:00:00Z</time></trkpt>
			<trkpt lat="49.0000000" lon="8.4000000"><ele>115.13</ele><time>2026-12-29T11:00:00.050Z</time></trkpt>
			</trkseg>
			<trkseg>
			<trkpt lat="49.0000000" lon="8.4000000"><time>2026-12-29T11:01:00.500Z</time></trkpt>
			</trkseg>
			</trk>
			</gpx>

			""")
	}

	@Test func isReadableXml() {
		let parser = XMLParser(data: GpxWriter.write(Route(recorded: [[location(0), location(1)]])))
		#expect(parser.parse())
	}
}
