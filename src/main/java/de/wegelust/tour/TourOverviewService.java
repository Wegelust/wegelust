package de.wegelust.tour;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.heatmap.RiddenWays;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.recording.RecordingsChanged;
import de.wegelust.user.UserCache;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * Prepares all tours for being shown on one map. Few colors keep the map calm, so they are chosen in a way that tours
 * sharing a road differ if possible. Where tours cover each other, the one that is ridden most is on top.
 */
@Service
public class TourOverviewService {

	static final int COLORS = 4;
	private static final double TOLERANCE_METERS = 5;
	/** Detours and a different start do not make it another tour. */
	private static final double SAME_TOUR_SHARE = 0.8;

	private final TourRepository tours;
	private final RecordingRepository recordings;
	private final UserCache<Lines> cache = new UserCache<>(Lines::new);

	TourOverviewService(TourRepository tours, RecordingRepository recordings) {
		this.tours = tours;
		this.recordings = recordings;
	}

	@EventListener
	void on(RecordingsChanged event) {
		cache.forget(event.userId());
	}

	public List<Line> lines(long userId) {
		return cache.get(userId).overview().lines;
	}

	/** One line for all rides along the same way, because only the one on top would be visible. */
	public List<RideLine> rideLines(long userId) {
		return cache.get(userId).rideLines();
	}

	/** @param rides lines by id. The first ride of a way represents it, so colors stay when one is added. */
	static List<RideLine> groupRides(Map<Long, List<Coordinate>> rides) {
		Map<Long, List<Coordinate>> ways = new LinkedHashMap<>();
		Map<Long, RiddenWays> cells = new HashMap<>();
		Map<Long, List<Long>> groups = new HashMap<>();
		rides.forEach((id, ride) -> {
			RiddenWays ridden = RiddenWays.of(List.of(ride));
			long group = ways.keySet().stream()
				.filter(first -> ridden.share(ways.get(first)) >= SAME_TOUR_SHARE
					&& cells.get(first).share(ride) >= SAME_TOUR_SHARE)
				.findFirst()
				.orElse(id);
			if (group == id) {
				ways.put(id, ride);
				cells.put(id, ridden);
			}
			groups.computeIfAbsent(group, _ -> new ArrayList<>()).add(id);
		});
		return calculate(ways, List.copyOf(rides.values())).stream()
			.map(line -> new RideLine(line, groups.get(line.id())))
			.toList();
	}

	/** The rides that followed a tour, by the id of the tour. Tours that have not been ridden are missing. */
	public Map<Long, List<Long>> ridesByTour(long userId) {
		return cache.get(userId).overview().rides;
	}

	/** A ride belongs to a tour if both cover each other. Passing a short tour on a long ride is not enough. */
	static Map<Long, List<Long>> match(Map<Long, List<Coordinate>> tours, Map<Long, List<Coordinate>> rides) {
		Map<Long, List<Long>> matches = new HashMap<>();
		Map<Long, RiddenWays> ways = new HashMap<>();
		rides.forEach((rideId, ride) -> {
			RiddenWays ridden = RiddenWays.of(List.of(ride));
			tours.forEach((tourId, tour) -> {
				if (ridden.share(tour) >= SAME_TOUR_SHARE
					&& ways.computeIfAbsent(tourId, _ -> RiddenWays.of(List.of(tour))).share(ride) >= SAME_TOUR_SHARE) {
					matches.computeIfAbsent(tourId, _ -> new ArrayList<>()).add(rideId);
				}
			});
		});
		return matches;
	}

	/** @param tours lines by id. Tours only influence the color of those that follow, so colors stay when one is added. */
	static List<Line> calculate(Map<Long, List<Coordinate>> tours, List<List<Coordinate>> rides) {
		List<Candidate> candidates = tours.entrySet().stream()
			.map(tour -> new Candidate(tour.getKey(), Geo.simplify(tour.getValue(), TOLERANCE_METERS)))
			.toList();
		for (List<Coordinate> ride : rides) {
			RiddenWays ridden = RiddenWays.of(List.of(ride));
			candidates.stream()
				.filter(tour -> ridden.share(tour.line) >= SAME_TOUR_SHARE)
				.forEach(tour -> tour.weight++);
		}
		for (int i = 0; i < candidates.size(); i++) {
			chooseColor(candidates.get(i), candidates.subList(0, i));
		}
		return candidates.stream()
			// a longer tour is still visible elsewhere
			.sorted(Comparator.<Candidate>comparingInt(tour -> tour.weight)
				.thenComparing(tour -> tour.length, Comparator.reverseOrder()))
			.map(tour -> new Line(tour.id, tour.line, tour.color))
			.toList();
	}

	/** Several plans of the same tour share a color, and count like rides. */
	private static void chooseColor(Candidate tour, List<Candidate> others) {
		double[] sharedMeters = new double[COLORS];
		int[] used = new int[COLORS];
		Integer sameColor = null;
		for (Candidate other : others) {
			double share = other.ways.share(tour.line);
			if (share >= SAME_TOUR_SHARE && tour.ways.share(other.line) >= SAME_TOUR_SHARE) {
				tour.weight++;
				other.weight++;
				if (sameColor == null) {
					sameColor = other.color;
				}
			}
			sharedMeters[other.color] += share * tour.length;
			used[other.color]++;
		}
		tour.color = sameColor != null ? sameColor : IntStream.range(0, COLORS).boxed()
			.min(Comparator.<Integer>comparingDouble(color -> sharedMeters[color]).thenComparing(color -> used[color]))
			.orElseThrow();
	}

	/** @param color from 0 to 3 */
	public record Line(long id, List<Coordinate> coordinates, int color) {
	}

	/** @param rides ids of all rides along this line, in the order they were imported */
	public record RideLine(Line line, List<Long> rides) {
	}

	/** Those of one user. */
	private final class Lines {

		private final long userId;
		private @Nullable Overview overview;
		private @Nullable List<RideLine> rideLines;

		private Lines(long userId) {
			this.userId = userId;
		}

		private synchronized Overview overview() {
			Map<Long, List<Coordinate>> current = tours.findAllCoordinates(userId);
			if (overview == null || !current.equals(overview.tours)) {
				Map<Long, List<Coordinate>> rides = recordings.findAllCoordinates(userId);
				overview = new Overview(current, calculate(current, List.copyOf(rides.values())), match(current, rides));
			}
			return overview;
		}

		private synchronized List<RideLine> rideLines() {
			if (rideLines == null) {
				rideLines = groupRides(recordings.findAllCoordinates(userId));
			}
			return rideLines;
		}
	}

	private record Overview(Map<Long, List<Coordinate>> tours, List<Line> lines, Map<Long, List<Long>> rides) {
	}

	private static final class Candidate {

		private final long id;
		private final List<Coordinate> line;
		private final double length;
		private final RiddenWays ways;
		private int weight;
		private int color;

		private Candidate(long id, List<Coordinate> line) {
			this.id = id;
			this.line = line;
			this.length = Geo.length(line);
			this.ways = RiddenWays.of(List.of(line));
		}
	}
}
