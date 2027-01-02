package de.wegelust.advice;

import de.wegelust.advice.Advice.Part;
import de.wegelust.departure.RideDay;
import de.wegelust.weather.RouteWeather.SectionWeather;
import de.wegelust.weather.RouteWeather.Wind;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * A part of a day where the wind mostly feels the same. Short changes because of curves are left out, so that a few words are
 * enough to describe the whole day.
 *
 * @param gusts the strongest ones, in km/h
 */
public record WindStretch(int day, double fromMeters, double toMeters, Wind wind, double gusts) {

	/** So many of the shortest ones would be as long as the day. Each of them has room for its name in the chart. */
	private static final int MAX_PER_DAY = 8;
	private static final double MIN_METERS = 2_000;

	/** In the order of the course, without the parts where the weather is not known. */
	static List<WindStretch> of(List<Part> course) {
		List<WindStretch> result = new ArrayList<>();
		List<Draft> connected = new ArrayList<>();
		for (Part part : course) {
			Draft last = connected.isEmpty() ? null : connected.getLast();
			if (last != null && (part.weather() == null || !part.section().day().equals(last.day))) {
				result.addAll(join(connected));
				connected.clear();
			}
			if (part.weather() != null) {
				connected.add(new Draft(part, part.weather()));
			}
		}
		result.addAll(join(connected));
		return result;
	}

	/**
	 * The shortest one is joined with the shorter one next to it, until all of them are long enough. With the longer one a long
	 * stretch would take over everything after it where the wind changes often.
	 */
	private static List<WindStretch> join(List<Draft> parts) {
		List<Draft> drafts = new ArrayList<>();
		for (Draft part : parts) {
			if (!drafts.isEmpty() && drafts.getLast().isLike(part)) {
				drafts.getLast().add(part);
			} else {
				drafts.add(part);
			}
		}
		while (drafts.size() > 1) {
			int shortest = 0;
			for (int i = 1; i < drafts.size(); i++) {
				if (drafts.get(i).length() < drafts.get(shortest).length()) {
					shortest = i;
				}
			}
			RideDay day = drafts.getFirst().day;
			if (drafts.get(shortest).length() >= Math.max(MIN_METERS, (day.toMeters() - day.fromMeters()) / MAX_PER_DAY)) {
				break;
			}
			boolean withNext = shortest == 0
				|| shortest < drafts.size() - 1 && drafts.get(shortest + 1).length() < drafts.get(shortest - 1).length();
			int first = withNext ? shortest : shortest - 1;
			drafts.get(first).add(drafts.remove(first + 1));
			// now it may be like those next to it
			if (first + 1 < drafts.size() && drafts.get(first).isLike(drafts.get(first + 1))) {
				drafts.get(first).add(drafts.remove(first + 1));
			}
			if (first > 0 && drafts.get(first - 1).isLike(drafts.get(first))) {
				drafts.get(first - 1).add(drafts.remove(first));
			}
		}
		return drafts.stream().map(Draft::finish).toList();
	}

	private static final class Draft {

		private final RideDay day;
		private final double from;
		private double to;
		private double gusts;
		private final Map<Wind, Double> meters = new EnumMap<>(Wind.class);

		private Draft(Part part, SectionWeather weather) {
			this.day = part.section().day();
			this.from = part.section().fromMeters();
			this.to = part.section().toMeters();
			this.gusts = weather.gusts();
			meters.put(isStrong() ? weather.gustsFrom() : weather.effect(), length());
		}

		private double length() {
			return to - from;
		}

		private Wind wind() {
			// strong gusts are never little wind, even if they are only in a short part of it
			return meters.entrySet().stream().filter(entry -> !isStrong() || entry.getKey() != Wind.CALM).max(Map.Entry.comparingByValue()).orElseThrow().getKey();
		}

		private boolean isLike(Draft other) {
			return wind() == other.wind() && isStrong() == other.isStrong();
		}

		private boolean isStrong() {
			return gusts >= RideAdvice.STRONG_GUSTS;
		}

		private void add(Draft next) {
			to = next.to;
			gusts = Math.max(gusts, next.gusts);
			next.meters.forEach((wind, length) -> meters.merge(wind, length, Double::sum));
		}

		private WindStretch finish() {
			return new WindStretch(day.number(), from, to, wind(), gusts);
		}
	}
}
