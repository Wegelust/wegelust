package de.wegelust.achievement;

import de.wegelust.achievement.AchievementRepository.Calculation;
import de.wegelust.achievement.AchievementRepository.Stored;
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
import de.wegelust.tour.TourOverviewService;
import org.springframework.stereotype.Service;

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
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import java.util.stream.Stream;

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
	private final AchievementRepository repository;
	/** Calculating takes a while, so whoever asks for the same in the meantime waits for the result. */
	private final Lock[] calculating = Stream.generate(ReentrantLock::new).limit(64).toArray(Lock[]::new);

	AchievementService(RecordingRepository recordings, TourOverviewService overview, AchievementRepository repository) {
		this.recordings = recordings;
		this.overview = overview;
		this.repository = repository;
	}

	/** Those of all current rides. Takes a while if they have changed and the background has not got to it yet. */
	public Achievements find(long userId) {
		return achievements(userId, upToDate(userId));
	}

	/** What is known without calculating, empty if that has never been done. */
	public Optional<Known> findKnown(long userId) {
		return repository.find(userId).map(stored ->
			new Known(achievements(userId, stored.calculation()), !stored.rides().equals(repository.rides(userId))));
	}

	/** @param outdated whether rides have been added or removed since then */
	public record Known(Achievements achievements, boolean outdated) {
	}

	private Calculation upToDate(long userId) {
		Lock lock = calculating[(int) (userId % calculating.length)];
		lock.lock();
		try {
			// before reading the lines: if one is added in the meantime, this is outdated and calculated again
			String rides = repository.rides(userId);
			return repository.find(userId).filter(stored -> stored.rides().equals(rides)).map(Stored::calculation).orElseGet(() -> {
				Calculation calculation = calculate(userId);
				repository.save(userId, new Stored(rides, calculation));
				return calculation;
			});
		} finally {
			lock.unlock();
		}
	}

	private Calculation calculate(long userId) {
		Map<Long, List<Coordinate>> lines = recordings.findAllCoordinates(userId);
		List<RecordingSummary> summaries = recordings.findAll(userId);
		Map<Long, RideAnalysis> rides = new HashMap<>();
		lines.forEach((id, line) -> RideAnalysis.of(line, Geo.length(line)).ifPresent(ride -> rides.put(id, ride)));
		Map<Long, List<Coordinate>> ridden = new LinkedHashMap<>();
		summaries.reversed().stream().filter(ride -> lines.containsKey(ride.id()))
			.forEach(ride -> ridden.put(ride.id(), lines.get(ride.id())));
		List<List<Long>> ways = overview.rideLines(userId).stream().map(TourOverviewService.RideLine::rides).toList();
		return new Calculation(mountains(summaries, rides, ways), newMeters(ridden));
	}

	/** Names can change at any time, and the title depends on the date. Both are quick to find out. */
	private Achievements achievements(long userId, Calculation calculation) {
		List<RecordingSummary> rides = recordings.findAll(userId);
		Map<Long, RecordingSummary> byId = rides.stream().collect(toMap(RecordingSummary::id, Function.identity()));
		return new Achievements(RiderTitle.of(rides, calculation.newMeters(), OffsetDateTime.now()), rides.size(),
			rides.stream().mapToDouble(RecordingSummary::distanceMeters).sum(),
			rides.stream().mapToDouble(RecordingSummary::ascentMeters).sum(),
			calculation.newMeters().values().stream().mapToDouble(Double::doubleValue).sum(),
			calculation.mountains().stream().filter(mountain -> byId.containsKey(mountain.id()))
				.map(mountain -> mountain.withName(byId.get(mountain.id()).name())).toList());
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
					ride.analysis.heights().stream().map(AchievementService::rounded).toList(), way(ride, wayByRide).size(), entry.getValue());
			})
			.toList();
	}

	/** Nobody would see the difference, and it is part of the page. */
	private static double rounded(double height) {
		return Math.round(height * 10) / 10.0;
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
}
