package de.wegelust.share;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.TripDay;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** The part of a line that others may see. Everything they get has to come from here, distances begin at the visible start. */
public final class VisibleLine {

	/** Less than that is not worth sharing. */
	private static final double MIN_VISIBLE_METERS = 100;
	/** The start and the end are at about the same place, one of them reveals the other. */
	private static final double SAME_PLACE_METERS = 2000;

	private final List<Coordinate> line;
	private final double from;
	private final double to;
	private final List<Coordinate> visible;
	private final List<HiddenArea> hidden;
	/** Null if the points tell nothing about a ride. */
	private final @Nullable EvenLine even;

	private VisibleLine(List<Coordinate> line, double from, double to, List<Coordinate> visible, List<HiddenArea> hidden, @Nullable EvenLine even) {
		this.line = line;
		this.from = from;
		this.to = to;
		this.visible = visible;
		this.hidden = hidden;
		this.even = even;
	}

	/**
	 * The line begins where it leaves the area around its start, and ends where it enters the one around its end. The meters
	 * on the way do not matter, they may be those of a loop around the house.
	 *
	 * @return empty if hardly anything would be left
	 */
	static Optional<VisibleLine> of(List<Coordinate> line, @Nullable HiddenArea start, @Nullable HiddenArea end) {
		if (line.size() < 2) {
			return Optional.empty();
		}
		double[] distances = Geo.cumulativeDistances(line);
		double length = distances[distances.length - 1];
		double from = start == null ? 0 : leaves(start, line, distances);
		double to = end == null ? length : length - leaves(end, line.reversed(), reversed(distances));
		if ((start != null || end != null) && !(to - from >= MIN_VISIBLE_METERS)) {
			return Optional.empty();
		}
		return Optional.of(new VisibleLine(line, from, to, start == null && end == null ? line : Geo.part(line, from, to),
			Stream.of(start, end).filter(Objects::nonNull).toList(), null));
	}

	private static double[] reversed(double[] distances) {
		int last = distances.length - 1;
		return IntStream.rangeClosed(0, last).mapToDouble(i -> distances[last] - distances[last - i]).toArray();
	}

	/** How far along the line that is, infinite if it stays inside. */
	private static double leaves(HiddenArea area, List<Coordinate> line, double[] distances) {
		for (int i = 1; i < distances.length; i++) {
			if (!area.contains(line.get(i))) {
				double share = EvenLine.leaving(area.center(), HiddenArea.RADIUS_METERS, line.get(i - 1), line.get(i), 0);
				return distances[i - 1] + share * (distances[i] - distances[i - 1]);
			}
		}
		return Double.POSITIVE_INFINITY;
	}

	/** The same for a line that was recorded, its points must not tell how fast somebody was or where they stopped. */
	public VisibleLine evenly(List<@Nullable Instant> times) {
		return new VisibleLine(line, from, to, visible, hidden, EvenLine.of(line, times, visible, from, to));
	}

	public static boolean endsAtStart(List<Coordinate> line) {
		return !line.isEmpty() && Geo.distance(line.getFirst(), line.getLast()) < SAME_PLACE_METERS;
	}

	public List<Coordinate> coordinates() {
		return even == null ? visible : even.coordinates();
	}

	/** Where something of the visible part is on the line that others get. */
	private double at(double meters) {
		return even == null ? meters : even.at(meters);
	}

	/** @param total of the whole line, which may be measured in another way */
	public double distance(double total) {
		double length = Geo.length(line);
		return length == 0 ? total : total * Geo.length(visible) / length;
	}

	/** @param total of the whole line, which may be measured in another way */
	public double ascent(double total) {
		return Math.max(0, total - Geo.ascent(line) + Geo.ascent(visible));
	}

	/** Empty if they are not known. */
	public List<SurfaceSection> surfaces(@Nullable List<SurfaceSection> surfaces) {
		return surfaces == null ? List.of() : SurfaceSection.join(SurfaceSection.cut(surfaces, from, to).stream()
			.map(section -> section.at(at(section.fromMeters()), at(section.toMeters()))).toList());
	}

	/** Without those that are completely hidden. */
	public List<TripDay> days(List<TripDay> days) {
		return days.stream()
			.filter(day -> day.toMeters() > from && day.fromMeters() < to)
			.map(day -> {
				double start = Math.max(day.fromMeters(), from);
				double end = Math.min(day.toMeters(), to);
				double hidden = Geo.ascent(Geo.part(line, day.fromMeters(), start)) + Geo.ascent(Geo.part(line, end, day.toMeters()));
				return new TripDay(day.number(), at(start - from), at(end - from), Math.max(0, day.ascentMeters() - hidden), day.waypoint(), day.nights());
			})
			.toList();
	}

	/** Whether the place may be seen, because it does not tell where the hidden start or end is. */
	public boolean mayShow(Coordinate place) {
		return hidden.stream().noneMatch(area -> area.contains(place));
	}
}
