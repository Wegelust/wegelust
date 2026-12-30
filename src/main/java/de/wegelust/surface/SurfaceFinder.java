package de.wegelust.surface;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingProvider;
import de.wegelust.routing.Surface;
import de.wegelust.routing.SurfaceSection;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the surfaces of a line that was not calculated by BRouter, such as a ride. Short pieces of it are routed, because
 * the shortest way between two points close to each other is mostly the one that was taken.
 */
@Component
class SurfaceFinder {

	private static final double PIECE_METERS = 1000;
	/** For pieces where the route takes another way. */
	private static final double SHORT_PIECE_METERS = 250;
	/** Such a piece is routed again in short ones. */
	private static final double MAX_DEVIATING_SHARE = 0.05;
	/** Devices are not more precise. */
	private static final double TOLERANCE_METERS = 20;
	private static final double LINE_STEP_METERS = 10;
	private static final double ROUTE_STEP_METERS = 5;
	private static final double METERS_PER_DEGREE = 111_195;

	private static final SurfaceSection UNKNOWN = new SurfaceSection(Surface.UNKNOWN, 0, 0);

	private final RouteService routes;

	SurfaceFinder(RouteService routes) {
		this.routes = routes;
	}

	/**
	 * @param parallelism how many pieces are routed at the same time, as long as nobody else needs BRouter
	 * @return the sections of the whole line. The surface is unknown where no way fits.
	 */
	List<SurfaceSection> find(List<Coordinate> line, BikeProfile profile, int parallelism) throws InterruptedException {
		double[] distances = Geo.cumulativeDistances(line);
		List<SurfaceSection> sections = new ArrayList<>();
		List<Piece> again = new ArrayList<>();
		for (Match match : match(split(distances, 0, line.size() - 1, PIECE_METERS), line, distances, profile, parallelism)) {
			List<Piece> shorter = !match.givenUp && match.deviatingShare > MAX_DEVIATING_SHARE
				? split(distances, match.piece.from, match.piece.to, SHORT_PIECE_METERS) : List.of();
			if (shorter.size() > 1) {
				again.addAll(shorter);
			} else {
				sections.addAll(match.sections);
			}
		}
		match(again, line, distances, profile, parallelism).forEach(match -> sections.addAll(match.sections));
		sections.sort(Comparator.comparingDouble(SurfaceSection::fromMeters));
		return SurfaceSection.join(sections);
	}

	/** Pieces of at least this length, only the last one may be shorter. */
	private static List<Piece> split(double[] distances, int from, int to, double meters) {
		List<Piece> pieces = new ArrayList<>();
		int start = from;
		for (int i = from + 1; i <= to; i++) {
			if (distances[i] - distances[start] >= meters || i == to) {
				pieces.add(new Piece(start, i));
				start = i;
			}
		}
		return pieces;
	}

	private List<Match> match(List<Piece> pieces, List<Coordinate> line, double[] distances, BikeProfile profile, int parallelism)
			throws InterruptedException {
		List<RoutingProvider.@Nullable Leg> legs = routes.findLegsWhenIdle(
			pieces.stream().map(piece -> List.of(line.get(piece.from), line.get(piece.to))).toList(), profile, parallelism);
		List<Match> matches = new ArrayList<>();
		for (int i = 0; i < pieces.size(); i++) {
			matches.add(match(pieces.get(i), line, distances, legs.get(i)));
		}
		return matches;
	}

	/** Takes the surface from the closest position of the route for every few meters of the line. */
	private static Match match(Piece piece, List<Coordinate> line, double[] distances, RoutingProvider.@Nullable Leg leg) {
		Positions route = new Positions(line.get(piece.from));
		if (leg != null) {
			route.add(leg);
		}
		List<SurfaceSection> sections = new ArrayList<>();
		double deviating = 0;
		for (int i = piece.from + 1; i <= piece.to; i++) {
			double length = distances[i] - distances[i - 1];
			int steps = Math.max(1, (int) Math.ceil(length / LINE_STEP_METERS));
			for (int step = 0; step < steps; step++) {
				SurfaceSection way = route.closest(between(line.get(i - 1), line.get(i), (step + 0.5) / steps));
				if (way == null) {
					deviating += length / steps;
				}
				sections.add((way == null ? UNKNOWN : way)
					.at(distances[i - 1] + length * step / steps, distances[i - 1] + length * (step + 1) / steps));
			}
		}
		double total = distances[piece.to] - distances[piece.from];
		return new Match(piece, SurfaceSection.join(sections), total == 0 ? 0 : deviating / total,
			leg != null && leg.coordinates().isEmpty());
	}

	private static Coordinate between(Coordinate from, Coordinate to, double fraction) {
		return new Coordinate(from.lon() + fraction * (to.lon() - from.lon()), from.lat() + fraction * (to.lat() - from.lat()));
	}

	/** A part of the line between two of its points. */
	private record Piece(int from, int to) {
	}

	/**
	 * @param deviatingShare how much of the piece is not close to the route, from 0 to 1
	 * @param givenUp        whether routing took too long. Mostly it would also do so for a part of the piece.
	 */
	private record Match(Piece piece, List<SurfaceSection> sections, double deviatingShare, boolean givenUp) {
	}

	/** Positions of a route in cells as large as the tolerance, so that only those nearby have to be compared. */
	private static final class Positions {

		private final double lonScale;
		private final Map<Cell, List<Position>> cells = new HashMap<>();

		/** @param nearby any position in this area */
		private Positions(Coordinate nearby) {
			this.lonScale = METERS_PER_DEGREE * Math.cos(Math.toRadians(nearby.lat()));
		}

		private void add(RoutingProvider.Leg leg) {
			List<SurfaceSection> sections = leg.surfaces();
			double[] distances = Geo.cumulativeDistances(leg.coordinates());
			int section = 0;
			for (int i = 1; i < distances.length; i++) {
				double length = distances[i] - distances[i - 1];
				int steps = Math.max(1, (int) Math.ceil(length / ROUTE_STEP_METERS));
				for (int step = 0; step < steps; step++) {
					double fraction = (step + 0.5) / steps;
					double meters = distances[i - 1] + fraction * length;
					while (section < sections.size() - 1 && sections.get(section).toMeters() < meters) {
						section++;
					}
					Coordinate at = between(leg.coordinates().get(i - 1), leg.coordinates().get(i), fraction);
					Position position = new Position(at.lon() * lonScale, at.lat() * METERS_PER_DEGREE,
						sections.isEmpty() ? UNKNOWN : sections.get(section));
					cells.computeIfAbsent(Cell.of(position.x, position.y), _ -> new ArrayList<>()).add(position);
				}
			}
		}

		/** Null if the route is too far away. */
		private @Nullable SurfaceSection closest(Coordinate point) {
			double x = point.lon() * lonScale;
			double y = point.lat() * METERS_PER_DEGREE;
			Cell cell = Cell.of(x, y);
			double best = TOLERANCE_METERS;
			SurfaceSection way = null;
			for (long column = cell.column - 1; column <= cell.column + 1; column++) {
				for (long row = cell.row - 1; row <= cell.row + 1; row++) {
					for (Position position : cells.getOrDefault(new Cell(column, row), List.of())) {
						double distance = Math.hypot(position.x - x, position.y - y);
						if (distance <= best) {
							best = distance;
							way = position.way;
						}
					}
				}
			}
			return way;
		}
	}

	/** In meters. */
	private record Position(double x, double y, SurfaceSection way) {
	}

	private record Cell(long column, long row) {

		private static Cell of(double x, double y) {
			return new Cell((long) Math.floor(x / TOLERANCE_METERS), (long) Math.floor(y / TOLERANCE_METERS));
		}
	}
}
