package de.wegelust.trip;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.routing.RoutingProvider.Leg;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * Points next to the straight line between start and destination, and the legs between them that have been calculated.
 * Every leg is part of many ways, so a few legs are enough to compare a lot of ways.
 */
class WayGraph {

	/** The points are far enough apart that the route between them is a reasonable one, but it is still calculated quickly. */
	private static final double MIN_LEG = 25_000;
	private static final double MAX_LEG = 47_000;
	private static final int LEGS = 7;
	private static final int MAX_LEGS = 16;
	/** Where the points on each side are between the straight line and the edge of the area. Fewer for many legs. */
	private static final double[] ROWS = {0, 0.3, 0.65, 1};
	private static final double[] FEW_ROWS = {0, 0.5, 1};
	private static final int LEGS_WITH_FEW_ROWS = 9;
	/** How far a point is moved at random, compared to the distance to its neighbours. Otherwise all ways would always be the same. */
	private static final double MAX_SHIFT = 0.3;
	/** Roads are longer than the straight lines between the points. */
	private static final double DETOUR = 1.25;
	/** Width of the area on each side, compared to the straight line. */
	private static final double MIN_WIDTH = 0.15;
	private static final double MAX_WIDTH = 0.42;
	/** A point moves to a lower or higher place if that is within this part of a leg, and differs at least this much in meters. */
	private static final double MOVE_DISTANCE = 0.3;
	private static final double MIN_DIFFERENCE = 40;
	private static final double METERS_PER_DEGREE = 111_195;

	/** From the start to the destination. */
	private final List<List<Node>> columns = new ArrayList<>();
	private final double legLength;
	private final Map<Edge, Measured> legs = new HashMap<>();
	/** Also those without a way. */
	private final Set<Edge> requested = new HashSet<>();

	/** @param longest longest acceptable way in meters, which limits how far away from the straight line it may lead */
	WayGraph(Coordinate start, Coordinate destination, double longest, RandomGenerator random) {
		double distance = Geo.distance(start, destination);
		int count = Math.clamp(Math.round(distance / Math.clamp(distance / LEGS, MIN_LEG, MAX_LEG)), 2, MAX_LEGS);
		legLength = distance / count;
		double metersPerLongitude = METERS_PER_DEGREE * Math.cos(Math.toRadians((start.lat() + destination.lat()) / 2));
		double east = (destination.lon() - start.lon()) * metersPerLongitude;
		double north = (destination.lat() - start.lat()) * METERS_PER_DEGREE;
		double length = Math.max(1, Math.hypot(east, north));
		double[] rows = count >= LEGS_WITH_FEW_ROWS ? FEW_ROWS : ROWS;
		// the ways of the same length around both ends form an ellipse
		double half = longest / DETOUR / 2;
		double width = Math.clamp(Math.sqrt(Math.max(0, half * half - distance * distance / 4)),
			MIN_WIDTH * distance, MAX_WIDTH * distance);

		columns.add(List.of(new Node(0, 0, start)));
		for (int column = 1; column < count; column++) {
			List<Node> nodes = new ArrayList<>();
			for (int row = 1 - rows.length; row < rows.length; row++) {
				double along = (column + random.nextDouble(-MAX_SHIFT, MAX_SHIFT)) / count;
				double columnWidth = width * Math.sqrt(Math.sin(Math.PI * along));
				double shift = random.nextDouble(-MAX_SHIFT, MAX_SHIFT) / (rows.length - 1);
				double side = Math.clamp(Math.signum(row) * rows[Math.abs(row)] + shift, -1, 1) * columnWidth / length;
				nodes.add(new Node(column, row, new Coordinate(
					start.lon() + (along * east + side * north) / metersPerLongitude,
					start.lat() + (along * north - side * east) / METERS_PER_DEGREE)));
			}
			columns.add(nodes);
		}
		columns.add(List.of(new Node(count, 0, destination)));
	}

	Node start() {
		return columns.getFirst().getFirst();
	}

	Node destination() {
		return columns.getLast().getFirst();
	}

	/** The points before the destination, those close to the straight line come first. */
	List<Node> beforeDestination() {
		return columns.get(columns.size() - 2).stream()
			.sorted(Comparator.comparingInt(node -> Math.abs(node.row))).toList();
	}

	/** Legs between neighbours. Those close to the straight line come first, in case there is only time for a few. */
	List<Edge> neighbours() {
		List<Edge> edges = new ArrayList<>();
		for (int column = 1; column < columns.size(); column++) {
			for (Node from : columns.get(column - 1)) {
				for (Node to : columns.get(column)) {
					if (Math.abs(from.row - to.row) <= 1 || from.equals(start()) || to.equals(destination())) {
						edges.add(new Edge(from, to));
					}
				}
			}
		}
		edges.sort(Comparator.comparingInt(edge -> Math.abs(edge.from.row) + Math.abs(edge.to.row)));
		requested.addAll(edges);
		return edges;
	}

	/**
	 * Legs through lower places close to the points of the ways. The points are arbitrary, so many of them are on hills.
	 * Those of other legs in the valley also have the advantage of being on a suitable road.
	 */
	List<Edge> valleys(Collection<List<Node>> ways) {
		return moved(ways, -1);
	}

	/** Legs over higher places close to the points of the ways, for those that look for climbs. */
	List<Edge> heights(Collection<List<Node>> ways) {
		return moved(ways, 1);
	}

	/** @param direction 1 to move the points up, -1 to move them down */
	private synchronized List<Edge> moved(Collection<List<Node>> ways, int direction) {
		List<Coordinate> places = legs.values().stream().flatMap(measured -> measured.leg.coordinates().stream())
			.filter(place -> place.elevation() != null).toList();
		Map<Node, Node> others = new HashMap<>();
		Set<Edge> edges = new LinkedHashSet<>();
		for (List<Node> way : ways) {
			List<Node> moved = way.stream().map(node -> node.equals(start()) || node.equals(destination()) ? node
				: others.computeIfAbsent(node, _ -> movedPlace(node, places, direction))).toList();
			for (int i = 1; i < moved.size(); i++) {
				Edge edge = new Edge(moved.get(i - 1), moved.get(i));
				if (requested.add(edge)) {
					edges.add(edge);
				}
			}
		}
		return List.copyOf(edges);
	}

	private Node movedPlace(Node node, List<Coordinate> places, int direction) {
		double maxDistance = MOVE_DISTANCE * legLength;
		double maxDegrees = maxDistance / METERS_PER_DEGREE;
		Coordinate nearest = null;
		double shortest = Double.MAX_VALUE;
		Coordinate best = null;
		for (Coordinate place : places) {
			// much faster than the exact distance
			if (Math.abs(place.lat() - node.place.lat()) > maxDegrees) {
				continue;
			}
			double distance = Geo.distance(place, node.place);
			if (distance < shortest) {
				shortest = distance;
				nearest = place;
			}
			if (distance <= maxDistance && (best == null || direction * (place.elevation() - best.elevation()) > 0)) {
				best = place;
			}
		}
		return best == null || direction * (best.elevation() - nearest.elevation()) < MIN_DIFFERENCE ? node
			: new Node(node.column, node.row, new Coordinate(best.lon(), best.lat()));
	}

	/** Legs that leave out one of the points of the ways, unless they have been requested before or are too long. */
	synchronized List<Edge> shortcuts(Collection<List<Node>> ways, double maxMeters) {
		List<Edge> edges = new ArrayList<>();
		for (List<Node> way : ways) {
			for (int i = 2; i < way.size(); i++) {
				Edge edge = new Edge(way.get(i - 2), way.get(i));
				if (Geo.distance(edge.from.place, edge.to.place) <= maxMeters && requested.add(edge)) {
					edges.add(edge);
				}
			}
		}
		return edges;
	}

	synchronized void add(Edge edge, Leg leg) {
		legs.put(edge, new Measured(leg, Geo.length(leg.coordinates())));
	}

	List<Node> column(double share) {
		return columns.get(Math.clamp((int) Math.round(share * (columns.size() - 1)), 1, columns.size() - 2));
	}

	/**
	 * The best way through the calculated legs.
	 *
	 * @param ascentWeight meters of detour that are acceptable to avoid one meter of ascent, or if negative to get one more
	 * @param via          a point it has to pass, or null
	 * @return empty if the legs do not connect start and destination yet
	 */
	synchronized List<Node> best(double ascentWeight, @Nullable Node via) {
		if (via == null) {
			return best(start(), destination(), ascentWeight);
		}
		List<Node> before = best(start(), via, ascentWeight);
		List<Node> after = best(via, destination(), ascentWeight);
		if (before.isEmpty() || after.isEmpty()) {
			return List.of();
		}
		List<Node> way = new ArrayList<>(before);
		way.addAll(after.subList(1, after.size()));
		return way;
	}

	private List<Node> best(Node start, Node destination, double ascentWeight) {
		Map<Node, Double> costs = new HashMap<>(Map.of(start, 0.0));
		Map<Node, Node> previous = new HashMap<>();
		// every leg leads towards the destination, so the costs of its start are already final
		legs.entrySet().stream()
			.sorted(Comparator.comparingInt((Map.Entry<Edge, Measured> entry) -> entry.getKey().from.column))
			.forEach(entry -> {
				Double before = costs.get(entry.getKey().from);
				if (before == null) {
					return;
				}
				double cost = before + entry.getValue().distance + ascentWeight * entry.getValue().leg.ascentMeters();
				Node to = entry.getKey().to;
				if (cost < costs.getOrDefault(to, Double.MAX_VALUE)) {
					costs.put(to, cost);
					previous.put(to, entry.getKey().from);
				}
			});
		if (!costs.containsKey(destination)) {
			return List.of();
		}
		List<Node> way = new ArrayList<>(List.of(destination));
		while (!way.getLast().equals(start)) {
			way.add(previous.get(way.getLast()));
		}
		Collections.reverse(way);
		return way;
	}

	synchronized List<Leg> legs(List<Node> way) {
		List<Leg> result = new ArrayList<>();
		for (int i = 1; i < way.size(); i++) {
			result.add(legs.get(new Edge(way.get(i - 1), way.get(i))).leg);
		}
		return result;
	}

	/** @param row 0 on the straight line, positive on its right side */
	record Node(int column, int row, Coordinate place) {
	}

	record Edge(Node from, Node to) {
	}

	private record Measured(Leg leg, double distance) {
	}
}
