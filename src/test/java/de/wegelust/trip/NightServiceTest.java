package de.wegelust.trip;

import de.wegelust.geo.Coordinate;
import de.wegelust.poi.PoiService;
import de.wegelust.poi.PoiService.Gap;
import de.wegelust.poi.PoiService.Poi;
import de.wegelust.poi.PoiType;
import de.wegelust.trip.NightService.Night;
import de.wegelust.trip.NightService.NightMoves;
import de.wegelust.trip.NightService.Offer;
import de.wegelust.trip.NightService.Target;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** On a route of 100 km that leads straight to the north. */
class NightServiceTest {

	private static final double LENGTH = 100_000;

	@Test
	void offersTheClosestLodgingsInTheOrderOfTheRoute() {
		List<Poi> lodgings = IntStream.range(0, 20).mapToObj(i -> lodging("h" + i, 41 + i, 0)).toList();

		Offer offer = offerAt(lodgings, 50);

		assertThat(offer.near()).isTrue();
		assertThat(offer.ids()).hasSize(8).contains("h9").isSubsetOf(IntStream.range(5, 14).mapToObj(i -> "h" + i).toList());
		assertThat(offer.ids()).isEqualTo(lodgings.stream().map(Poi::id).filter(offer.ids()::contains).toList());
	}

	@Test
	void alwaysOffersThoseNearbyThatSuitCyclists() {
		List<Poi> lodgings = Stream.concat(IntStream.range(0, 12).mapToObj(i -> lodging("h" + i, 50, i)),
			Stream.of(certified("certified", 59.5, 0), certified("too far", 61, 0))).toList();

		assertThat(offerAt(lodgings, 50).ids()).hasSize(8).endsWith("certified");
	}

	@Test
	void offersTheBestOfTheNextTownsIfThereIsNothingNear() {
		List<Poi> lodgings = List.of(lodging("x", 30, 0), certified("b", 34.5, 0), lodging("a", 35, 0), lodging("c", 65, 0),
			certified("d", 65.5, 0), certified("e", 68, 0));

		assertThat(offerAt(lodgings, 50)).satisfies(offer -> {
			assertThat(offer.near()).isFalse();
			assertThat(offer.ids()).containsExactly("b", "d");
		});
		assertThat(offerAt(lodgings.subList(0, 1), 50).ids()).containsExactly("x");
		assertThat(NightService.offers(List.of(), LENGTH)).containsExactly(new Offer(0, false, List.of()));
	}

	@Test
	void tellsOnlyWhereTheOffersChange() {
		assertThat(NightService.offers(List.of(lodging("a", 50, 0)), LENGTH)).containsExactly(
			new Offer(0, false, List.of("a")), new Offer(40, true, List.of("a")), new Offer(61, false, List.of("a")));
	}

	@Test
	void movesANightToTheBestLodgingOfTheNextTown() {
		List<Poi> lodgings = List.of(lodging("a", 40, 100), certified("b", 41, 1000), lodging("now", 50, 0), lodging("other", 51, 0),
			lodging("c", 60, 100), certified("d", 61, 1500), lodging("e", 64, 0));

		NightMoves moves = moves(lodgings, night("now", 50)).getFirst();

		assertThat(moves.earlier()).isEqualTo("b");
		// 1.4 km farther away is too much
		assertThat(moves.later()).isEqualTo("c");
		assertThat(moves.alternative()).isEqualTo("other");
		assertThat(moves.alternativeMeters()).isBetween(990.0, 1010.0);
	}

	@Test
	void doesNotMakeADayTooShort() {
		List<Poi> lodgings = List.of(lodging("a", 4, 0), lodging("b", 4.5, 0), lodging("now", 20, 0), lodging("c", 36, 0), lodging("d", 37, 0),
			lodging("next", 40, 0), lodging("e", 96, 0), lodging("f", 97, 0));

		assertThat(moves(lodgings, night("now", 20), night("next", 40))).allSatisfy(moves -> {
			assertThat(moves.later()).isNull();
			assertThat(moves.targets()).extracting(Target::id).doesNotContain("a", "b", "e", "f");
		}).first().satisfies(moves -> assertThat(moves.earlier()).isNull());
	}

	@Test
	void leadsADraggedNightToTheBestLodgingOfTheClosestTown() {
		List<Poi> lodgings = List.of(lodging("a", 30, 0), certified("b", 30.5, 0), lodging("c", 50, 0), lodging("d", 50.1, 2500), lodging("e", 70, 0),
			lodging("f", 70.5, 0));

		List<Target> targets = moves(lodgings, night("c", 50)).getFirst().targets();

		assertThat(targets).extracting(Target::id).containsExactly("b", "c", "e", "f");
		assertThat(targets.get(1).fromMeters()).isBetween(40_000.0, 40_500.0);
		assertThat(targets.get(2).fromMeters()).isBetween(60_000.0, 60_250.0);
	}

	@Test
	void findsALodgingForANightWithoutOne() {
		Poi close = lodging("close", 50, 0);

		assertThat(moves(List.of(close), new Night(50_000, position(50), null, null)).getFirst().alternative()).isEqualTo("close");
		assertThat(moves(List.of(close), night("close", 50)).getFirst().alternative()).isNull();
		// the same one with another id
		assertThat(moves(List.of(close), new Night(50_000, position(50.1), "gpx/1", "CLOSE")).getFirst().alternative()).isNull();
	}

	@Test
	void tellsWhereDataIsMissing() {
		NightMoves moves = NightService.moves(new PoiService.Result(List.of(), List.of(new Gap(60_000, 70_000))), 2000, LENGTH,
			List.of(night("now", 50))).nights().getFirst();

		assertThat(moves.earlierIncomplete()).isFalse();
		assertThat(moves.laterIncomplete()).isTrue();
		assertThat(moves.incomplete()).isFalse();
		assertThat(moves.targets()).isEmpty();
	}

	private static Offer offerAt(List<Poi> lodgings, int kilometer) {
		return NightService.offers(lodgings, LENGTH).stream().filter(offer -> offer.fromKilometer() <= kilometer).toList().getLast();
	}

	private static List<NightMoves> moves(List<Poi> lodgings, Night... nights) {
		return NightService.moves(new PoiService.Result(lodgings, List.of()), 2000, LENGTH, List.of(nights)).nights();
	}

	private static Night night(String id, double km) {
		return new Night(km * 1000, position(km), id, null);
	}

	private static Coordinate position(double km) {
		return new Coordinate(8, 49 + km / 111.195);
	}

	private static Poi lodging(String id, double km, double distanceToRoute) {
		return poi(id, km, distanceToRoute, false);
	}

	private static Poi certified(String id, double km, double distanceToRoute) {
		return poi(id, km, distanceToRoute, true);
	}

	private static Poi poi(String id, double km, double distanceToRoute, boolean bikeFriendly) {
		return new Poi(id, PoiType.HOTEL, id, null, null, bikeFriendly, false, 8, position(km).lat(), false, distanceToRoute, km * 1000);
	}
}
