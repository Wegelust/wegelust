package de.radtour.heatmap;

import de.radtour.geo.Coordinate;
import de.radtour.geo.Geo;
import de.radtour.recording.RecordingRepository;
import de.radtour.recording.RecordingsChanged;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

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

	private static final double STEP_METERS = 25;
	private static final double CELL_LAT = 0.00027;
	private static final double CELL_LON = 0.00042;
	/** Larger jumps are pauses in the recording, not a way that was ridden. */
	private static final double MAX_JUMP_METERS = 1000;

	private final RecordingRepository recordings;
	private List<Section> cache;

	HeatmapService(RecordingRepository recordings) {
		this.recordings = recordings;
	}

	@EventListener
	synchronized void on(RecordingsChanged event) {
		cache = null;
	}

	public synchronized List<Section> sections() {
		if (cache == null) {
			cache = calculate(recordings.findAllCoordinates());
		}
		return cache;
	}

	static List<Section> calculate(List<List<Coordinate>> rides) {
		List<List<List<Coordinate>>> resampled = rides.stream().map(HeatmapService::resample).toList();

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
				BitSet neighbour = ridesByCell.get(new Cell(cell.x + x, cell.y + y));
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

	/** Evenly spaced points, split at jumps. */
	private static List<List<Coordinate>> resample(List<Coordinate> line) {
		List<List<Coordinate>> parts = new ArrayList<>();
		List<Coordinate> part = new ArrayList<>();
		Coordinate last = null;
		for (Coordinate point : line) {
			if (last == null) {
				part.add(point);
				last = point;
				continue;
			}
			double distance = Geo.distance(last, point);
			if (distance > MAX_JUMP_METERS) {
				parts.add(part);
				part = new ArrayList<>(List.of(point));
				last = point;
			} else if (distance >= STEP_METERS) {
				int steps = (int) (distance / STEP_METERS);
				for (int i = 1; i <= steps; i++) {
					double t = (double) i / steps;
					part.add(new Coordinate(last.lon() + t * (point.lon() - last.lon()),
						last.lat() + t * (point.lat() - last.lat())));
				}
				last = point;
			}
		}
		parts.add(part);
		return parts;
	}

	/** @param level how often this way was ridden, see {@link #level(int)} */
	public record Section(int level, List<Coordinate> coordinates) {
	}

	private record Cell(int x, int y) {

		static Cell of(Coordinate point) {
			return new Cell((int) Math.floor(point.lon() / CELL_LON), (int) Math.floor(point.lat() / CELL_LAT));
		}
	}
}
