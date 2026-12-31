package de.wegelust.suggestion;

import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.DoubleSummaryStatistics;

/**
 * How much of a round trip should be new. Where somebody knows nearly every way, a third may already be a lot. So the levels
 * in between depend on what has been found around the start.
 *
 * @param share wanted part that has not been ridden before, from 0 to 1
 */
record Newness(double share) {

	private static final double WEIGHT = 2;

	/** @param riddenShares of the round trips found so far */
	static Newness of(Criteria.Ways ways, Collection<Double> riddenShares) {
		return switch (ways) {
			case KNOWN -> new Newness(0);
			case SOME_NEW -> between(riddenShares, 1 / 3.0);
			case MANY_NEW -> between(riddenShares, 2 / 3.0);
			case NEW -> new Newness(1);
		};
	}

	/** @param level 0 is the round trip with the fewest new ways, 1 the one with the most */
	private static Newness between(Collection<Double> riddenShares, double level) {
		if (riddenShares.isEmpty()) {
			return new Newness(level);
		}
		DoubleSummaryStatistics known = riddenShares.stream().mapToDouble(Double::doubleValue).summaryStatistics();
		return new Newness(1 - known.getMax() + level * (known.getMax() - known.getMin()));
	}

	/** @param riddenShare null without any recording, then everything is new */
	double cost(@Nullable Double riddenShare) {
		return riddenShare == null ? 0 : WEIGHT * Math.abs(1 - riddenShare - share);
	}
}
