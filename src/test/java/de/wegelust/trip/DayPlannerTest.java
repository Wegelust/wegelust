package de.wegelust.trip;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.poi.PoiService.Poi;
import de.wegelust.poi.PoiType;
import de.wegelust.routing.DayLimits;
import de.wegelust.routing.RoutingProvider.Leg;
import de.wegelust.trip.DayPlanner.Plan;
import de.wegelust.trip.DayPlanner.Window;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class DayPlannerTest {

	private static final DayLimits LIMITS = new DayLimits(100_000, 1000);

	@Test
	void choosesLodgingsThatDivideTheWayEvenly() {
		Plan plan = planner(flat(270), 3).plan(every(10, 270), 1.08, 10).orElseThrow();

		assertThat(plan.nights()).extracting(Poi::distanceFromStart).containsExactly(90_000.0, 180_000.0);
		assertThat(plan.ascentFits()).isTrue();
		assertThat(plan.unevenness()).isLessThan(0.01);
	}

	@Test
	void daysMayBeSlightlyLongerThanWanted() {
		assertThat(planner(flat(210), 2).plan(List.of(lodging(104, 0)), 1.08, 1)).isPresent();
		assertThat(planner(flat(230), 2).plan(every(5, 230), 1.08, 1)).isEmpty();
	}

	@Test
	void hillyDaysAreShorter() {
		// all of the climbing is on the first half
		Way way = way(200, km -> km < 100 ? km * 15 : 1500);

		Plan plan = planner(way, 3).plan(every(5, 200), 1.08, 1).orElseThrow();

		assertThat(plan.nights().getFirst().distanceFromStart()).isLessThan(70_000);
		assertThat(plan.ascentFits()).isTrue();
	}

	@Test
	void tellsWhenDaysCannotAvoidTooMuchAscent() {
		Plan plan = planner(way(100, km -> km * 40), 2).plan(every(5, 100), 1.08, 1).orElseThrow();

		assertThat(plan.ascentFits()).isFalse();
		assertThat(plan.nights().getFirst().distanceFromStart()).isEqualTo(50_000);
	}

	@Test
	void tellsHowCloseTheDaysAreToTheirLimits() {
		assertThat(planner(flat(100), 2).plan(every(10, 100), 1.08, 1).orElseThrow().usage()).isCloseTo(0.25, within(0.01));
		assertThat(planner(way(200, km -> km * 10), 2).plan(every(10, 200), 1.08, 1).orElseThrow().usage()).isGreaterThan(0.95);
	}

	@Test
	void prefersLodgingsCloseToTheWay() {
		Plan plan = planner(flat(160), 2).plan(List.of(lodging(80, 2000), lodging(82, 50)), 1.08, 1).orElseThrow();

		assertThat(plan.nights().getFirst().distanceFromStart()).isEqualTo(82_000);
	}

	@Test
	void prefersLodgingsThatSuitCyclists() {
		Poi certified = new Poi("node/1", PoiType.HOTEL, null, null, null, true, false, 8, 49, false, 300, 82_000);

		assertThat(planner(flat(160), 2).plan(List.of(lodging(80, 0), certified), 1.08, 1).orElseThrow().nights())
			.containsExactly(certified);
		// but not at any price
		assertThat(planner(flat(160), 2).plan(List.of(lodging(80, 0), certified.at(105_000)), 1.08, 1).orElseThrow().nights())
			.extracting(Poi::distanceFromStart).containsExactly(80_000.0);
	}

	@Test
	void searchesOnlyWhereADayMayEnd() {
		List<Window> windows = planner(flat(290), 3).windows();

		assertThat(windows).hasSize(2);
		// the last two days suffice for 220 km, the first one for 110 km
		assertThat(windows.getFirst().from()).isCloseTo(70_000, within(1500.0));
		assertThat(windows.getFirst().to()).isCloseTo(110_000, within(1500.0));
		assertThat(windows.getLast().from()).isCloseTo(180_000, within(1500.0));
		assertThat(windows.getLast().to()).isCloseTo(220_000, within(1500.0));
	}

	@Test
	void windowsOfAShortWayAreCloseToEqualDays() {
		Window window = planner(flat(60), 2).windows().getFirst();

		assertThat(window.from()).isGreaterThan(15_000);
		assertThat(window.to()).isLessThan(45_000);
	}

	@Test
	void spreadsDaysOfRest() {
		assertThat(DayPlanner.nights(4, 0)).containsExactly(1, 1, 1, 1);
		assertThat(DayPlanner.nights(4, 1)).containsExactly(1, 1, 2, 1);
		assertThat(DayPlanner.nights(5, 2)).containsExactly(1, 2, 1, 2, 1);
		assertThat(DayPlanner.nights(1, 3)).containsExactly(4);
	}

	private static DayPlanner planner(Way way, int days) {
		return new DayPlanner(way, days, LIMITS);
	}

	private static Way flat(int kilometers) {
		return way(kilometers, _ -> 0);
	}

	/** To the north with a point for each kilometer. */
	private static Way way(int kilometers, java.util.function.IntToDoubleFunction elevation) {
		double degrees = 1000 / Geo.distance(new Coordinate(8, 48), new Coordinate(8, 49));
		List<Coordinate> line = new ArrayList<>();
		for (int km = 0; km <= kilometers; km++) {
			line.add(new Coordinate(8, 48 + km * degrees, elevation.applyAsDouble(km)));
		}
		return Way.of(List.of(new Leg(line, Geo.ascent(line))));
	}

	private static List<Poi> every(int step, int kilometers) {
		return IntStream.range(1, kilometers / step).mapToObj(i -> lodging(i * step, 0)).toList();
	}

	private static Poi lodging(int km, double distanceToRoute) {
		return new Poi("node/" + km, PoiType.HOTEL, null, null, null, false, false, 8, 49, false, distanceToRoute, km * 1000);
	}
}
