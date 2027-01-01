package de.wegelust.poi;

import java.util.Comparator;
import java.util.function.ToDoubleFunction;

/**
 * Which places are preferred: those that suit cyclists, and campsites that are known to have space for tents. This only decides
 * about the order, because the tags are often missing or outdated. Whatever chooses places has to use this, with what "close"
 * means there. The client only shows the result.
 */
public final class PoiPreference {

	/** A lodging that suits cyclists may be this much farther away than others, in meters. */
	private static final double LODGING_BONUS_METERS = 1000;
	/** The same for supplies, which are only looked for close to the route. */
	private static final double SUPPLY_BONUS_METERS = 250;
	/** A campsite that is not known to have space for tents has to be this much closer than others, in meters. */
	private static final double UNKNOWN_TENTS_METERS = 500;

	private PoiPreference() {
	}

	/** To choose a single place: the distance, longer for places that are less suitable. Only to compare them with each other. */
	public static double ratedMeters(Preferable poi, double meters) {
		if (poi.bikeFriendly()) {
			return meters;
		}
		boolean unknownTents = poi.type() == PoiType.CAMP_SITE && !poi.tents();
		double bonus = poi.type().category() == PoiType.Category.LODGING ? LODGING_BONUS_METERS : SUPPLY_BONUS_METERS;
		return meters + bonus + (unknownTents ? UNKNOWN_TENTS_METERS : 0);
	}

	/** To offer several places: those that suit cyclists are rare, so they always come first. */
	public static <P extends Preferable> Comparator<P> bikeFriendlyFirst(ToDoubleFunction<P> meters) {
		return Comparator.comparing(P::bikeFriendly).reversed()
			.thenComparingDouble(poi -> ratedMeters(poi, meters.applyAsDouble(poi)));
	}

	/** What decides about the preference for a place. */
	public interface Preferable {

		PoiType type();

		boolean bikeFriendly();

		boolean tents();
	}
}
