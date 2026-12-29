import Foundation

enum GpxWriter {

	static func write(_ route: Route) -> Data {
		var gpx = """
			<?xml version="1.0" encoding="UTF-8"?>
			<gpx xmlns="http://www.topografix.com/GPX/1/1" version="1.1" creator="Wegelust iOS">
			<trk>

			"""
		for segment in route.segments {
			gpx += "<trkseg>\n"
			for point in segment {
				gpx += "<trkpt lat=\"\(number(point.latitude, digits: 7))\" lon=\"\(number(point.longitude, digits: 7))\">"
				if let elevation = point.elevation {
					gpx += "<ele>\(number(elevation, digits: 2))</ele>"
				}
				gpx += "<time>\(time(point.milliseconds))</time></trkpt>\n"
			}
			gpx += "</trkseg>\n"
		}
		gpx += "</trk>\n</gpx>\n"
		return Data(gpx.utf8)
	}

	/// Always with a dot and without an exponent, whatever the language of the iPhone is.
	private static func number(_ value: Double, digits: Int) -> String {
		String(format: "%.\(digits)f", locale: Locale(identifier: "en_US_POSIX"), value)
	}

	private static func time(_ milliseconds: Int64) -> String {
		let (seconds, fraction) = milliseconds.quotientAndRemainder(dividingBy: 1000)
		let whole = Date(timeIntervalSince1970: Double(seconds)).formatted(.iso8601)
		guard fraction != 0 else {
			return whole
		}
		let digits = String(fraction + 1000).dropFirst()
		return "\(whole.dropLast()).\(digits)Z"
	}
}
