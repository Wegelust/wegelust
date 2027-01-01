package de.wegelust.trip;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.poi.PoiPreference;
import de.wegelust.poi.PoiService;
import de.wegelust.poi.PoiService.Gap;
import de.wegelust.poi.PoiService.Poi;
import de.wegelust.poi.PoiType;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Chooses lodgings for nights on a route that is already planned. Everything a night may be moved to is calculated at once, so
 * that nobody has to wait while dragging it.
 */
@Service
public class NightService {

	/** How far lodgings may be away from the route, unless the user has chosen something else. There are far fewer than supplies. */
	private static final int MAX_DISTANCE_METERS = 2000;
	/** So many lodgings are offered for a night. */
	private static final int MAX_OFFERED = 8;
	/** Further before or after the night there are only some if there are no closer ones, in meters. */
	private static final double NEAR_METERS = 10_000;
	/** A day is not made shorter than this. */
	private static final double MIN_DAY = 5000;
	/** The next lodging is at least this far away, otherwise a step would hardly change the day. */
	private static final double MIN_STEP = 5000;
	/** For so many meters of the route it is calculated again where a dragged night leads to. */
	private static final double DRAG_STEP = 250;

	private final PoiService pois;

	NightService(PoiService pois) {
		this.pois = pois;
	}

	/** The lodgings along a route, and which of them are offered for a night anywhere on it. */
	public Along findAlong(List<Coordinate> route, Set<PoiType> types) {
		requireLodgings(types);
		PoiService.Result result = pois.findAlong(route, types, MAX_DISTANCE_METERS);
		return new Along(result.pois(), result.uncovered(), MAX_DISTANCE_METERS, offers(result.pois(), Geo.length(route)));
	}

	/**
	 * Where the nights of a trip can be moved to.
	 *
	 * @param lodging what the user wants, null for the usual
	 * @param nights  sorted by their distance from the start
	 */
	public Moves findMoves(List<Coordinate> route, TripCriteria.@Nullable Lodging lodging, List<Night> nights) {
		Set<PoiType> types = lodging == null ? allLodgings() : lodging.types();
		int maxDistance = lodging == null ? MAX_DISTANCE_METERS : lodging.maxDistanceMeters();
		requireLodgings(types);
		// an alternative does not have to be close to the route
		PoiService.Result result = pois.findAlong(route, types, maxDistance + (int) Lodgings.ALTERNATIVE_METERS);
		return moves(result, maxDistance, Geo.length(route), nights);
	}

	static Moves moves(PoiService.Result result, int maxDistance, double length, List<Night> nights) {
		List<Poi> all = result.pois();
		List<Poi> suitable = all.stream()
			.filter(poi -> poi.distanceToRoute() <= maxDistance && Lodgings.hasAlternative(poi, all)).toList();
		Map<String, Poi> used = new LinkedHashMap<>();
		List<NightMoves> moves = new ArrayList<>();
		for (int i = 0; i < nights.size(); i++) {
			Night night = nights.get(i);
			double position = night.distanceFromStart();
			double from = (i == 0 ? 0 : nights.get(i - 1).distanceFromStart()) + MIN_DAY;
			double to = (i == nights.size() - 1 ? length : nights.get(i + 1).distanceFromStart()) - MIN_DAY;
			List<Poi> before = between(suitable, from, Math.min(to, position - MIN_STEP));
			List<Poi> after = between(suitable, Math.max(from, position + MIN_STEP), to);
			Poi earlier = Lodgings.bestInTown(before, before.size() - 1, Poi::distanceToRoute);
			Poi later = Lodgings.bestInTown(after, 0, Poi::distanceToRoute);
			Poi alternative = alternative(night, all);
			List<Target> targets = targets(between(suitable, from, to), from, to, used);
			Stream.of(earlier, later, alternative).filter(Objects::nonNull).forEach(poi -> used.put(poi.id(), poi));
			moves.add(new NightMoves(idOf(earlier), idOf(later), idOf(alternative),
				alternative == null ? null : night.distanceTo(alternative), targets,
				isIncomplete(result.uncovered(), from, position), isIncomplete(result.uncovered(), position, to),
				isIncomplete(result.uncovered(), position, position)));
		}
		return new Moves(List.copyOf(used.values()), moves);
	}

	private static @Nullable String idOf(@Nullable Poi poi) {
		return poi == null ? null : poi.id();
	}

	private static boolean isIncomplete(List<Gap> uncovered, double from, double to) {
		return uncovered.stream().anyMatch(gap -> gap.from() <= to && gap.to() >= from);
	}

	private static @Nullable Poi alternative(Night night, List<Poi> all) {
		return all.stream()
			.filter(poi -> night.poiId() == null ? night.distanceTo(poi) <= Lodgings.ALTERNATIVE_METERS
				: Lodgings.isAlternative(night.poiId(), night.name(), night.position(), poi))
			.min(Comparator.comparingDouble(poi -> PoiPreference.ratedMeters(poi, night.distanceTo(poi))))
			.orElse(null);
	}

	/** To which lodging a night leads that is dragged somewhere: the best one of the closest town. */
	private static List<Target> targets(List<Poi> lodgings, double from, double to, Map<String, Poi> used) {
		List<Target> targets = new ArrayList<>();
		if (lodgings.isEmpty()) {
			return targets;
		}
		for (double meters = from; meters <= to; meters += DRAG_STEP) {
			double position = meters;
			int next = firstFrom(lodgings, position);
			boolean isBefore = next == lodgings.size() || (next > 0
				&& position - lodgings.get(next - 1).distanceFromStart() <= lodgings.get(next).distanceFromStart() - position);
			Poi best = Objects.requireNonNull(Lodgings.bestInTown(lodgings, isBefore ? next - 1 : next, poi -> away(poi, position)));
			if (targets.isEmpty() || !targets.getLast().id().equals(best.id())) {
				used.put(best.id(), best);
				targets.add(new Target(position, best.id()));
			}
		}
		return targets;
	}

	/**
	 * For every kilometer of the route, as long as they do not change only once.
	 *
	 * @param lodgings sorted by their distance from the start
	 */
	static List<Offer> offers(List<Poi> lodgings, double length) {
		List<Offer> offers = new ArrayList<>();
		for (int kilometer = 0; kilometer <= Math.max(1, Math.round(length / 1000)); kilometer++) {
			Offer offer = offer(lodgings, kilometer);
			if (offers.isEmpty() || !offers.getLast().ids().equals(offer.ids()) || offers.getLast().near() != offer.near()) {
				offers.add(offer);
			}
		}
		return offers;
	}

	/**
	 * Those that suit cyclists and the closest others, in the order of the route. If there is none near the night, one in the last
	 * town before and one in the first town after it.
	 */
	private static Offer offer(List<Poi> lodgings, int kilometer) {
		double night = kilometer * 1000.0;
		List<Poi> near = between(lodgings, night - NEAR_METERS, night + NEAR_METERS);
		Stream<Poi> offered;
		if (near.isEmpty()) {
			int next = firstFrom(lodgings, night);
			List<Poi> before = lodgings.subList(0, next);
			List<Poi> after = lodgings.subList(next, lodgings.size());
			offered = Stream.of(Optional.ofNullable(Lodgings.bestInTown(before, before.size() - 1, poi -> away(poi, night))),
				Optional.ofNullable(Lodgings.bestInTown(after, 0, poi -> away(poi, night)))).flatMap(Optional::stream);
		} else {
			offered = near.stream().sorted(PoiPreference.bikeFriendlyFirst(poi -> away(poi, night))).limit(MAX_OFFERED)
				.sorted(Comparator.comparingDouble(Poi::distanceFromStart));
		}
		return new Offer(kilometer, !near.isEmpty(), offered.map(Poi::id).toList());
	}

	private static double away(Poi lodging, double position) {
		return Math.abs(lodging.distanceFromStart() - position);
	}

	/** Including both ends, empty if they are the wrong way round. */
	private static List<Poi> between(List<Poi> lodgings, double from, double to) {
		int start = firstFrom(lodgings, from);
		return lodgings.subList(start, Math.max(start, firstFrom(lodgings, Math.nextUp(to))));
	}

	/** Index of the first one that is at least this far from the start. */
	private static int firstFrom(List<Poi> lodgings, double meters) {
		int low = 0;
		int high = lodgings.size();
		while (low < high) {
			int middle = (low + high) >>> 1;
			if (lodgings.get(middle).distanceFromStart() < meters) {
				low = middle + 1;
			} else {
				high = middle;
			}
		}
		return low;
	}

	private static Set<PoiType> allLodgings() {
		return Arrays.stream(PoiType.values()).filter(type -> type.category() == PoiType.Category.LODGING).collect(Collectors.toSet());
	}

	private static void requireLodgings(Set<PoiType> types) {
		if (!allLodgings().containsAll(types)) {
			throw new IllegalArgumentException("Nobody can stay overnight there");
		}
	}

	/**
	 * @param poiId null if the night is somewhere without a lodging
	 * @param name  of the lodging, if it has one
	 */
	public record Night(double distanceFromStart, Coordinate position, @Nullable String poiId, @Nullable String name) {

		private double distanceTo(Poi poi) {
			return Geo.distance(position, new Coordinate(poi.lon(), poi.lat()));
		}
	}

	/** @param maxDistanceMeters how far away from the route was searched */
	public record Along(List<Poi> pois, List<Gap> uncovered, int maxDistanceMeters, List<Offer> offers) {
	}

	/**
	 * What is offered for a night from this kilometer on, until the next offer.
	 *
	 * @param near whether they are close to the night, otherwise they are the next ones before and after it
	 */
	public record Offer(int fromKilometer, boolean near, List<String> ids) {
	}

	/** @param lodgings all that the nights refer to */
	public record Moves(List<Poi> lodgings, List<NightMoves> nights) {
	}

	/**
	 * Where a night can be moved to, by the ids of the lodgings.
	 *
	 * @param alternative       another lodging nearby, or the best one if the night has none
	 * @param targets           sorted by their distance from the start
	 * @param earlierIncomplete whether data about places is missing on the way there
	 * @param incomplete        whether it is missing where the night is
	 */
	public record NightMoves(@Nullable String earlier, @Nullable String later, @Nullable String alternative,
							 @Nullable Double alternativeMeters, List<Target> targets, boolean earlierIncomplete,
							 boolean laterIncomplete, boolean incomplete) {
	}

	/** The lodging for a night that is dragged to this distance from the start or further, until the next target. */
	public record Target(double fromMeters, String id) {
	}
}
