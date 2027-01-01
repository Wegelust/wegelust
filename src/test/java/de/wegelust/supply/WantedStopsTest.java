package de.wegelust.supply;

import de.wegelust.poi.PoiService.Poi;
import de.wegelust.poi.PoiType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class WantedStopsTest {

	/** A stop may be up to 6 km earlier or later. */
	private static final double DISTANCE = 60_000;
	private static final WantedStop ICE_CREAM = new WantedStop(Set.of(PoiType.ICE_CREAM), 40_000);

	@Test
	void choosesThePlaceClosestToTheWantedPosition() {
		assertThat(choose(List.of(ice(20_000), ice(37_000), ice(41_000), ice(45_000)), ICE_CREAM).stops())
			.extracting(stop -> stop.poi().distanceFromStart()).containsExactly(41_000.0);
	}

	@Test
	void tellsWhichStopsHaveNoPlace() {
		WantedStop water = new WantedStop(Set.of(PoiType.DRINKING_WATER), 20_000);

		WantedStops.Choice choice = choose(List.of(ice(20_000), ice(33_000), ice(47_000)), ICE_CREAM, water);

		assertThat(choice.stops()).isEmpty();
		assertThat(choice.missing()).containsExactly(water, ICE_CREAM);
	}

	@Test
	void leadsOnlyToPlacesCloseToTheRoute() {
		assertThat(choose(List.of(poi(PoiType.ICE_CREAM, 40_000, 600)), ICE_CREAM).missing()).containsExactly(ICE_CREAM);
	}

	@Test
	void prefersAPlaceWithAnotherOneNearby() {
		assertThat(choose(List.of(ice(40_000), ice(42_000), ice(42_500)), ICE_CREAM).stops())
			.extracting(stop -> stop.poi().distanceFromStart()).containsExactly(42_000.0);
	}

	@Test
	void aStopForAnythingLeavesTheOnlyPlaceToAnotherStop() {
		WantedStop any = new WantedStop(Set.of(PoiType.ICE_CREAM, PoiType.BAKERY), 40_000);
		Poi bakery = poi(PoiType.BAKERY, 42_000, 0);

		WantedStops.Choice choice = choose(List.of(ice(40_000), bakery), any, ICE_CREAM);

		assertThat(choice.missing()).isEmpty();
		assertThat(choice.stops()).containsExactly(new WantedStops.Chosen(ICE_CREAM, ice(40_000)), new WantedStops.Chosen(any, bakery));
	}

	@Test
	void findsTheClosestAlternativeOfTheSameKind() {
		List<Poi> pois = List.of(ice(39_400), ice(40_000), poi(PoiType.BAKERY, 40_100, 0), ice(40_300), ice(41_500));

		assertThat(alternatives(pois, new WantedStops.Chosen(ICE_CREAM, ice(40_000)))).containsExactly(40_300.0);
		assertThat(alternatives(pois, new WantedStops.Chosen(ICE_CREAM, ice(41_500)))).isEmpty();
	}

	@Test
	void doesNotReplaceFoodByWater() {
		WantedStop any = new WantedStop(Set.of(PoiType.BAKERY, PoiType.CEMETERY), 40_000);
		Poi bakery = poi(PoiType.BAKERY, 40_000, 0);
		Poi cemetery = poi(PoiType.CEMETERY, 40_100, 0);
		List<Poi> pois = List.of(bakery, cemetery, poi(PoiType.BAKERY, 40_800, 0));

		assertThat(alternatives(pois, new WantedStops.Chosen(any, bakery))).containsExactly(40_800.0);
		assertThat(alternatives(pois, new WantedStops.Chosen(any, cemetery))).containsExactly(40_000.0);
	}

	@Test
	void prefersPlacesThatSuitCyclists() {
		Poi certified = certified(41_000);
		List<Poi> pois = List.of(ice(40_000), ice(40_900), certified);

		assertThat(choose(pois, ICE_CREAM).stops()).extracting(WantedStops.Chosen::poi).containsExactly(certified);
		// 900 m away instead of 800 m
		assertThat(alternatives(List.of(ice(40_100), ice(39_300), certified), new WantedStops.Chosen(ICE_CREAM, ice(40_100))))
			.containsExactly(41_000.0);
		// but not at any price
		assertThat(choose(List.of(ice(40_000), ice(40_900), certified(45_000)), ICE_CREAM).stops())
			.extracting(stop -> stop.poi().distanceFromStart()).containsExactly(40_000.0);
	}

	private static Poi certified(double distanceFromStart) {
		return new Poi("certified/" + distanceFromStart, PoiType.ICE_CREAM, null, null, null, true, false, 8,
			49 + distanceFromStart / 111_195, false, 0, distanceFromStart);
	}

	private static WantedStops.Choice choose(List<Poi> pois, WantedStop... wanted) {
		return WantedStops.choose(pois, DISTANCE, List.of(wanted));
	}

	private static List<Double> alternatives(List<Poi> pois, WantedStops.Chosen stop) {
		return WantedStops.findAlternatives(pois, List.of(stop)).stream().map(Poi::distanceFromStart).toList();
	}

	private static Poi ice(double distanceFromStart) {
		return poi(PoiType.ICE_CREAM, distanceFromStart, 0);
	}

	/** On a route that leads straight to the north. */
	private static Poi poi(PoiType type, double distanceFromStart, double distanceToRoute) {
		return new Poi(type + "/" + distanceFromStart, type, null, null, null, false, false, 8, 49 + distanceFromStart / 111_195, false, distanceToRoute,
			distanceFromStart);
	}
}
