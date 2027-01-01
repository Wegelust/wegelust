package de.wegelust.suggestion;

import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.heatmap.HeatmapService;
import de.wegelust.heatmap.RiddenWays;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.TripDay;
import de.wegelust.routing.Waypoint;
import de.wegelust.search.Search;
import de.wegelust.search.SearchStep;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.random.RandomGenerator;

/** Suggests other ways for a part of a route. */
@Service
public class AlternativeService {

	private static final Logger LOG = LoggerFactory.getLogger(AlternativeService.class);

	private static final int MAX_ALTERNATIVES = 3;
	/** Some may turn out to be different when they are planned. */
	private static final int MAX_CHECKED = 6;
	private static final double MAX_DEVIATION_METERS = 300;

	private final RouteService routes;
	private final HeatmapService heatmap;
	private final WegelustProperties properties;

	AlternativeService(RouteService routes, HeatmapService heatmap, WegelustProperties properties) {
		this.routes = routes;
		this.heatmap = heatmap;
		this.properties = properties;
	}

	public Duration expectedDuration(Wish wish) {
		return properties.suggestions().timeBudgetForSection(wish.toMeters() - wish.fromMeters());
	}

	public Result find(long userId, Wish wish, Search search) {
		if (wish.mode() == RouteMode.IMPORTED) {
			throw new IllegalArgumentException("An imported route has no alternatives");
		}
		search.report(SearchStep.ALTERNATIVES, 0);
		// it has just been planned, so its legs are still known
		Route route = routes.calculate(wish.waypoints(), wish.mode(), wish.profile());
		Section section = Section.of(wish.waypoints(), wish.mode(), route, wish.fromMeters(), wish.toMeters());
		long startedAt = System.nanoTime();
		SectionSearch.Result found = new SectionSearch(routes, heatmap.riddenWays(userId), section, wish.profile(), wish.ways(),
			MAX_CHECKED, properties.suggestions().maxCandidates(), search::isStopped, RandomGenerator.getDefault())
			.run(expectedDuration(wish), properties.brouter().searchParallelism());
		search.checkStopped();
		LOG.info("Calculated {} ways for a section in {} ms", found.calculated(),
			Duration.ofNanos(System.nanoTime() - startedAt).toMillis());
		RiddenWays ridden = heatmap.riddenWays(userId);
		List<Alternative> alternatives = new ArrayList<>();
		for (SectionCandidate way : found.best()) {
			search.checkStopped();
			if (alternatives.size() == MAX_ALTERNATIVES) {
				break;
			}
			plan(way, section, route, wish, ridden).ifPresent(alternatives::add);
		}
		return new Result(found.calculated(), alternatives);
	}

	/**
	 * Calculated like for planning, so that the route does not change afterwards. Without the detours to its points another
	 * way between them may be better, then it is not what has been compared.
	 */
	private Optional<Alternative> plan(SectionCandidate way, Section section, Route previous, Wish wish, RiddenWays ridden) {
		List<Waypoint> waypoints = section.waypointsWith(way.between());
		Route route;
		try {
			route = routes.calculate(waypoints, wish.mode(), wish.profile());
		} catch (RoutingException e) {
			LOG.info("Could not plan another way: {}", e.getMessage());
			return Optional.empty();
		}
		double moreMeters = route.distanceMeters() - previous.distanceMeters();
		if (Math.abs(moreMeters - (way.distance() - Geo.length(section.line()))) > MAX_DEVIATION_METERS) {
			return Optional.empty();
		}
		int first = section.before().size() - 1;
		double from = route.waypointDistances().get(first);
		double to = route.waypointDistances().get(first + way.between().size() + 1);
		List<Coordinate> line = Geo.part(route.coordinates(), from, to);
		return Optional.of(new Alternative(waypoints, line, moreMeters, route.ascentMeters() - previous.ascentMeters(),
			ridden.isEmpty() ? null : ridden.share(line), SurfaceSection.cut(route.surfaces(), from, to),
			wish.mode() == RouteMode.MULTI_DAY ? TripDay.of(waypoints, route) : List.of()));
	}

	/**
	 * @param fromMeters where the part begins that may lead somewhere else, from the start of the route
	 * @param ways       how much of that part should be new
	 */
	public record Wish(List<Waypoint> waypoints, RouteMode mode, BikeProfile profile, double fromMeters, double toMeters,
					   Criteria.Ways ways) {
	}

	/** @param calculated number of ways the alternatives were chosen from */
	public record Result(int calculated, List<Alternative> alternatives) {
	}

	/**
	 * @param waypoints   of the whole route with this alternative
	 * @param coordinates only of the part that is different
	 * @param moreMeters  how much longer it is, negative if it is shorter
	 * @param moreAscent  the same for the ascent in meters
	 * @param riddenShare part that has been ridden before, null without any recording
	 * @param days        of the whole trip with this alternative, empty for a route of a single day
	 */
	public record Alternative(List<Waypoint> waypoints, List<Coordinate> coordinates, double moreMeters, double moreAscent,
							  @Nullable Double riddenShare, List<SurfaceSection> surfaces, List<TripDay> days) {
	}
}
