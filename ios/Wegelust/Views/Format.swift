import Foundation

/// The texts of the app are German, so numbers and dates are as well.
enum Format {

	private static let locale = Locale(identifier: "de_DE")

	static func day(_ date: Date) -> String {
		date.formatted(.dateTime.weekday(.abbreviated).day().month(.wide).year().locale(locale))
	}

	static func dayAndTime(_ date: Date) -> String {
		"\(day(date)), \(date.formatted(.dateTime.hour().minute().locale(locale)))"
	}

	static func time(_ date: Date) -> String {
		date.formatted(.dateTime.hour().minute().second().locale(locale))
	}

	static func duration(_ seconds: TimeInterval) -> String {
		let total = Int(seconds.rounded())
		if total < 60 {
			return "\(total) s"
		}
		if total < 3600 {
			return "\(total / 60):\(twoDigits(total % 60)) min"
		}
		return "\(total / 3600):\(twoDigits(total / 60 % 60)) h"
	}

	static func distance(_ meters: Double) -> String {
		"\((meters / 1000).formatted(.number.precision(.fractionLength(1)).locale(locale))) km"
	}

	/// How much longer the route is than what Health says, for example "+1,5 %".
	static func deviation(of route: Double, from recorded: Double) -> String {
		(route / recorded - 1).formatted(
			.percent.precision(.fractionLength(1)).sign(strategy: .always()).locale(locale))
	}

	static func count(_ count: Int) -> String {
		count.formatted(.number.locale(locale))
	}

	private static func twoDigits(_ value: Int) -> String {
		value < 10 ? "0\(value)" : "\(value)"
	}
}
