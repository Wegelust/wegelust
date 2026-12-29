package de.radtour.trip;

import de.radtour.RadtourProperties;
import de.radtour.geo.Coordinate;
import de.radtour.geo.Geo;
import de.radtour.poi.PoiException;
import de.radtour.poi.PoiService;
import de.radtour.poi.PoiService.Poi;
import de.radtour.poi.PoiService.RoutePart;
import de.radtour.poi.PoiType;
import de.radtour.routing.Route;
import de.radtour.routing.RouteMode;
import de.radtour.routing.RouteService;
import de.radtour.routing.RoutingException;
import de.radtour.routing.RoutingProvider.Leg;
import de.radtour.routing.TripDay;
import de.radtour.routing.Waypoint;
import de.radtour.suggestion.Criteria;
import de.radtour.suggestion.SupplyStops;
import de.radtour.trip.DayPlanner.Plan;
import de.radtour.trip.DayPlanner.Window;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Plans trips of several days with a lodging for each night. */
@Service
public class TripService {

	private static final Logger LOG = LoggerFactory.getLogger(TripService.class);

	/** Part of the time to compare ways, the rest is for lodgings and the final routes. */
	private static final double SEARCH_PART = 0.75;
	/** BRouter gives up after a minute. */
	private static final Duration FASTEST_TIMEOUT = Duration.ofSeconds(65);
	/** Ways whose surroundings are searched for lodgings. */
	private static final int MAX_WAYS = 8;
	private static final double SAME_WAY = 0.9;
	/** How many meters a way may be longer to avoid one of ascent. */
	private static final double[] METERS_PER_ASCENT = {0, 100, 25};
	/** Variants have to differ more than this. */
	private static final double MAX_SIMILARITY = 0.8;
	/** A flat way has to have noticeably less ascent, compared to the direct one. */
	private static final double FLATTER = 0.95;
	/** On the same way as another variant the days have to be much more even. */
	private static final double MORE_EVEN = 0.7;
	/** For the days of variants that are not about even ones. */
	private static final double EVENNESS = 1;
	private static final double HIGH_EVENNESS = 10;
	/** The ways to the lodgings and supplies are only estimated, so the second attempt has more reserve. */
	private static final double[] MAX_DISTANCE_SHARES = {1.08, 1.03, 0.97};
	/** The final route may exceed the limit by a little more than planned, rather than giving up a good way. */
	private static final double MAX_FINAL_SHARE = 1.15;
	/** A lodging or supply keeps the route on its way, further points close to it would only add detours. */
	private static final double NEAR_STOP = 3000;
	private static final int MAX_DAYS = 21;

	private final RouteService routes;
	private final PoiService pois;
	private final RadtourProperties properties;
	private final AtomicReference<@Nullable Search> current = new AtomicReference<>();

	TripService(RouteService routes, PoiService pois, RadtourProperties properties) {
		this.routes = routes;
		this.pois = pois;
		this.properties = properties;
	}

	/** There is only one user, so a new calculation replaces the previous one if that is still running. */
	public Trips plan(TripCriteria criteria) {
		Search search = new Search(criteria);
		Search previous = current.getAndSet(search);
		if (previous != null) {
			previous.stopped = true;
		}
		long startedAt = System.nanoTime();
		try {
			return search.run();
		} finally {
			search.stopped = true;
			current.compareAndSet(search, null);
			LOG.info("Calculated a trip in {} ms", Duration.ofNanos(System.nanoTime() - startedAt).toMillis());
		}
	}

	/** Ends the running calculation, which then throws a {@link CancellationException}. */
	public void cancel() {
		Search search = current.get();
		if (search != null) {
			search.stopped = true;
		}
	}

	/** Of the running calculation, or null if there is none. */
	public @Nullable Progress progress() {
		Search search = current.get();
		return search == null ? null : search.progress;
	}

	private class Search {

		private final TripCriteria criteria;
		private volatile boolean stopped;
		private volatile Progress progress = new Progress(Step.WAYS, 0);

		private Search(TripCriteria criteria) {
			this.criteria = criteria;
		}

		private Trips run() {
			long startedAt = System.nanoTime();
			CompletableFuture<Reference> fastest = CompletableFuture.supplyAsync(this::fastest,
				task -> Thread.ofVirtual().name("fastest-route").start(task));
			List<Way> ways = new WaySearch(routes, criteria.profile(), criteria.start(), criteria.destination(),
				criteria.longestAcceptableTrip(), properties.brouter().effectiveParallelism(), () -> stopped, done -> progress = new Progress(Step.WAYS, done))
				.run(Duration.ofMillis((long) (properties.trips().timeBudget().toMillis() * SEARCH_PART)));
			Outcome outcome = findVariants(ways);
			return new Trips(await(fastest, ways, startedAt), outcome.variants(), outcome.problem(), outcome.supplyProblem());
		}

		private void checkStopped() {
			if (stopped) {
				throw new CancellationException();
			}
		}

		private Reference fastest() {
			Leg leg = routes.calculateLegs(List.of(criteria.start(), criteria.destination()), criteria.profile().fastest(),
				() -> stopped).getFirst();
			return new Reference(leg.coordinates(), Geo.length(leg.coordinates()), leg.ascentMeters(), false);
		}

		/** For very long distances BRouter does not finish in time, then it is approximated by shorter legs. */
		private Reference await(CompletableFuture<Reference> fastest, List<Way> ways, long startedAt) {
			long left = FASTEST_TIMEOUT.toNanos() - (System.nanoTime() - startedAt);
			try {
				return fastest.get(Math.max(1, left), TimeUnit.NANOSECONDS);
			} catch (ExecutionException | TimeoutException e) {
				LOG.info("The fastest route is approximated: {}", String.valueOf(e.getMessage()));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new CancellationException();
			}
			checkStopped();
			Way shortest = ways.stream().min(Comparator.comparingDouble(Way::distance)).orElseThrow();
			List<Waypoint> waypoints = Stream.of(List.of(criteria.start()), shortest.via(), List.of(criteria.destination()))
				.flatMap(List::stream).map(TripService::toWaypoint).toList();
			Route route = routes.calculate(waypoints, RouteMode.A_TO_B, criteria.profile().fastest());
			return new Reference(route.coordinates(), route.distanceMeters(), route.ascentMeters(), true);
		}

		private Outcome findVariants(List<Way> found) {
			found.forEach(way -> LOG.debug("Found a way of {} km with {} hm", Math.round(way.distance() / 1000), Math.round(way.ascent())));
			Way shortest = found.stream().min(Comparator.comparingDouble(Way::distance)).orElseThrow();
			List<Way> suitable = differentWays(found.stream()
				.filter(way -> way.distance() <= criteria.longestAcceptableTrip()).toList());
			if (suitable.isEmpty()) {
				return Outcome.failed(tooLong(shortest));
			}
			progress = new Progress(Step.LODGINGS, 0);
			Map<Way, List<Poi>> lodgings;
			try {
				lodgings = findLodgings(suitable);
			} catch (PoiException e) {
				return Outcome.failed(new Problem("Übernachtungen lassen sich gerade nicht suchen",
					e.problem() + " Ohne Übernachtungen gibt es keine Varianten. " + e.advice(), null, null));
			}
			checkStopped();

			List<Plan> direct = plans(suitable, lodgings, MAX_DISTANCE_SHARES[0], EVENNESS);
			List<Plan> even = plans(suitable, lodgings, MAX_DISTANCE_SHARES[0], HIGH_EVENNESS);
			if (direct.isEmpty()) {
				return Outcome.failed(explainMissing(suitable, lodgings));
			}
			direct.forEach(plan -> LOG.debug("Way of {} km with {} hm, unevenness {}, ascent fits: {}", Math.round(plan.distance() / 1000),
				Math.round(plan.ascent()), plan.unevenness(), plan.ascentFits()));
			progress = new Progress(Step.ROUTES, 0);
			Map<Way, List<Poi>> supplies = new HashMap<>();
			String supplyProblem = null;
			Map<Goal, Variant> variants = new LinkedHashMap<>();
			Map<Goal, Way> ways = new HashMap<>();
			Set<Way> failed = new HashSet<>();
			boolean complete = false;
			// a day may turn out to be too long when the route leads to the lodgings, then the next best way is used instead
			while (!complete) {
				Map<Goal, Plan> chosen = choose(without(direct, failed), without(even, failed));
				variants.keySet().retainAll(chosen.keySet());
				if (criteria.supply() != null && supplyProblem == null) {
					try {
						supplies.putAll(findSupplies(chosen.values().stream().map(Plan::way)
							.filter(way -> !supplies.containsKey(way)).distinct().toList(), criteria.supply()));
					} catch (PoiException e) {
						supplyProblem = e.getMessage();
					}
				}
				complete = true;
				for (Map.Entry<Goal, Plan> entry : chosen.entrySet()) {
					Goal goal = entry.getKey();
					Way way = entry.getValue().way();
					if (variants.containsKey(goal) && ways.get(goal) == way) {
						continue;
					}
					Optional<Variant> variant = lead(goal, entry.getValue(), lodgings, supplies);
					if (variant.isEmpty()) {
						variants.remove(goal);
						failed.add(way);
						complete = false;
						break;
					}
					variants.put(goal, variant.get());
					ways.put(goal, way);
					progress = new Progress(Step.ROUTES, Math.max(progress.done(), (double) variants.size() / chosen.size()));
				}
			}
			if (variants.isEmpty()) {
				return Outcome.failed(lodgingsTooFarApart(shortest));
			}
			List<Variant> sorted = variants.values().stream().sorted(Comparator.comparing(Variant::goal)).toList();
			return new Outcome(withoutPointless(sorted), null, supplyProblem);
		}

		private static List<Plan> without(List<Plan> plans, Set<Way> failed) {
			return plans.stream().filter(plan -> !failed.contains(plan.way())).toList();
		}

		/** Some that are short, some that are flat, and some in between. Those that are neither would only take time. */
		private List<Way> differentWays(List<Way> ways) {
			List<Way> left = new ArrayList<>(ways);
			List<Way> result = new ArrayList<>();
			for (int i = 0; result.size() < MAX_WAYS && !left.isEmpty(); i++) {
				double weight = METERS_PER_ASCENT[i % METERS_PER_ASCENT.length];
				Way best = left.stream().min(Comparator.comparingDouble(way -> way.distance() + weight * way.ascent())).orElseThrow();
				result.add(best);
				left.removeIf(way -> way == best || way.similarity(best) > SAME_WAY);
			}
			return result;
		}

		/** Suitable lodgings where a day may end, for each of the ways. */
		private Map<Way, List<Poi>> findLodgings(List<Way> ways) {
			Set<PoiType> types = criteria.lodging().types();
			int maxDistance = criteria.lodging().maxDistanceMeters();
			// an alternative does not have to be close to the way
			int searched = maxDistance + (int) Lodgings.ALTERNATIVE_METERS;
			Map<Way, List<RoutePart>> parts = new LinkedHashMap<>();
			ways.forEach(way -> parts.put(way, planner(way).windows().stream()
				.map(window -> new RoutePart(way.line(), way.distances(), window.from(), window.to())).toList()));
			return withinBudget(() -> {
				// a single request for all of them to go easy on the public server
				pois.prepareParts(parts.values().stream().flatMap(List::stream).toList(), types, searched);
				Map<Way, List<Poi>> result = new HashMap<>();
				parts.forEach((way, windows) -> {
					// the windows of two days may overlap
					Map<String, Poi> found = windows.stream().flatMap(part -> pois.findNear(part, types, searched).stream())
						.collect(Collectors.toMap(Poi::id, poi -> poi,
							(a, b) -> a.distanceToRoute() <= b.distanceToRoute() ? a : b));
					result.put(way, Lodgings.suitable(found.values(), maxDistance));
				});
				return result;
			});
		}

		private Map<Way, List<Poi>> findSupplies(List<Way> ways, Criteria.Supply supply) {
			if (ways.isEmpty()) {
				return Map.of();
			}
			return withinBudget(() -> {
				List<RoutePart> parts = ways.stream()
					.map(way -> new RoutePart(way.line(), way.distances(), 0, way.distance())).toList();
				pois.prepareParts(parts, supply.types(), supply.maxDistanceMeters());
				Map<Way, List<Poi>> result = new HashMap<>();
				for (int i = 0; i < ways.size(); i++) {
					result.put(ways.get(i), pois.findNear(parts.get(i), supply.types(), supply.maxDistanceMeters()));
				}
				return result;
			});
		}

		/** The public server sometimes takes very long. */
		private <T> T withinBudget(Supplier<T> request) {
			CompletableFuture<T> future = CompletableFuture.supplyAsync(request,
				task -> Thread.ofVirtual().name("trip-places").start(task));
			long deadline = System.nanoTime() + properties.trips().poiBudget().toNanos();
			while (true) {
				checkStopped();
				try {
					return future.get(200, TimeUnit.MILLISECONDS);
				} catch (TimeoutException e) {
					if (System.nanoTime() >= deadline) {
						throw PoiException.tookTooLong();
					}
				} catch (ExecutionException e) {
					throw e.getCause() instanceof RuntimeException cause ? cause : new CompletionException(e.getCause());
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new CancellationException();
				}
			}
		}

		private DayPlanner planner(Way way) {
			return new DayPlanner(way, criteria.ridingDays(), criteria.limits());
		}

		private List<Plan> plans(List<Way> ways, Map<Way, List<Poi>> lodgings, double maxDistanceShare, double evenness) {
			return ways.stream()
				.map(way -> planner(way).plan(lodgings.get(way), maxDistanceShare, evenness))
				.flatMap(Optional::stream).toList();
		}

		/** Each variant is the best for its goal, but only if it differs from the others and really is better. */
		private Map<Goal, Plan> choose(List<Plan> plans, List<Plan> evenPlans) {
			List<Plan> suitable = suitable(plans);
			Map<Goal, Plan> chosen = new LinkedHashMap<>();
			if (suitable.isEmpty()) {
				return chosen;
			}
			Plan direct = best(suitable, List.of(), Plan::distance).orElseThrow();
			chosen.put(Goal.DIRECT, direct);
			best(suitable, chosen.values(), Plan::ascent)
				.filter(plan -> plan.ascent() <= FLATTER * direct.ascent())
				.ifPresent(plan -> chosen.put(Goal.FLAT, plan));
			double evenest = chosen.values().stream().mapToDouble(Plan::unevenness).min().orElseThrow();
			ToDoubleFunction<Plan> cost = plan -> plan.unevenness() + 0.15 * (plan.distance() / direct.distance() - 1);
			best(suitable(evenPlans), chosen.values(), cost).filter(plan -> plan.unevenness() < evenest)
				// other lodgings on the same way also make another trip
				.or(() -> best(suitable(evenPlans), List.of(), cost).filter(plan -> plan.unevenness() < MORE_EVEN * evenest))
				.ifPresent(plan -> chosen.put(Goal.EVEN, plan));
			return chosen;
		}

		/** Days with too much ascent are only acceptable if they can not be avoided. */
		private static List<Plan> suitable(List<Plan> plans) {
			List<Plan> fitting = plans.stream().filter(Plan::ascentFits).toList();
			return fitting.isEmpty() ? plans : fitting;
		}

		private static Optional<Plan> best(List<Plan> plans, Collection<Plan> chosen, ToDoubleFunction<Plan> cost) {
			return plans.stream()
				.filter(plan -> chosen.stream().noneMatch(other -> other.way().similarity(plan.way()) > MAX_SIMILARITY))
				.min(Comparator.comparingDouble(cost));
		}

		/** Calculates the route through the lodgings and supplies. Empty if a day became too long. */
		private Optional<Variant> lead(Goal goal, Plan first, Map<Way, List<Poi>> lodgings, Map<Way, List<Poi>> supplies) {
			Way way = first.way();
			Variant closest = null;
			double closestShare = MAX_FINAL_SHARE;
			for (double share : MAX_DISTANCE_SHARES) {
				checkStopped();
				Plan plan = share == MAX_DISTANCE_SHARES[0] ? first
					: planner(way).plan(lodgings.get(way), share, goal == Goal.EVEN ? HIGH_EVENNESS : EVENNESS).orElse(null);
				if (plan == null) {
					break;
				}
				try {
					Variant variant = calculate(goal, plan, supplies.get(way));
					double longest = variant.days().stream().mapToDouble(TripDay::distanceMeters).max().orElseThrow()
						/ criteria.limits().distanceMeters();
					if (longest <= TripCriteria.TOLERANCE) {
						return Optional.of(variant);
					}
					if (longest <= closestShare) {
						closest = variant;
						closestShare = longest;
					}
					LOG.debug("A day of {} became too long: {}", goal,
						variant.days().stream().map(day -> Math.round(day.distanceMeters() / 1000)).toList());
				} catch (RoutingException e) {
					if (e.isServiceUnavailable()) {
						throw e;
					}
					LOG.info("Could not lead a trip to its lodgings: {}", e.getMessage());
				}
			}
			return Optional.ofNullable(closest);
		}

		private Variant calculate(Goal goal, Plan plan, @Nullable List<Poi> supplies) {
			Way way = plan.way();
			int[] nights = DayPlanner.nights(plan.nights().size(), criteria.restDays());
			List<Stop> stops = new ArrayList<>();
			for (int i = 0; i < nights.length; i++) {
				Poi lodging = plan.nights().get(i);
				stops.add(new Stop(lodging.distanceFromStart(),
					new Waypoint(lodging.lon(), lodging.lat(), null, lodging.id(), nights[i])));
			}
			List<Poi> chosenSupplies = supplies == null ? List.of() : chooseSupplies(plan, supplies);
			chosenSupplies.forEach(poi -> stops.add(new Stop(poi.distanceFromStart(),
				new Waypoint(poi.lon(), poi.lat(), null, poi.id()))));
			List<Stop> places = List.copyOf(stops);
			for (int i = 0; i < way.via().size(); i++) {
				double position = way.viaDistances().get(i);
				if (places.stream().noneMatch(stop -> Math.abs(stop.position() - position) < NEAR_STOP)) {
					stops.add(new Stop(position, toWaypoint(way.via().get(i))));
				}
			}
			stops.sort(Comparator.comparingDouble(Stop::position));
			List<Waypoint> waypoints = new ArrayList<>(List.of(toWaypoint(criteria.start())));
			stops.forEach(stop -> waypoints.add(stop.waypoint()));
			waypoints.add(toWaypoint(criteria.destination()));

			// the same calculation as for planning, so that the route does not change afterwards
			Route route = routes.calculate(waypoints, RouteMode.MULTI_DAY, criteria.profile());
			return new Variant(goal, waypoints, Stream.concat(plan.nights().stream(), chosenSupplies.stream()).distinct().toList(),
				route.coordinates(), route.distanceMeters(), route.ascentMeters(), TripDay.of(waypoints, route),
				supplies == null ? null : longestGap(waypoints, route));
		}

		/** Every day starts with supplies from the lodging. */
		private List<Poi> chooseSupplies(Plan plan, List<Poi> supplies) {
			Set<String> lodgings = plan.nights().stream().map(Poi::id).collect(Collectors.toSet());
			List<Poi> chosen = new ArrayList<>();
			double from = 0;
			for (int day = 0; day <= plan.nights().size(); day++) {
				double start = from;
				double end = day == plan.nights().size() ? plan.way().distance() : plan.nights().get(day).distanceFromStart();
				List<Poi> onTheDay = supplies.stream()
					.filter(poi -> poi.distanceFromStart() > start && poi.distanceFromStart() < end && !lodgings.contains(poi.id()))
					.map(poi -> moved(poi, -start)).toList();
				SupplyStops.choose(onTheDay, end - start, Objects.requireNonNull(criteria.supply()))
					.forEach(poi -> chosen.add(moved(poi, start)));
				from = end;
			}
			return chosen;
		}

		/** Longest distance without a supply or lodging. */
		private static double longestGap(List<Waypoint> waypoints, Route route) {
			double previous = 0;
			double longest = 0;
			for (int i = 1; i < waypoints.size(); i++) {
				if (waypoints.get(i).poiId() != null || i == waypoints.size() - 1) {
					double position = route.waypointDistances().get(i);
					longest = Math.max(longest, position - previous);
					previous = position;
				}
			}
			return longest;
		}

		/** The final values may differ from the estimated ones. */
		private static List<Variant> withoutPointless(List<Variant> variants) {
			Optional<Variant> direct = variants.stream().filter(variant -> variant.goal() == Goal.DIRECT).findFirst();
			return variants.stream()
				.filter(variant -> variant.goal() != Goal.FLAT || direct.isEmpty()
					|| variant.ascentMeters() < direct.get().ascentMeters())
				.toList();
		}

		private Problem tooLong(Way shortest) {
			double distance = shortest.distance();
			int ridingDays = Math.max(criteria.ridingDays() + 1,
				(int) Math.ceil(distance / criteria.limits().distanceMeters()));
			int days = ridingDays + criteria.restDays();
			String text = String.format(Locale.GERMAN,
				"Die kürzeste gefundene Route hat %,.0f km. Das sind %,.0f km an jedem der %d Fahrtage. ",
				distance / 1000, distance / criteria.ridingDays() / 1000, criteria.ridingDays());
			return days > MAX_DAYS
				? new Problem("Die Reise ist zu weit", text + "Erhöhe die Länge pro Tag oder wähle ein näheres Ziel.", null, null)
				: new Problem("In " + criteria.days() + " Tagen wird es zu weit", text + "Mit " + days + " Tagen passt es besser.",
					days, null);
		}

		/** Tells where the lodgings for a night are missing. */
		private Problem explainMissing(List<Way> ways, Map<Way, List<Poi>> lodgings) {
			Way way = ways.stream().min(Comparator.comparingDouble(Way::distance)).orElseThrow();
			List<Window> windows = planner(way).windows();
			for (int night = 0; night < windows.size(); night++) {
				Window window = windows.get(night);
				if (lodgings.get(way).stream().noneMatch(poi ->
					poi.distanceFromStart() >= window.from() && poi.distanceFromStart() <= window.to())) {
					return new Problem("Für Nacht " + (night + 1) + " fehlt eine Übernachtung", String.format(Locale.GERMAN,
						"Zwischen km %,.0f und km %,.0f der kürzesten Route gibt es keine mit einer Alternative im Umkreis von 5 km. "
							+ "Wähle mehr Arten aus, vergrößere den Abstand oder ändere die Tage.",
						window.from() / 1000, window.to() / 1000), null, way.part(window.from(), window.to()));
				}
			}
			return lodgingsTooFarApart(way);
		}

		private Problem lodgingsTooFarApart(Way way) {
			Problem tooLong = tooLong(way);
			return new Problem("Die Übernachtungen liegen zu weit auseinander",
				"Mit " + criteria.days() + " Tagen wird mindestens ein Tag länger als erlaubt. Mehr Tage oder mehr Kilometer pro Tag helfen.",
				tooLong.fittingDays(), null);
		}
	}

	private static Poi moved(Poi poi, double meters) {
		return new Poi(poi.id(), poi.type(), poi.name(), poi.openingHours(), poi.website(), poi.lon(), poi.lat(), poi.area(),
			poi.distanceToRoute(), poi.distanceFromStart() + meters);
	}

	private static Waypoint toWaypoint(Coordinate point) {
		return new Waypoint(point.lon(), point.lat(), null, null);
	}

	/** @param position on the way, in meters from the start */
	private record Stop(double position, Waypoint waypoint) {
	}

	private record Outcome(List<Variant> variants, @Nullable Problem problem, @Nullable String supplyProblem) {

		static Outcome failed(Problem problem) {
			return new Outcome(List.of(), problem, null);
		}
	}

	public enum Step {
		WAYS, LODGINGS, ROUTES
	}

	/** @param done part of the step, from 0 to 1 */
	public record Progress(Step step, double done) {
	}

	/** What a variant is best at. */
	public enum Goal {
		DIRECT, FLAT, EVEN
	}

	/**
	 * @param fastest       only for comparison, without lodgings
	 * @param variants      empty if there is a problem
	 * @param supplyProblem why the variants do not lead to supplies, null if there was no problem
	 */
	public record Trips(Reference fastest, List<Variant> variants, @Nullable Problem problem,
						@Nullable String supplyProblem) {
	}

	/** @param approximate whether there may be a faster one */
	public record Reference(List<Coordinate> coordinates, double distanceMeters, double ascentMeters, boolean approximate) {
	}

	/**
	 * @param places           the lodgings and supplies the waypoints refer to
	 * @param longestGapMeters longest distance without supplies, null if they were not asked for or could not be searched
	 */
	public record Variant(Goal goal, List<Waypoint> waypoints, List<Poi> places, List<Coordinate> coordinates,
						  double distanceMeters, double ascentMeters, List<TripDay> days, @Nullable Double longestGapMeters) {
	}

	/**
	 * Why there are no variants, for the user.
	 *
	 * @param fittingDays number of days that would be enough, null if that does not help
	 * @param line        where something is missing, null if that does not matter
	 */
	public record Problem(String title, String text, @Nullable Integer fittingDays, @Nullable List<Coordinate> line) {
	}
}
