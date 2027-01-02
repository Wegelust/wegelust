package de.wegelust.web;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.annotation.Nulls;
import de.wegelust.WegelustProperties;
import de.wegelust.geo.Area;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.poi.OpeningTimes;
import de.wegelust.poi.PoiService;
import de.wegelust.poi.PoiType;
import de.wegelust.trip.NightService;
import de.wegelust.trip.TripCriteria;
import de.wegelust.user.SignedInUser;
import de.wegelust.web.SearchApiController.LodgingRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Places along a line or in an area. */
@RestController
@RequestMapping("/api")
class PoiApiController {

	/** Closer places are at the route, the positions are not more exact than that. */
	private static final int AT_ROUTE_METERS = 50;

	private final PoiService pois;
	private final NightService nights;
	private final WorkLimit limit;
	private final ZoneId zone;

	PoiApiController(PoiService pois, NightService nights, WorkLimit limit, WegelustProperties properties) {
		this.pois = pois;
		this.nights = nights;
		this.limit = limit;
		this.zone = properties.timeZone();
	}

	@PostMapping("/pois/supplies")
	SupplyResponse supplies(@AuthenticationPrincipal SignedInUser user, HttpSession session,
							@Valid @RequestBody AlongRequest request) {
		return limit.run(user, session.getId(), () -> SupplyResponse.of(
			pois.findSupplies(line(request.coordinates()), request.types()), LocalDate.now(zone)));
	}

	/** Lodgings along a route, with those that are offered for a night anywhere on it. */
	@PostMapping("/pois/lodgings")
	NightService.Along lodgings(@AuthenticationPrincipal SignedInUser user, HttpSession session,
								 @Valid @RequestBody AlongRequest request) {
		return limit.run(user, session.getId(), () -> nights.findAlong(line(request.coordinates()), request.types()));
	}

	/** Where the nights of a trip can be moved to. */
	@PostMapping("/pois/nights")
	NightService.Moves nights(@AuthenticationPrincipal SignedInUser user, HttpSession session,
							  @Valid @RequestBody NightsRequest request) {
		LodgingRequest lodging = request.lodging();
		return limit.run(user, session.getId(), () -> nights.findMoves(line(request.coordinates()),
			lodging == null ? null : new TripCriteria.Lodging(lodging.types(), lodging.maxDistanceMeters()),
			request.nights().stream().map(NightRequest::toNight)
				.sorted(Comparator.comparingDouble(NightService.Night::distanceFromStart)).toList()));
	}

	private static List<Coordinate> line(List<double[]> coordinates) {
		List<Coordinate> line = coordinates.stream().map(Coordinate::fromArray).toList();
		if (Geo.isTooLong(line)) {
			throw new IllegalArgumentException("The line is too long");
		}
		return line;
	}

	@PostMapping("/pois/area")
	PoiService.AreaResult poisInArea(@AuthenticationPrincipal SignedInUser user, HttpSession session,
									 @Valid @RequestBody AreaRequest request) {
		return limit.run(user, session.getId(), () -> pois.findIn(
			new Area(request.west(), request.south(), request.east(), request.north()), request.types(),
			Coordinate.fromArray(request.center())));
	}

	record SupplyResponse(List<Supply> pois, List<PoiService.Gap> uncovered, int maxDistanceMeters) {

		private static SupplyResponse of(PoiService.SupplyResult result, LocalDate today) {
			return new SupplyResponse(result.pois().stream().map(poi -> Supply.of(poi, today)).toList(), result.uncovered(), result.maxDistanceMeters());
		}
	}

	/**
	 * @param atRoute whether nobody has to leave the route for it
	 * @param hours   when it is open, in a few words. Null if that is not known and nobody would expect it.
	 * @param times   null if the text of OpenStreetMap is not clear
	 */
	record Supply(@JsonUnwrapped PoiService.Poi poi, boolean atRoute, @Nullable String hours, @Nullable OpeningTimes times) {

		private static Supply of(PoiService.Poi poi, LocalDate today) {
			OpeningTimes times = OpeningTimes.of(poi.openingHours(), poi.type(), today).orElse(null);
			String unclear = poi.openingHours() == null && poi.type().hasOpeningHours() ? "Zeiten unbekannt" : poi.openingHours();
			return new Supply(poi, poi.distanceToRoute() <= AT_ROUTE_METERS, times == null ? unclear : times.summary(), times);
		}
	}

	/** @param center the places closest to it come first, after those that suit cyclists */
	record AreaRequest(double west, double south, double east, double north, @NotNull double[] center,
					   @NotNull @Size(min = 1) Set<PoiType> types) {
	}

	record AlongRequest(@NotNull @Size(min = 2, max = 200_000) List<double[]> coordinates,
						@NotNull @Size(min = 1) Set<PoiType> types) {
	}

	/**
	 * Nights that are null are refused while reading the request. A constraint for the elements could be checked before the one
	 * for the size, and always for all of them.
	 *
	 * @param lodging what the user wants, null for the usual
	 */
	record NightsRequest(@NotNull @Size(min = 2, max = 200_000) List<double[]> coordinates,
						 @Nullable @Valid LodgingRequest lodging,
						 @NotNull @Size(max = RouteApiController.MAX_WAYPOINTS) @JsonSetter(contentNulls = Nulls.FAIL) List<@Valid NightRequest> nights) {
	}

	/** @param poiId null if the night is somewhere without a lodging */
	record NightRequest(@Min(0) @Max(10_000_000) double distanceFromStart, @Min(-180) @Max(180) double lon, @Min(-90) @Max(90) double lat,
						@Nullable @Size(max = 100) String poiId, @Nullable @Size(max = 255) String name) {

		private NightService.Night toNight() {
			return new NightService.Night(distanceFromStart, new Coordinate(lon, lat), poiId, name);
		}
	}
}
