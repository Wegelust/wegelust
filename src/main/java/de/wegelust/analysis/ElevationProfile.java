package de.wegelust.analysis;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.IntStream;

/** Finds climbs. The elevations are sampled in even steps and averaged over 100 m to remove jumps in the data. */
public final class ElevationProfile {

	private static final int STEP = 25;
	/** Shorter ramps can not be told apart from errors in the elevation data. */
	private static final int WINDOW = 200;
	/** The steepest part goes on as long as it stays about as steep. */
	private static final double STILL_STEEP = 0.7;
	/** A climb ends after losing this many meters compared to its minimum gradient. Short flat parts do not divide it. */
	private static final double TOLERATED_LOSS = 10;
	/** From these gradients on a slope has the levels 1, 2 and 3. */
	private static final double[] SLOPE_LEVELS = {0.03, 0.06, 0.1};

	/** Empty if the route has no elevation. */
	private final double[] elevations;

	private ElevationProfile(double[] elevations) {
		this.elevations = elevations;
	}

	public static ElevationProfile of(List<Coordinate> line) {
		if (line.size() < 2 || line.stream().anyMatch(point -> point.elevation() == null)) {
			return new ElevationProfile(new double[0]);
		}
		return new ElevationProfile(smooth(sample(line)));
	}

	private static double[] sample(List<Coordinate> line) {
		double[] distances = Geo.cumulativeDistances(line);
		double[] samples = new double[(int) (distances[distances.length - 1] / STEP) + 1];
		int next = 1;
		for (int i = 0; i < samples.length; i++) {
			double meters = i * STEP;
			while (distances[next] < meters) {
				next++;
			}
			double length = distances[next] - distances[next - 1];
			double share = length == 0 ? 0 : (meters - distances[next - 1]) / length;
			double from = line.get(next - 1).elevation();
			samples[i] = from + share * (line.get(next).elevation() - from);
		}
		return samples;
	}

	private static double[] smooth(double[] samples) {
		double[] result = new double[samples.length];
		for (int i = 0; i < samples.length; i++) {
			int from = Math.max(i - 2, 0);
			int to = Math.min(i + 2, samples.length - 1);
			double sum = 0;
			for (int j = from; j <= to; j++) {
				sum += samples[j];
			}
			result[i] = sum / (to - from + 1);
		}
		return result;
	}

	/** Empty if the route has no elevation. */
	public Optional<Summit> highest() {
		return IntStream.range(0, elevations.length).boxed()
			.max(Comparator.<Integer>comparingDouble(i -> elevations[i]).thenComparing(Comparator.reverseOrder()))
			.map(i -> new Summit(elevations[i], i * STEP));
	}

	/**
	 * In even steps from the start to the end, empty if the route has no elevation.
	 *
	 * @param count at least 2
	 */
	public List<Double> heights(int count) {
		return elevations.length == 0 ? List.of() : IntStream.range(0, count)
			.mapToObj(i -> elevations[(int) Math.round((double) i / (count - 1) * (elevations.length - 1))]).toList();
	}

	/** @param atMeters distance from the start of the route */
	public record Summit(double elevation, double atMeters) {
	}

	/** The steepest part of at least 200 m. Empty if the route is shorter than that or has no elevation. */
	public Optional<Climb> steepest() {
		int size = WINDOW / STEP;
		if (elevations.length <= size) {
			return Optional.empty();
		}
		int from = 0;
		for (int i = 1; i + size < elevations.length; i++) {
			if (gradient(i, i + size) > gradient(from, from + size)) {
				from = i;
			}
		}
		int to = from + size;
		double limit = gradient(from, to) * STILL_STEEP;
		if (limit > 0) {
			while (from >= 2 && gradient(from - 2, from) >= limit) {
				from -= 2;
			}
			while (to + 2 < elevations.length && gradient(to, to + 2) >= limit) {
				to += 2;
			}
		}
		return Optional.of(climb(from, to));
	}

	/**
	 * All climbs in the order of the route. What counts is how far the elevation is above a ramp with the minimum
	 * gradient: from its lowest to its highest point the average gradient is never below the minimum.
	 */
	public List<Climb> climbs(double minLengthMeters, double minGradient) {
		List<Climb> climbs = new ArrayList<>();
		int from = 0;
		int top = 0;
		for (int i = 1; i < elevations.length; i++) {
			double current = aboveRamp(i, minGradient);
			if (current > aboveRamp(top, minGradient)) {
				top = i;
			} else if (current <= aboveRamp(from, minGradient)
				|| aboveRamp(top, minGradient) - current > TOLERATED_LOSS) {
				addIfLongEnough(climbs, from, top, minLengthMeters);
				from = i;
				top = i;
			}
		}
		addIfLongEnough(climbs, from, top, minLengthMeters);
		return climbs;
	}

	/**
	 * The whole route divided by how steep it goes up, without gaps. Each part has at least 200 m, unless the route is
	 * shorter. Empty if the route has no elevation.
	 */
	public List<Slope> slopes() {
		if (elevations.length < 2) {
			return List.of();
		}
		int half = WINDOW / STEP / 2;
		int last = elevations.length - 1;
		int[] levels = new int[last];
		for (int i = 0; i < last; i++) {
			// the window is around the middle of the step
			double gradient = gradient(Math.max(i + 1 - half, 0), Math.min(i + half, last));
			levels[i] = (int) Arrays.stream(SLOPE_LEVELS).filter(limit -> gradient >= limit).count();
		}
		widenRamps(levels);
		List<Slope> slopes = new ArrayList<>();
		for (int i = 0; i < last; i++) {
			slopes.add(new Slope(i * STEP, (i + 1) * STEP, levels[i]));
		}
		return mergeShort(mergeEqual(slopes));
	}

	/** A short part that is steeper than those around it gets the length its gradient was measured on, to not get lost. */
	private static void widenRamps(int[] levels) {
		int size = WINDOW / STEP;
		int[] original = levels.clone();
		int from = 0;
		for (int to = 1; to <= original.length; to++) {
			if (to < original.length && original[to] == original[from]) {
				continue;
			}
			int level = original[from];
			boolean steeper = (from == 0 || original[from - 1] < level) && (to == original.length || original[to] < level);
			if (steeper && to - from < size) {
				int start = Math.max(Math.min((from + to - size) / 2, original.length - size), 0);
				for (int i = start; i < Math.min(start + size, original.length); i++) {
					levels[i] = Math.max(levels[i], level);
				}
			}
			from = to;
		}
	}

	private static List<Slope> mergeEqual(List<Slope> slopes) {
		List<Slope> merged = new ArrayList<>();
		for (Slope slope : slopes) {
			if (!merged.isEmpty() && merged.getLast().level() == slope.level()) {
				merged.set(merged.size() - 1, new Slope(merged.getLast().fromMeters(), slope.toMeters(), slope.level()));
			} else {
				merged.add(slope);
			}
		}
		return merged;
	}

	/**
	 * The shortest part gets the level of the neighbor that is most similar, until all of them are long enough.
	 *
	 * @param slopes neighbors have different levels
	 */
	private static List<Slope> mergeShort(List<Slope> slopes) {
		TreeMap<Double, Slope> byStart = new TreeMap<>();
		slopes.forEach(slope -> byStart.put(slope.fromMeters(), slope));
		// of several with the same length the first one
		TreeSet<Slope> byLength = new TreeSet<>(Comparator.comparingDouble(ElevationProfile::length).thenComparing(Slope::fromMeters));
		byLength.addAll(slopes);
		while (byLength.size() > 1 && length(byLength.first()) < WINDOW) {
			Slope slope = byLength.pollFirst();
			byStart.remove(slope.fromMeters());
			Slope before = valueOf(byStart.lowerEntry(slope.fromMeters()));
			Slope after = valueOf(byStart.higherEntry(slope.fromMeters()));
			int level = before != null && (after == null
				|| Math.abs(before.level() - slope.level()) <= Math.abs(after.level() - slope.level())) ? before.level() : after.level();
			double from = slope.fromMeters();
			double to = slope.toMeters();
			// both have the same level if the part was between two similar ones
			if (before != null && before.level() == level) {
				from = before.fromMeters();
				byStart.remove(before.fromMeters());
				byLength.remove(before);
			}
			if (after != null && after.level() == level) {
				to = after.toMeters();
				byStart.remove(after.fromMeters());
				byLength.remove(after);
			}
			Slope merged = new Slope(from, to, level);
			byStart.put(from, merged);
			byLength.add(merged);
		}
		return List.copyOf(byStart.values());
	}

	private static @Nullable Slope valueOf(Map.@Nullable Entry<Double, Slope> entry) {
		return entry == null ? null : entry.getValue();
	}

	private static double length(Slope slope) {
		return slope.toMeters() - slope.fromMeters();
	}

	private double aboveRamp(int index, double gradient) {
		return elevations[index] - index * STEP * gradient;
	}

	private void addIfLongEnough(List<Climb> climbs, int from, int to, double minLengthMeters) {
		if (to > from && (to - from) * STEP >= minLengthMeters) {
			climbs.add(climb(from, to));
		}
	}

	private Climb climb(int from, int to) {
		return new Climb(from * STEP, to * STEP, gradient(from, to));
	}

	private double gradient(int from, int to) {
		return (elevations[to] - elevations[from]) / ((to - from) * STEP);
	}
}
