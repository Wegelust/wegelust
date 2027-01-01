package de.wegelust.routing;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Finds waypoints for a line that has none, such as a ride, so that the route through them follows it. That is not possible
 * everywhere: a way may be missing in the map, or not be allowed for the bike. There the route takes another way, instead
 * of going back and forth between many waypoints.
 */
@Component
public class RouteFollower {

	/** Devices are not more precise, and a cycle path may be next to the road. */
	private static final double TOLERANCE_METERS = 40;
	/** Between the points that are compared. */
	private static final double SPACING_METERS = 15;
	private static final double MAX_SECTION_METERS = 20_000;
	private static final double MIN_SECTION_METERS = 300;
	/** So much closer the route has to get to be worth another waypoint. */
	private static final double WAYPOINT_COST = 60;
	/** A ride that ends so close to its start is a round trip. */
	private static final double ROUND_TRIP_METERS = 300;
	private static final int MAX_WAYPOINTS = 200;
	private static final Duration MAX_DURATION = Duration.ofSeconds(20);

	private final RouteService routes;

	public RouteFollower(RouteService routes) {
		this.routes = routes;
	}

	/** @param forDemo whether it is for the shared account, whose visitors only get a part of the threads altogether */
	public Followed follow(List<Coordinate> line, BikeProfile profile, boolean forDemo) {
		if (line.size() < 2) {
			throw RoutingException.noRoute("Die Strecke hat zu wenige Punkte.");
		}
		List<Coordinate> points = new ArrayList<>(thin(line));
		boolean roundTrip = Geo.length(line) > 4 * ROUND_TRIP_METERS
			&& Geo.distance(line.getFirst(), line.getLast()) <= ROUND_TRIP_METERS;
		if (roundTrip) {
			points.add(points.getFirst());
		}
		long end = System.nanoTime() + MAX_DURATION.toNanos();
		List<Section> sections = simplify(split(points, profile, end, forDemo), points, profile, end, forDemo);

		List<Waypoint> waypoints = new ArrayList<>();
		sections.forEach(section -> waypoints.add(Waypoint.of(points.get(section.from))));
		if (!roundTrip) {
			waypoints.add(Waypoint.of(points.getLast()));
		}
		return new Followed(waypoints, roundTrip ? RouteMode.ROUND_TRIP : RouteMode.A_TO_B);
	}

	/** Splits where the route is farthest away, until it follows the line or the parts are too short. */
	private List<Section> split(List<Coordinate> points, BikeProfile profile, long end, boolean forDemo) {
		double[] distances = Geo.cumulativeDistances(points);
		// otherwise the shortest way of a round trip would be to stay at the start
		int count = Math.min(points.size() - 1, Math.clamp((int) Math.ceil(distances[points.size() - 1] / MAX_SECTION_METERS), 4, MAX_WAYPOINTS / 2));
		List<int[]> ranges = IntStream.range(0, count)
			.mapToObj(i -> new int[]{(int) ((long) i * (points.size() - 1) / count), (int) ((long) (i + 1) * (points.size() - 1) / count)})
			.toList();
		List<Section> roots = route(ranges, points, profile, forDemo);
		List<Section> open = roots;
		int waypoints = count + 1;
		while (System.nanoTime() < end) {
			List<Section> worst = open.stream()
				.filter(section -> section.cost > WAYPOINT_COST && section.to - section.from > 1
					&& distances[section.to] - distances[section.from] > MIN_SECTION_METERS)
				.sorted(Comparator.comparingDouble((Section section) -> section.cost).reversed())
				.limit(MAX_WAYPOINTS - waypoints)
				.toList();
			if (worst.isEmpty()) {
				break;
			}
			List<Section> halves = route(worst.stream()
				.<int[]>mapMulti((section, ranged) -> {
					ranged.accept(new int[]{section.from, section.cut});
					ranged.accept(new int[]{section.cut, section.to});
				}).toList(), points, profile, forDemo);
			for (int i = 0; i < worst.size(); i++) {
				worst.get(i).halves = halves.subList(2 * i, 2 * i + 2);
			}
			waypoints += worst.size();
			open = halves;
		}
		return roots.stream().flatMap(Section::parts).toList();
	}

	/** Removes the waypoints that are not needed, or lead to a detour because they are next to the way. */
	private List<Section> simplify(List<Section> sections, List<Coordinate> points, BikeProfile profile, long end, boolean forDemo) {
		List<Section> result = new ArrayList<>(sections);
		int unchanged = 0;
		// neighbors can not be removed at the same time. Each round removes some, so this ends.
		for (int round = 0; unchanged < 2 && System.nanoTime() < end; round++) {
			List<Integer> candidates = new ArrayList<>();
			for (int i = round % 2; i + 1 < result.size(); i += 2) {
				candidates.add(i);
			}
			List<Section> merged = route(candidates.stream()
				.map(i -> new int[]{result.get(i).from, result.get(i + 1).to}).toList(), points, profile, forDemo);
			boolean changed = false;
			for (int i = candidates.size() - 1; i >= 0; i--) {
				int index = candidates.get(i);
				if (result.size() > 2 && merged.get(i).cost <= result.get(index).cost + result.get(index + 1).cost + WAYPOINT_COST) {
					result.set(index, merged.get(i));
					result.remove(index + 1);
					changed = true;
				}
			}
			unchanged = changed ? 0 : unchanged + 1;
		}
		return result;
	}

	private List<Section> route(List<int[]> ranges, List<Coordinate> points, BikeProfile profile, boolean forDemo) {
		List<RoutingProvider.@Nullable Leg> legs = routes.findLegs(ranges.stream()
			.map(range -> List.of(points.get(range[0]), points.get(range[1]))).toList(), profile, forDemo);
		return IntStream.range(0, ranges.size())
			.mapToObj(i -> compare(ranges.get(i)[0], ranges.get(i)[1], points, legs.get(i))).toList();
	}

	/** The cost are the meters on which only one of both runs, and those by which the route is longer. */
	private static Section compare(int from, int to, List<Coordinate> points, RoutingProvider.@Nullable Leg leg) {
		List<Coordinate> line = points.subList(from, to + 1);
		double length = Geo.length(line);
		int middle = (from + to) / 2;
		if (leg == null || leg.coordinates().size() < 2) {
			return new Section(from, to, 3 * length + 1000, middle);
		}
		List<Coordinate> route = leg.coordinates();
		Deviation ofLine = deviation(line, route);
		Deviation ofRoute = deviation(route, line);
		double cost = ofLine.meters + ofRoute.meters + Math.max(0, Geo.length(route) - length);
		int cut = ofLine.meters > 0 ? from + ofLine.farthest : middle;
		return new Section(from, to, cost, Math.clamp(cut, from + 1, Math.max(from + 1, to - 1)));
	}

	private static Deviation deviation(List<Coordinate> line, List<Coordinate> other) {
		double[] distances = Geo.cumulativeDistances(line);
		double[] otherDistances = Geo.cumulativeDistances(other);
		double meters = 0;
		double most = 0;
		int farthest = 0;
		for (int i = 0; i < distances.length; i++) {
			double distance = Geo.project(line.get(i), other, otherDistances).distance();
			if (distance > TOLERANCE_METERS) {
				// half of the way to the points next to it
				meters += (distances[Math.min(i + 1, distances.length - 1)] - distances[Math.max(i - 1, 0)]) / 2;
			}
			if (distance > most) {
				most = distance;
				farthest = i;
			}
		}
		return new Deviation(meters, farthest);
	}

	private static List<Coordinate> thin(List<Coordinate> line) {
		List<Coordinate> result = new ArrayList<>(List.of(line.getFirst()));
		for (Coordinate point : line.subList(1, line.size() - 1)) {
			if (Geo.distance(result.getLast(), point) >= SPACING_METERS) {
				result.add(point);
			}
		}
		result.add(line.getLast());
		return result;
	}

	/** A part of the line between two of its points, and where it is split if the route does not follow it. */
	private static final class Section {

		private final int from;
		private final int to;
		private final double cost;
		private final int cut;
		private List<Section> halves = List.of();

		private Section(int from, int to, double cost, int cut) {
			this.from = from;
			this.to = to;
			this.cost = cost;
			this.cut = cut;
		}

		private Stream<Section> parts() {
			return halves.isEmpty() ? Stream.of(this) : halves.stream().flatMap(Section::parts);
		}
	}

	private record Deviation(double meters, int farthest) {
	}

	/** @param mode either a round trip or from A to B */
	public record Followed(List<Waypoint> waypoints, RouteMode mode) {
	}
}
