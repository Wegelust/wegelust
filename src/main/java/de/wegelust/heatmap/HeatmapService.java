package de.wegelust.heatmap;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Grid;
import de.wegelust.geo.Grid.Cell;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.recording.RecordingsChanged;
import de.wegelust.routing.Bike;
import de.wegelust.user.UserCache;
import de.wegelust.user.UserDeleted;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Counts how many rides share a way. GPS tracks of the same way never match exactly, so positions are compared
 * on a grid, including the neighbouring cells.
 */
@Service
public class HeatmapService {

	private final RecordingRepository recordings;
	private final UserCache<Rides> cache = new UserCache<>(Rides::new);

	HeatmapService(RecordingRepository recordings) {
		this.recordings = recordings;
	}

	@EventListener
	void on(RecordingsChanged event) {
		cache.forget(event.userId());
	}

	@TransactionalEventListener(fallbackExecution = true)
	void on(UserDeleted event) {
		cache.forget(event.userId());
	}

	/** @param bike counts only rides with this one, null for all rides */
	public List<Section> sections(long userId, @Nullable Bike bike) {
		return cache.get(userId).sections(bike);
	}

	public RiddenWays riddenWays(long userId) {
		return cache.get(userId).riddenWays();
	}

	/** Those of one user. */
	private final class Rides {

		private final long userId;
		/** By bike, null for all of them. */
		private final Map<@Nullable Bike, List<Section>> sections = new HashMap<>();
		private @Nullable RiddenWays riddenWays;

		private Rides(long userId) {
			this.userId = userId;
		}

		private synchronized List<Section> sections(@Nullable Bike bike) {
			return sections.computeIfAbsent(bike, _ -> calculate(bike == null
				? List.copyOf(recordings.findAllCoordinates(userId).values())
				: recordings.findCoordinates(userId, bike)));
		}

		private synchronized RiddenWays riddenWays() {
			if (riddenWays == null) {
				riddenWays = RiddenWays.of(List.copyOf(recordings.findAllCoordinates(userId).values()));
			}
			return riddenWays;
		}
	}

	static List<Section> calculate(List<List<Coordinate>> rides) {
		List<List<List<Coordinate>>> resampled = rides.stream().map(Grid::resample).toList();

		Map<Cell, BitSet> ridesByCell = new HashMap<>();
		for (int ride = 0; ride < resampled.size(); ride++) {
			for (List<Coordinate> part : resampled.get(ride)) {
				for (Coordinate point : part) {
					ridesByCell.computeIfAbsent(Cell.of(point), _ -> new BitSet()).set(ride);
				}
			}
		}

		List<Section> sections = new ArrayList<>();
		Map<Cell, Integer> drawnBy = new HashMap<>();
		for (int ride = 0; ride < resampled.size(); ride++) {
			for (List<Coordinate> part : resampled.get(ride)) {
				addSections(part, ride, ridesByCell, drawnBy, sections);
			}
		}
		return sections;
	}

	/** Splits the line where the number of rides changes, and leaves out what another ride has already drawn. */
	private static void addSections(List<Coordinate> part, int ride, Map<Cell, BitSet> ridesByCell,
									Map<Cell, Integer> drawnBy, List<Section> sections) {
		List<Coordinate> current = new ArrayList<>();
		int currentLevel = 0;
		Coordinate previous = null;
		for (Coordinate point : part) {
			Cell cell = Cell.of(point);
			if (drawnBy.computeIfAbsent(cell, _ -> ride) != ride) {
				if (!current.isEmpty()) {
					current.add(point);
					addSection(sections, current, currentLevel);
					current = new ArrayList<>();
				}
			} else {
				int level = level(countRides(cell, ridesByCell));
				if (current.isEmpty()) {
					if (previous != null) {
						current.add(previous);
					}
				} else if (level != currentLevel) {
					current.add(point);
					addSection(sections, current, currentLevel);
					current = new ArrayList<>();
				}
				currentLevel = level;
				current.add(point);
			}
			previous = point;
		}
		addSection(sections, current, currentLevel);
	}

	private static void addSection(List<Section> sections, List<Coordinate> line, int level) {
		if (line.size() > 1) {
			sections.add(new Section(level, List.copyOf(line)));
		}
	}

	private static int countRides(Cell cell, Map<Cell, BitSet> ridesByCell) {
		BitSet rides = new BitSet();
		for (int x = -1; x <= 1; x++) {
			for (int y = -1; y <= 1; y++) {
				BitSet neighbour = ridesByCell.get(new Cell(cell.x() + x, cell.y() + y));
				if (neighbour != null) {
					rides.or(neighbour);
				}
			}
		}
		return rides.cardinality();
	}

	/** 1, 2, 3 (three to five rides) or 4 (more). */
	private static int level(int rides) {
		if (rides <= 2) {
			return rides;
		}
		return rides <= 5 ? 3 : 4;
	}

	/** @param level how often this way was ridden, see {@link #level(int)} */
	public record Section(int level, List<Coordinate> coordinates) {
	}
}
