package de.wegelust.tour;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.geo.SimplifiedLines;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.tour.LineRelations.Related;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongFunction;
import java.util.stream.Stream;

import static java.util.stream.Collectors.toMap;

/**
 * Prepares all tours for being shown on one map. Few colors keep the map calm, so they are chosen in a way that tours
 * sharing a road differ if possible. Where tours cover each other, the one that is ridden most is on top.
 */
@Service
public class TourOverviewService {

	private final TourRepository tours;
	private final RecordingRepository recordings;
	private final LineRelationsRepository repository;
	/** Calculating takes a while, so whoever asks for the same in the meantime waits for the result. */
	private final Lock[] calculating = Stream.generate(ReentrantLock::new).limit(64).toArray(Lock[]::new);

	TourOverviewService(TourRepository tours, RecordingRepository recordings, LineRelationsRepository repository) {
		this.tours = tours;
		this.recordings = recordings;
		this.repository = repository;
	}

	/** Changes whenever {@link #lines} or {@link #rideLines} do, and is known without reading any line. */
	public int revision(long userId) {
		return upToDate(userId).hashCode();
	}

	/** Those on top come last. */
	public List<Line> lines(long userId) {
		return draw(upToDate(userId).plans(), tours.findAllSimplified(userId));
	}

	/** One line for all rides along the same way, because only the one on top would be visible. Those on top come last. */
	public List<RideLine> rideLines(long userId) {
		List<Related> ways = upToDate(userId).ways();
		Map<Long, List<Long>> rides = ways.stream().collect(toMap(Related::id, Related::rides));
		return draw(ways, recordings.findAllSimplified(userId)).stream()
			.map(line -> new RideLine(line, rides.get(line.id())))
			.toList();
	}

	/** The ids of the rides along the same way. */
	public List<List<Long>> ways(long userId) {
		return upToDate(userId).ways().stream().map(Related::rides).toList();
	}

	/** Like {@link #ways}, but without comparing lines. Rides that are new or have changed are missing or still in their old way. */
	public List<List<Long>> knownWays(long userId) {
		return repository.find(userId).ways().stream().map(Related::rides).toList();
	}

	/** The rides that followed a tour, by the id of the tour. */
	public Map<Long, List<Long>> ridesByTour(long userId) {
		return upToDate(userId).plans().stream().collect(toMap(Related::id, Related::rides));
	}

	static List<Line> draw(List<Related> related, Map<Long, List<Coordinate>> lines) {
		Map<Long, Double> lengths = new HashMap<>();
		lines.forEach((id, line) -> lengths.put(id, Geo.length(line)));
		return related.stream()
			// it may have been deleted in the meantime
			.filter(line -> lines.containsKey(line.id()))
			// a longer tour is still visible elsewhere
			.sorted(Comparator.comparingInt(Related::weight)
				.thenComparing(line -> lengths.get(line.id()), Comparator.reverseOrder()))
			.map(line -> new Line(line.id(), SimplifiedLines.forOverview(lines.get(line.id())), line.color()))
			.toList();
	}

	private LineRelations upToDate(long userId) {
		Lock lock = calculating[(int) (userId % calculating.length)];
		lock.lock();
		try {
			// before reading the lines: if one changes in the meantime, its hash is outdated and it is compared again
			SortedMap<Long, String> rides = recordings.findLineHashes(userId);
			SortedMap<Long, String> plans = tours.findLineHashes(userId);
			LineRelations known = repository.find(userId);
			if (known.isUpToDate(rides, plans)) {
				return known;
			}
			Map<Long, List<Coordinate>> rideLines = recordings.findAllSimplified(userId);
			Map<Long, List<Coordinate>> tourLines = tours.findAllSimplified(userId);
			rides.keySet().retainAll(rideLines.keySet());
			plans.keySet().retainAll(tourLines.keySet());
			LineRelations updated = known.update(rides, plans, comparable(rideLines), comparable(tourLines));
			repository.save(userId, updated);
			return updated;
		} finally {
			lock.unlock();
		}
	}

	/** Most lines are not needed if only few have changed. */
	static LongFunction<ComparableLine> comparable(Map<Long, List<Coordinate>> lines) {
		Map<Long, ComparableLine> comparable = new HashMap<>();
		return id -> comparable.computeIfAbsent(id, _ -> new ComparableLine(lines.get(id)));
	}

	/** @param color from 0 to 3 */
	public record Line(long id, List<Coordinate> coordinates, int color) {
	}

	/** @param rides ids of all rides along this line, in the order they were imported */
	public record RideLine(Line line, List<Long> rides) {
	}
}
