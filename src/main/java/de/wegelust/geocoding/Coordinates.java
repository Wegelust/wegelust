package de.wegelust.geocoding;

import de.wegelust.geo.Coordinate;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads a position as other maps show it, the latitude comes first: "49.4797, 8.4699" or "49,4797° N 8,4699° E". */
final class Coordinates {

	private static final Pattern POSITION = Pattern.compile(
		"([+-]?\\d{1,2}[.,]\\d+)\\s*°?\\s*([NS]?)(?:\\s*[,;]\\s*|\\s+)([+-]?\\d{1,3}[.,]\\d+)\\s*°?\\s*([EOW]?)",
		Pattern.CASE_INSENSITIVE);

	private Coordinates() {
	}

	static Optional<FoundPlace> parse(String text) {
		Matcher matcher = POSITION.matcher(text.strip());
		if (!matcher.matches()) {
			return Optional.empty();
		}
		double lat = number(matcher.group(1)) * (matcher.group(2).equalsIgnoreCase("S") ? -1 : 1);
		double lon = number(matcher.group(3)) * (matcher.group(4).equalsIgnoreCase("W") ? -1 : 1);
		if (!Coordinate.isValid(lon, lat)) {
			return Optional.empty();
		}
		String name = String.format(Locale.ROOT, "%.5f, %.5f", lat, lon);
		return Optional.of(new FoundPlace(name, "", "Koordinaten", name, lon, lat));
	}

	private static double number(String text) {
		return Double.parseDouble(text.replace(',', '.'));
	}
}
