package de.radtour.analysis;

import de.radtour.geo.Coordinate;
import de.radtour.geo.Geo;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Finds climbs. The elevations are sampled in even steps and averaged over 100 m to remove jumps in the data. */
public final class ElevationProfile {

	private static final int STEP = 25;
	/** Shorter ramps can not be told apart from errors in the elevation data. */
	private static final int WINDOW = 200;
	/** The steepest part goes on as long as it stays about as steep. */
	private static final double STILL_STEEP = 0.7;
	/** A climb ends after losing this many meters compared to its minimum gradient. Short flat parts do not divide it. */
	private static final double TOLERATED_LOSS = 10;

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
