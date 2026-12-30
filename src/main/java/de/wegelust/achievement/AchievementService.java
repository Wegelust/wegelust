package de.wegelust.achievement;

import de.wegelust.achievement.Achievements.Best;
import de.wegelust.achievement.Achievements.Kind;
import de.wegelust.achievement.Achievements.Mountain;
import de.wegelust.analysis.Climb;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.geo.Grid;
import de.wegelust.geo.Grid.Cell;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.recording.RecordingSummary;
import de.wegelust.recording.RecordingsChanged;
import de.wegelust.tour.TourOverviewService;
import de.wegelust.user.UserCache;
import de.wegelust.user.UserDeleted;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.ToDoubleFunction;

import static java.util.stream.Collectors.toMap;

/** Finds the best of all rides of a user, and those that make a nice picture of mountains. */
@Service
public class AchievementService {

	/** More would hide each other. */
	private static final int MAX_MOUNTAINS = 5;
	/** 100 m of ascent take about as much strength as 5 km without any. */
	private static final double FLAT_METERS_PER_ASCENT = 50;
	/** For so long a cell and its neighbours belong to the way that is just being ridden. */
	private static final int PASSING_STEPS = 6;

	private final RecordingRepository recordings;
	private final TourOverviewService overview;
	private final UserCache<Lines> cache = new UserCache<>(Lines::new);

	AchievementService(RecordingRepository recordings, TourOverviewService overview) {
		this.recordings = recordings;
		this.overview = overview;
	}

	/** Not before the commit, otherwise somebody asking in the meantime would keep the old values. */
	@TransactionalEventListener(fallbackExecution = true)
	void on(RecordingsChanged event) {
		if (event.lines()) {
			cache.forget(event.userId());
		}
	}

	@TransactionalEventListener(fallbackExecution = true)
	void on(UserDeleted event) {
		cache.forget(event.userId());
	}

	public Achievements find(long userId) {
		Analysis analysis = cache.get(userId).analysis();
		// one may have been added or removed since then
		List<RecordingSummary> rides = recordings.findAll(userId);
		List<List<Long>> ways = overview.rideLines(userId).stream().map(TourOverviewService.RideLine::rides).toList();
		return new Achievements(RiderTitle.of(rides, analysis.newMeters, OffsetDateTime.now()), rides.size(),
			rides.stream().mapToDouble(RecordingSummary::distanceMeters).sum(),
			rides.stream().mapToDouble(RecordingSummary::ascentMeters).sum(),
			analysis.newMeters.values().stream().mapToDouble(Double::doubleValue).sum(), mountains(rides, analysis.rides, ways));
	}

	/** @param ways the ids of the rides along the same way */
	static List<Mountain> mountains(List<RecordingSummary> summaries, Map<Long, RideAnalysis> analyses, Collection<List<Long>> ways) {
		List<Ride> rides = summaries.stream().filter(summary -> analyses.containsKey(summary.id()))
			.map(summary -> new Ride(summary, analyses.get(summary.id()))).toList();
		Map<Long, List<Long>> wayByRide = ways.stream().flatMap(way -> way.stream().map(id -> Map.entry(id, way)))
			.collect(toMap(Map.Entry::getKey, Map.Entry::getValue));

		Map<Ride, List<Best>> best = best(rides);
		Set<List<Long>> shown = new HashSet<>();
		best.keySet().forEach(ride -> shown.add(way(ride, wayByRide)));
		// the others complete the picture
		rides.stream().sorted(Comparator.comparingDouble((Ride ride) -> ride.analysis.relief()).reversed())
			.filter(ride -> !best.containsKey(ride) && shown.add(way(ride, wayByRide)))
			.limit(Math.max(MAX_MOUNTAINS - best.size(), 0))
			.toList()
			.forEach(ride -> best.put(ride, List.of()));

		return best.entrySet().stream()
			.sorted(Comparator.comparingDouble((Map.Entry<Ride, List<Best>> entry) -> entry.getKey().analysis.highest()).reversed())
			.map(entry -> {
				Ride ride = entry.getKey();
				RecordingSummary summary = ride.summary;
				return new Mountain(summary.id(), summary.name(), summary.startedAt(), summary.distanceMeters(),
					ride.analysis.heights(), way(ride, wayByRide).size(), entry.getValue());
			})
			.toList();
	}

	private static List<Long> way(Ride ride, Map<Long, List<Long>> wayByRide) {
		return wayByRide.getOrDefault(ride.summary.id(), List.of(ride.summary.id()));
	}

	/** The rides with the most impressive ones first, not more than there is space for. */
	private static Map<Ride, List<Best>> best(List<Ride> rides) {
		Map<Ride, List<Best>> best = new LinkedHashMap<>();
		for (Kind kind : Kind.values()) {
			rides.stream().filter(ride -> value(ride, kind) > 0)
				// of several equal ones the first that was ridden
				.max(Comparator.comparingDouble((Ride ride) -> value(ride, kind))
					.thenComparing(ride -> ride.summary.id(), Comparator.reverseOrder()))
				.filter(ride -> best.containsKey(ride) || best.size() < MAX_MOUNTAINS)
				.ifPresent(ride -> best.computeIfAbsent(ride, _ -> new ArrayList<>())
					.add(new Best(kind, value(ride, kind), position(ride, kind))));
		}
		return best;
	}

	private static double value(Ride ride, Kind kind) {
		return switch (kind) {
			case HIGHEST -> ride.analysis.highest();
			case LONGEST -> ride.summary.distanceMeters();
			case MOST_ASCENT -> ride.summary.ascentMeters();
			case LARGEST_CLIMB -> of(ride.analysis.largestClimb(), Climb::ascent);
			case STEEPEST -> of(ride.analysis.steepest(), Climb::gradient);
			case HARDEST -> ride.summary.distanceMeters() + ride.summary.ascentMeters() * FLAT_METERS_PER_ASCENT;
		};
	}

	/** What belongs to the whole ride is shown at its highest point. */
	private static double position(Ride ride, Kind kind) {
		return switch (kind) {
			case HIGHEST, LONGEST, MOST_ASCENT, HARDEST -> ride.analysis.highestAt();
			case LARGEST_CLIMB -> of(ride.analysis.largestClimb(), Climb::toMeters);
			case STEEPEST -> of(ride.analysis.steepest(), Climb::toMeters);
		};
	}

	private static double of(Optional<Climb> climb, ToDoubleFunction<Climb> value) {
		return climb.map(value::applyAsDouble).orElse(0.0);
	}

	/**
	 * How much of each ride led along ways that were new at that time, so that each way counts once. GPS positions are not
	 * exact, therefore the neighbouring cells are known, too.
	 *
	 * @param lines by id, in the order they were ridden
	 */
	static Map<Long, Double> newMeters(Map<Long, List<Coordinate>> lines) {
		Map<Cell, Integer> firstSteps = new HashMap<>();
		Map<Long, Double> result = new HashMap<>();
		int step = 0;
		for (Map.Entry<Long, List<Coordinate>> line : lines.entrySet()) {
			double meters = 0;
			for (List<Coordinate> part : Grid.resample(line.getValue())) {
				// nothing of the previous part or ride is just being passed
				step += PASSING_STEPS + 1;
				for (int i = 1; i < part.size(); i++) {
					step++;
					Cell cell = Cell.of(part.get(i));
					Integer first = firstSteps.get(cell);
					if (first == null || step - first <= PASSING_STEPS) {
						meters += Geo.distance(part.get(i - 1), part.get(i));
					}
					for (int x = -1; x <= 1; x++) {
						for (int y = -1; y <= 1; y++) {
							firstSteps.putIfAbsent(new Cell(cell.x() + x, cell.y() + y), step);
						}
					}
				}
			}
			result.put(line.getKey(), meters);
		}
		return result;
	}

	private record Ride(RecordingSummary summary, RideAnalysis analysis) {
	}

	/**
	 * @param rides     by id, without those that have no elevations
	 * @param newMeters by id, length of the ways that were new
	 */
	private record Analysis(Map<Long, RideAnalysis> rides, Map<Long, Double> newMeters) {
	}

	/** Those of one user. Reading them takes a while, so that only happens again when they have changed. */
	private final class Lines {

		private final long userId;
		private @Nullable Analysis analysis;

		private Lines(long userId) {
			this.userId = userId;
		}

		private synchronized Analysis analysis() {
			if (analysis == null) {
				Map<Long, List<Coordinate>> lines = recordings.findAllCoordinates(userId);
				Map<Long, RideAnalysis> rides = new HashMap<>();
				lines.forEach((id, line) -> RideAnalysis.of(line, Geo.length(line)).ifPresent(ride -> rides.put(id, ride)));
				Map<Long, List<Coordinate>> ridden = new LinkedHashMap<>();
				recordings.findAll(userId).reversed().stream().filter(ride -> lines.containsKey(ride.id()))
					.forEach(ride -> ridden.put(ride.id(), lines.get(ride.id())));
				analysis = new Analysis(rides, newMeters(ridden));
			}
			return analysis;
		}
	}
}
