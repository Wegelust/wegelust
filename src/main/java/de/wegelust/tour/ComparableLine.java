package de.wegelust.tour;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Grid;
import de.wegelust.geo.Grid.Cell;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * A line prepared once for being compared with many others. The cells are numbers in arrays, because those of all lines
 * of a user are in memory at the same time.
 */
final class ComparableLine {

	/** Detours and a different start do not make it another tour. */
	private static final double SAME_WAY_SHARE = 0.8;

	/** Sorted. The cell of each point, evenly spaced along the line, so a cell can occur several times. */
	private final long[] points;
	/** Sorted, each one once. Includes the neighbouring cells, because GPS positions are not exact. */
	private final long[] known;
	private int minX = Integer.MAX_VALUE;
	private int maxX = Integer.MIN_VALUE;
	private int minY = Integer.MAX_VALUE;
	private int maxY = Integer.MIN_VALUE;

	ComparableLine(List<Coordinate> line) {
		List<Cell> cells = Grid.resample(line).stream().flatMap(Collection::stream).map(Cell::of).toList();
		for (Cell cell : cells) {
			minX = Math.min(minX, cell.x());
			maxX = Math.max(maxX, cell.x());
			minY = Math.min(minY, cell.y());
			maxY = Math.max(maxY, cell.y());
		}
		points = cells.stream().mapToLong(cell -> key(cell.x(), cell.y())).sorted().toArray();
		known = surroundings(Set.copyOf(cells));
	}

	private static long[] surroundings(Set<Cell> cells) {
		long[] keys = new long[9 * cells.size()];
		int count = 0;
		for (Cell cell : cells) {
			for (int x = -1; x <= 1; x++) {
				for (int y = -1; y <= 1; y++) {
					keys[count++] = key(cell.x() + x, cell.y() + y);
				}
			}
		}
		Arrays.sort(keys);
		int distinct = 0;
		for (long key : keys) {
			if (distinct == 0 || keys[distinct - 1] != key) {
				keys[distinct++] = key;
			}
		}
		return Arrays.copyOf(keys, distinct);
	}

	private static long key(int x, int y) {
		return (long) x << Integer.SIZE | Integer.toUnsignedLong(y);
	}

	/** Part of the other line that this one covers, from 0 to 1. */
	double share(ComparableLine other) {
		if (other.points.length == 0 || isApart(other)) {
			return 0;
		}
		int covered = 0;
		int next = 0;
		for (long point : other.points) {
			while (next < known.length && known[next] < point) {
				next++;
			}
			if (next < known.length && known[next] == point) {
				covered++;
			}
		}
		return (double) covered / other.points.length;
	}

	/** Whether this line covers the other one, which may be a small part of it. */
	boolean covers(ComparableLine other) {
		return share(other) >= SAME_WAY_SHARE;
	}

	/** Whether both lines cover each other. */
	boolean isSameWay(ComparableLine other) {
		return covers(other) && other.covers(this);
	}

	/** Most lines are nowhere near each other, which is quick to tell. */
	private boolean isApart(ComparableLine other) {
		return other.minX > maxX + 1 || other.maxX < minX - 1 || other.minY > maxY + 1 || other.maxY < minY - 1;
	}
}
