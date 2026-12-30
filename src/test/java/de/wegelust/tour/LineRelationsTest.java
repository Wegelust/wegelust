package de.wegelust.tour;

import de.wegelust.geo.Coordinate;
import de.wegelust.tour.LineRelations.Related;
import de.wegelust.tour.TourOverviewService.Line;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.LongFunction;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class LineRelationsTest {

	private static final Coordinate START = new Coordinate(8, 49);
	private static final List<Coordinate> SHORT = List.of(START, new Coordinate(8.04, 49));
	private static final List<Coordinate> LONG = List.of(START, new Coordinate(8.04, 49), new Coordinate(8.04, 49.05));
	private static final List<Coordinate> NORTH = List.of(START, new Coordinate(8, 49.05));

	/** The ids of the lines that have been compared. */
	private final Set<Long> compared = new HashSet<>();

	@Test
	void mostRiddenTourIsOnTop() {
		// a ride along the long tour covers the short one as well
		assertThat(drawn(lines(SHORT, LONG, NORTH), lines(LONG, LONG, NORTH))).containsExactly(3L, 2L, 1L);
		assertThat(drawn(lines(SHORT, NORTH), lines(NORTH))).containsExactly(1L, 2L);
	}

	@Test
	void rideAlongPartOfTheTourDoesNotCount() {
		assertThat(drawn(lines(NORTH, LONG), lines(SHORT, SHORT))).containsExactly(2L, 1L);
	}

	@Test
	void toursSharingARoadDiffer() {
		assertThat(colors(calculate(lines(SHORT, LONG, NORTH), lines()).plans()).values()).doesNotHaveDuplicates();
	}

	@Test
	void plansOfTheSameTourShareAColorAndCount() {
		SortedMap<Long, List<Coordinate>> tours = lines(NORTH, SHORT, shifted(0.0001));

		Map<Long, Integer> colors = colors(calculate(tours, lines()).plans());

		assertThat(colors.get(3L)).isEqualTo(colors.get(1L)).isNotEqualTo(colors.get(2L));
		assertThat(drawn(tours, lines())).startsWith(2L);
	}

	@Test
	void rideBelongsToATourOnlyIfBothCoverEachOther() {
		assertThat(calculate(lines(SHORT, LONG, NORTH), lines(LONG, SHORT)).plans())
			.extracting(Related::id, Related::rides)
			.containsExactly(tuple(1L, List.of(2L)), tuple(2L, List.of(1L)), tuple(3L, List.of()));
	}

	@Test
	void ridesAlongTheSameWayShareALine() {
		assertThat(calculate(lines(), lines(NORTH, SHORT, NORTH, LONG, SHORT)).ways())
			.extracting(Related::id, Related::rides)
			.containsExactly(tuple(1L, List.of(1L, 3L)), tuple(2L, List.of(2L, 5L)), tuple(4L, List.of(4L)));
	}

	@Test
	void addingOneAfterTheOtherIsTheSameAsAllAtOnce() {
		SortedMap<Long, List<Coordinate>> tours = lines(SHORT, LONG, NORTH, shifted(0.0001));
		SortedMap<Long, List<Coordinate>> rides = lines(NORTH, SHORT, NORTH, LONG, SHORT);

		LineRelations relations = LineRelations.NONE;
		for (long id = 1; id <= 5; id++) {
			relations = update(relations, new TreeMap<>(tours.headMap(id + 1)), new TreeMap<>(rides.headMap(id + 1)));
		}

		assertThat(relations).isEqualTo(calculate(tours, rides));
	}

	@Test
	void onlyWhatIsNewIsCompared() {
		LineRelations before = calculate(lines(NORTH), lines(SHORT, SHORT, SHORT, NORTH));
		compared.clear();

		LineRelations after = update(before, lines(NORTH), lines(SHORT, SHORT, SHORT, NORTH, SHORT));

		// the ways are represented by the first and the fourth, the tour has the first id as well
		assertThat(compared).containsExactlyInAnyOrder(1L, 4L, 5L);
		assertThat(after.ways()).extracting(Related::rides).containsExactly(List.of(1L, 2L, 3L, 5L), List.of(4L));
	}

	@Test
	void anotherRideRepresentsTheWayWhenTheFirstOneIsGone() {
		SortedMap<Long, List<Coordinate>> rides = lines(NORTH, SHORT, NORTH, NORTH);
		LineRelations before = calculate(lines(NORTH), rides);
		rides.remove(1L);

		LineRelations after = update(before, lines(NORTH), rides);

		assertThat(after.ways()).extracting(Related::id, Related::rides, Related::covering)
			.containsExactly(tuple(2L, List.of(2L), List.of(2L)), tuple(3L, List.of(3L, 4L), List.of(3L, 4L)));
		assertThat(after.plans()).extracting(Related::rides).containsExactly(List.of(3L, 4L));
	}

	@Test
	void changedLinesAreComparedAgainAndOthersKeepTheirColor() {
		LineRelations before = calculate(lines(NORTH, SHORT, NORTH), lines(NORTH, SHORT));

		LineRelations after = update(before, lines(NORTH, SHORT, LONG), lines(SHORT, SHORT));

		assertThat(after.plans()).extracting(Related::rides, Related::plans)
			.containsExactly(tuple(List.of(), List.of()), tuple(List.of(1L, 2L), List.of()), tuple(List.of(), List.of()));
		assertThat(after.ways()).extracting(Related::rides).containsExactly(List.of(1L, 2L));
		assertThat(colors(after.plans())).contains(Map.entry(1L, colors(before.plans()).get(1L)), Map.entry(2L, colors(before.plans()).get(2L)));
	}

	@Test
	void linesFarApartShareNothing() {
		ComparableLine north = new ComparableLine(NORTH);

		assertThat(north.share(new ComparableLine(List.of(new Coordinate(9, 49), new Coordinate(9, 49.05))))).isZero();
		assertThat(north.share(new ComparableLine(List.of()))).isZero();
		assertThat(new ComparableLine(List.of()).share(north)).isZero();
	}

	@Test
	void lineInTheNextCellIsTheSameWay() {
		ComparableLine north = new ComparableLine(NORTH);

		// cells are 0.00042 degrees wide
		assertThat(north.share(new ComparableLine(shifted(0.0004)))).isEqualTo(1);
		assertThat(north.share(new ComparableLine(shifted(-0.0004)))).isEqualTo(1);
		assertThat(north.share(new ComparableLine(shifted(0.0013)))).isZero();
	}

	private static List<Coordinate> shifted(double degrees) {
		return NORTH.stream().map(point -> new Coordinate(point.lon() + degrees, point.lat())).toList();
	}

	private LineRelations calculate(SortedMap<Long, List<Coordinate>> tours, SortedMap<Long, List<Coordinate>> rides) {
		return update(LineRelations.NONE, tours, rides);
	}

	private LineRelations update(LineRelations relations, SortedMap<Long, List<Coordinate>> tours, SortedMap<Long, List<Coordinate>> rides) {
		return relations.update(hashes(rides), hashes(tours), comparable(rides), comparable(tours));
	}

	private LongFunction<ComparableLine> comparable(Map<Long, List<Coordinate>> lines) {
		LongFunction<ComparableLine> comparable = TourOverviewService.comparable(lines);
		return id -> {
			compared.add(id);
			return comparable.apply(id);
		};
	}

	private static SortedMap<Long, String> hashes(Map<Long, List<Coordinate>> lines) {
		return new TreeMap<>(lines.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, line -> line.getValue().toString())));
	}

	private List<Long> drawn(SortedMap<Long, List<Coordinate>> tours, SortedMap<Long, List<Coordinate>> rides) {
		return TourOverviewService.draw(calculate(tours, rides).plans(), tours).stream().map(Line::id).toList();
	}

	private static Map<Long, Integer> colors(List<Related> lines) {
		return lines.stream().collect(Collectors.toMap(Related::id, Related::color));
	}

	@SafeVarargs
	private static SortedMap<Long, List<Coordinate>> lines(List<Coordinate>... lines) {
		SortedMap<Long, List<Coordinate>> byId = new TreeMap<>();
		for (List<Coordinate> line : lines) {
			byId.put(byId.size() + 1L, line);
		}
		return byId;
	}
}
