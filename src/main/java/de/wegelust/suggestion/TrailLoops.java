package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.RoutingProvider.Leg;
import de.wegelust.trail.TrailRun;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * Plans round trips like somebody who knows the area: to a hill with good trails, down some of them with the climbs in
 * between, and back home. Can be used by several threads.
 */
class TrailLoops {

	/** Shorter ones are only used if they are on the way. */
	private static final double MIN_LENGTH_METERS = 250;
	/** Trails this close to each other belong to the same hill. */
	private static final double HILL_RADIUS_METERS = 1500;
	/** More of a round trip can hardly lead down on trails. */
	private static final double MAX_TRAIL_SHARE = 0.4;
	/** The best ones are enough, more would only take time. */
	private static final int MAX_TRAILS = 1500;
	private static final int MAX_RIDES = 14;
	/** Of the best trails that fit, one is chosen at random. */
	private static final int CHOICES = 6;
	/** Getting to a trail takes effort, even if it is close. */
	private static final double EFFORT_METERS = 400;
	private static final double FOR_BIKES_BONUS = 1.6;
	/** Ways between the trails compared to the straight line, until it is known better. */
	private static final double DETOUR = 1.4;
	private static final double MIN_DETOUR = 1.1;
	private static final double MAX_DETOUR = 2.5;
	/** Part of the trails of the best round trips so far that a new one leaves out, so that there is a choice in the end. */
	private static final double LEFT_OUT_PART = 0.55;
	private static final double REPLACED_PART = 0.35;
	/** A route further away than this does not follow the trail. */
	private static final double MAX_DEVIATION_METERS = 25;
	/** Routes that differ less are the same. */
	private static final double SAME_METERS = 10;
	private static final int MAX_POINTS_ON_TRAIL = 7;
	/** A trail with this gradient is fun. */
	private static final double GOOD_GRADIENT = 0.06;

	private final RouteService routes;
	private final Criteria criteria;
	private final BooleanSupplier cancelled;
	private final Random random;
	private final List<Trail> trails;
	/** For each trail all of the same hill. */
	private final Map<Trail, List<Trail>> hills = new HashMap<>();
	private final Map<Trail, Optional<Ride>> rides = new ConcurrentHashMap<>();
	/** Different round trips have many legs in common. */
	private final Map<List<Coordinate>, Leg> legs = new ConcurrentHashMap<>();
	private volatile double detour = DETOUR;

	TrailLoops(RouteService routes, Criteria criteria, List<TrailRun> runs, BooleanSupplier cancelled, Random random) {
		this.routes = routes;
		this.criteria = criteria;
		this.cancelled = cancelled;
		this.random = random;
		this.trails = runs.stream().filter(run -> run.length() >= MIN_LENGTH_METERS)
			.map(run -> new Trail(run, value(run, criteria.profile())))
			.sorted(Comparator.comparingDouble(Trail::value).reversed()).limit(MAX_TRAILS).toList();
		trails.forEach(trail -> hills.put(trail, trails.stream()
			.filter(other -> Geo.distance(trail.start(), other.start()) <= HILL_RADIUS_METERS).toList()));
	}

	/** How far away trails may be, as the crow flies. */
	static double reach(Criteria criteria) {
		return Math.min(40_000, criteria.distance().value() / 2 / MIN_DETOUR);
	}

	private static double value(TrailRun run, BikeProfile profile) {
		return run.ways().stream().mapToDouble(way -> Geo.length(way.line()) * Trails.value(way.level(), profile)
			* (way.forBikes() ? FOR_BIKES_BONUS : 1)).sum();
	}

	/**
	 * @param best round trips that this one should differ from
	 * @return empty if there is no trail that fits
	 */
	Optional<Plan> create(List<Plan> best) {
		Set<Trail> used = new HashSet<>();
		best.forEach(plan -> plan.rides.forEach(ride -> used.add(ride.trail)));
		used.removeIf(_ -> random.nextDouble() >= LEFT_OUT_PART);
		return fill(new Plan(List.of(), detour), used);
	}

	/** Replaces some of the trails. */
	Optional<Plan> vary(Plan plan, double actualDistance) {
		double trailLength = plan.rides.stream().mapToDouble(Ride::length).sum();
		double links = plan.linkLength(criteria.start());
		double better = links == 0 ? detour : Math.clamp((actualDistance - trailLength) / links, MIN_DETOUR, MAX_DETOUR);
		detour = 0.8 * detour + 0.2 * better;
		List<Ride> remaining = new ArrayList<>(plan.rides);
		int last = remaining.isEmpty() ? 0 : random.nextInt(remaining.size());
		for (int i = remaining.size() - 1; i >= 0; i--) {
			if (i == last || random.nextDouble() < REPLACED_PART) {
				remaining.remove(i);
			}
		}
		return fill(new Plan(List.copyOf(remaining), better), Set.of());
	}

	private Optional<Plan> fill(Plan plan, Set<Trail> used) {
		Set<Trail> tried = new HashSet<>(used);
		plan.rides.forEach(ride -> tried.add(ride.trail));
		Plan result = plan;
		while (result.rides.size() < MAX_RIDES && !cancelled.getAsBoolean()) {
			Trail trail = choose(result, tried);
			if (trail == null) {
				break;
			}
			tried.add(trail);
			Ride ride = ride(trail).orElse(null);
			Insertion insertion = ride == null ? null : insertion(result, ride.from(), ride.to(), ride.length);
			if (insertion != null) {
				List<Ride> more = new ArrayList<>(result.rides);
				more.add(insertion.index, ride);
				Plan next = new Plan(List.copyOf(more), result.detour);
				if (!isTooHigh(next)) {
					result = next;
				}
			}
		}
		return result.rides.isEmpty() ? Optional.empty() : Optional.of(result);
	}

	/** What goes down has to go up before. */
	private boolean isTooHigh(Plan plan) {
		return criteria.ascent() != null && plan.rides.stream().mapToDouble(ride -> Math.max(0, ride.descent)).sum()
			> criteria.ascent().value() + criteria.ascent().tolerance();
	}

	private @Nullable Trail choose(Plan plan, Set<Trail> tried) {
		// everything else follows from the first one
		boolean hill = plan.rides.isEmpty();
		List<Choice> choices = new ArrayList<>();
		for (Trail trail : trails) {
			if (tried.contains(trail) || rides.getOrDefault(trail, Optional.empty()).isEmpty() && rides.containsKey(trail)) {
				continue;
			}
			// its direction may not be known yet
			Insertion insertion = insertion(plan, trail.start(), trail.end(), trail.run.length());
			if (insertion == null) {
				continue;
			}
			double score;
			if (hill) {
				double remaining = criteria.distance().value() - insertion.extra + trail.run.length();
				score = Math.min(hills.get(trail).stream().filter(other -> !tried.contains(other)).mapToDouble(Trail::value).sum(),
					MAX_TRAIL_SHARE * remaining) * (0.3 + trail.value / (trail.value + 500));
			} else {
				score = trail.value / (insertion.extra + EFFORT_METERS);
			}
			choices.add(new Choice(trail, score * Math.exp(random.nextGaussian() * 0.35)));
		}
		choices.sort(Comparator.comparingDouble(Choice::score).reversed());
		List<Choice> best = choices.subList(0, Math.min(hill ? 3 * CHOICES : CHOICES, choices.size()));
		double position = random.nextDouble() * best.stream().mapToDouble(choice -> choice.score * choice.score).sum();
		for (Choice choice : best) {
			position -= choice.score * choice.score;
			if (position <= 0) {
				return choice.trail;
			}
		}
		return best.isEmpty() ? null : best.getFirst().trail;
	}

	/** Where the trail adds the least to the round trip, null if that would get too long. */
	private @Nullable Insertion insertion(Plan plan, Coordinate from, Coordinate to, double length) {
		int index = 0;
		double least = Double.POSITIVE_INFINITY;
		for (int i = 0; i <= plan.rides.size(); i++) {
			Coordinate before = i == 0 ? criteria.start() : plan.rides.get(i - 1).to();
			Coordinate after = i == plan.rides.size() ? criteria.start() : plan.rides.get(i).from();
			double extra = Geo.distance(before, from) + Geo.distance(to, after) - Geo.distance(before, after);
			if (extra < least) {
				least = extra;
				index = i;
			}
		}
		double extra = least * plan.detour + length;
		return plan.length(criteria.start()) + extra <= criteria.distance().value() + criteria.distance().tolerance() / 2
			? new Insertion(index, extra) : null;
	}

	/** Empty if no route follows the trail. */
	private Optional<Ride> ride(Trail trail) {
		Optional<Ride> known = rides.get(trail);
		if (known == null) {
			known = Optional.ofNullable(explore(trail));
			rides.put(trail, known);
		}
		return known;
	}

	/** Finds out in which direction the trail goes down, and which points are necessary for a route to follow it. */
	private @Nullable Ride explore(Trail trail) {
		List<Coordinate> line = trail.run.line();
		try {
			List<Leg> legs = route(List.of(line.getFirst(), line.getLast()));
			double descent = descent(legs);
			if (descent < 0 && !trail.run.oneway()) {
				line = line.reversed();
				legs = route(List.of(line.getFirst(), line.getLast()));
				descent = -descent;
			}
			List<Integer> points = new ArrayList<>(List.of(0, line.size() - 1));
			while (true) {
				int missed = farthest(line, points, legs);
				if (missed == -1) {
					break;
				}
				if (points.contains(missed) || points.size() == MAX_POINTS_ON_TRAIL) {
					return null;
				}
				points.add(missed);
				points.sort(Comparator.naturalOrder());
				legs = route(points.stream().map(line::get).toList());
			}
			double length = legs.stream().mapToDouble(leg -> Geo.length(leg.coordinates())).sum();
			if (length > 1.3 * trail.run.length() + 2 * MAX_DEVIATION_METERS) {
				// it leaves the trail and returns to it
				return null;
			}
			// down is fun, a flat one is still better than a road
			double gradient = Math.clamp(descent / length / GOOD_GRADIENT, 0, 1);
			if (gradient < 0.3 && random.nextDouble() > 0.3 + gradient) {
				return null;
			}
			return new Ride(trail, points.stream().map(line::get).toList(), length, descent);
		} catch (RoutingException e) {
			if (e.isServiceUnavailable()) {
				throw e;
			}
			return null;
		}
	}

	List<Leg> route(List<Coordinate> points) {
		return route(points, cancelled);
	}

	private List<Leg> route(List<Coordinate> points, BooleanSupplier cancelled) {
		return routes.calculateLegs(points, criteria.profile(), cancelled, legs);
	}

	private static double descent(List<Leg> legs) {
		Double from = legs.getFirst().coordinates().getFirst().elevation();
		Double to = legs.getLast().coordinates().getLast().elevation();
		return from == null || to == null ? 0 : from - to;
	}

	/** The position on the trail that is farthest from the route, or -1 if the route follows the trail. */
	private static int farthest(List<Coordinate> trail, List<Integer> points, List<Leg> legs) {
		int farthest = -1;
		double distance = MAX_DEVIATION_METERS;
		for (int leg = 0; leg < legs.size(); leg++) {
			List<Coordinate> route = legs.get(leg).coordinates();
			double[] distances = Geo.cumulativeDistances(route);
			for (int i = points.get(leg) + 1; i < points.get(leg + 1); i++) {
				double deviation = Geo.project(trail.get(i), route, distances).distance();
				if (deviation > distance) {
					distance = deviation;
					farthest = i;
				}
			}
		}
		return farthest;
	}

	/** The points for the route, without the start. If the trails are not enough, the way there and back gets longer. */
	List<Coordinate> toCoordinates(Plan plan) {
		Coordinate start = criteria.start();
		List<Coordinate> points = new ArrayList<>();
		double missing = criteria.distance().value() - plan.length(start);
		if (missing > criteria.distance().tolerance()) {
			points.add(detour(start, plan.rides.getFirst().from(), missing / 2 / plan.detour));
		}
		plan.rides.forEach(ride -> points.addAll(ride.points));
		if (missing > criteria.distance().tolerance()) {
			points.add(detour(plan.rides.getLast().to(), start, missing / 2 / plan.detour));
		}
		return points;
	}

	/** A point next to the way, so that it gets longer by leading there. */
	private Coordinate detour(Coordinate from, Coordinate to, double extra) {
		double direct = Geo.distance(from, to);
		double half = (direct + extra) / 2;
		double aside = Math.sqrt(half * half - direct * direct / 4);
		double bearing = Math.atan2((to.lon() - from.lon()) * Math.cos(Math.toRadians(from.lat())), to.lat() - from.lat())
			+ (random.nextBoolean() ? 1 : -1) * Math.PI / 2 + random.nextGaussian() * 0.2;
		double lat = (from.lat() + to.lat()) / 2;
		double metersPerDegree = 111_195;
		return new Coordinate((from.lon() + to.lon()) / 2 + aside * Math.sin(bearing) / metersPerDegree / Math.cos(Math.toRadians(lat)),
			lat + aside * Math.cos(bearing) / metersPerDegree);
	}

	/** @param value how good it is, more for longer and more difficult ones */
	private record Trail(TrailRun run, double value) {

		private Coordinate start() {
			return run.line().getFirst();
		}

		private Coordinate end() {
			return run.line().getLast();
		}

		@Override
		public boolean equals(Object other) {
			return this == other;
		}

		@Override
		public int hashCode() {
			return System.identityHashCode(run);
		}
	}

	/** @param points that are necessary to stay on the trail, from its beginning to its end */
	record Ride(Trail trail, List<Coordinate> points, double length, double descent) {

		private Coordinate from() {
			return points.getFirst();
		}

		private Coordinate to() {
			return points.getLast();
		}
	}

	/** Leaves out the points that do not change the round trip, so that it is easier to continue planning with it. */
	List<Leg> routeNecessary(List<Coordinate> points) {
		List<Coordinate> stops = new ArrayList<>(points);
		stops.add(points.getFirst());
		for (int i = stops.size() - 2; i > 0; i--) {
			try {
				List<Coordinate> with = route(List.copyOf(stops.subList(i - 1, i + 2)), () -> false).stream().flatMap(leg -> leg.coordinates().stream()).toList();
				List<Coordinate> without = route(List.of(stops.get(i - 1), stops.get(i + 1)), () -> false).getFirst().coordinates();
				if (isSame(with, without)) {
					stops.remove(i);
				}
			} catch (RoutingException e) {
				// then it is necessary
			}
		}
		return route(List.copyOf(stops), () -> false);
	}

	private static boolean isSame(List<Coordinate> a, List<Coordinate> b) {
		if (a.size() < 2 || b.size() < 2 || Math.abs(Geo.length(a) - Geo.length(b)) > SAME_METERS) {
			return false;
		}
		double[] distances = Geo.cumulativeDistances(b);
		return a.stream().allMatch(point -> Geo.project(point, b, distances).distance() <= SAME_METERS);
	}

	/** @param detour how long the ways between the trails are compared to the straight line */
	record Plan(List<Ride> rides, double detour) {

		/** How much of the trails both have in common, from 0 to 1. */
		double similarity(Plan other) {
			double own = rides.stream().mapToDouble(ride -> ride.trail.value).sum();
			double others = other.rides.stream().mapToDouble(ride -> ride.trail.value).sum();
			Set<Trail> common = new HashSet<>(rides.stream().map(Ride::trail).toList());
			common.retainAll(other.rides.stream().map(Ride::trail).toList());
			return common.stream().mapToDouble(Trail::value).sum() / Math.min(own, others);
		}

		private double linkLength(Coordinate start) {
			double length = 0;
			Coordinate position = start;
			for (Ride ride : rides) {
				length += Geo.distance(position, ride.from());
				position = ride.to();
			}
			return length + Geo.distance(position, start);
		}

		private double length(Coordinate start) {
			return linkLength(start) * detour + rides.stream().mapToDouble(Ride::length).sum();
		}
	}

	private record Insertion(int index, double extra) {
	}

	private record Choice(Trail trail, double score) {
	}
}
