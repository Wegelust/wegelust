package de.radtour.tour;

import de.radtour.geo.Coordinate;
import de.radtour.geo.Geo;
import de.radtour.heatmap.RiddenWays;
import de.radtour.recording.RecordingRepository;
import de.radtour.recording.RecordingsChanged;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.Comparator;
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
	private Map<Long, List<Coordinate>> cachedTours;
	private List<Line> cache;

	TourOverviewService(TourRepository tours, RecordingRepository recordings) {
		this.tours = tours;
		this.recordings = recordings;
	}

	@EventListener
	synchronized void on(RecordingsChanged event) {
		cache = null;
	}

	public synchronized List<Line> lines() {
		Map<Long, List<Coordinate>> current = tours.findAllCoordinates();
		if (cache == null || !current.equals(cachedTours)) {
			cache = calculate(current, recordings.findAllCoordinates());
			cachedTours = current;
		}
		return cache;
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
