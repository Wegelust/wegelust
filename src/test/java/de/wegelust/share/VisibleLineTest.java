package de.wegelust.share;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.routing.Surface;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.TripDay;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class VisibleLineTest {

	/** About 11.1 km to the north, climbs 10 m on each of the 100 parts. */
	private static final List<Coordinate> LINE = IntStream.rangeClosed(0, 100)
		.mapToObj(i -> new Coordinate(8, 49 + i * 0.001, 100.0 + i * 10)).toList();
	private static final double LENGTH = Geo.length(LINE);

	/** Around the first and the last point, so that exactly the radius is missing. */
	private static final HiddenArea START = new HiddenArea(LINE.getFirst());
	private static final HiddenArea END = new HiddenArea(LINE.getLast());

	private static VisibleLine line(@Nullable HiddenArea start, @Nullable HiddenArea end) {
		return VisibleLine.of(LINE, start, end).orElseThrow();
	}

	@Test
	void nothingIsMissingUnlessItIsHidden() {
		assertThat(line(null, null).coordinates()).isEqualTo(LINE);
		assertThat(line(null, null).distance(12_000)).isEqualTo(12_000);
		assertThat(line(null, null).mayShow(LINE.getFirst())).isTrue();
	}

	@Test
	void startAndEndAreHiddenOnTheirOwn() {
		VisibleLine start = line(START, null);
		assertThat(Geo.distance(LINE.getFirst(), start.coordinates().getFirst())).isCloseTo(1200, within(1.0));
		assertThat(start.coordinates().getLast()).isEqualTo(LINE.getLast());

		VisibleLine end = line(null, END);
		assertThat(end.coordinates().getFirst()).isEqualTo(LINE.getFirst());
		assertThat(Geo.distance(LINE.getLast(), end.coordinates().getLast())).isCloseTo(1200, within(1.0));
	}

	@Test
	void theNumbersBelongToTheVisiblePart() {
		VisibleLine line = line(START, END);
		assertThat(line.distance(LENGTH)).isCloseTo(LENGTH - 2400, within(1.0));
		assertThat(line.ascent(1000)).isCloseTo(1000 - 2400 / LENGTH * 1000, within(2.0));
	}

	@Test
	void surfacesAndDaysBeginAtTheVisibleStart() {
		VisibleLine line = line(START, END);
		List<SurfaceSection> surfaces = line.surfaces(List.of(new SurfaceSection(Surface.ASPHALT, 0, 800),
			new SurfaceSection(Surface.GRASS, 800, 5000), new SurfaceSection(Surface.ASPHALT, 5000, LENGTH)));
		assertThat(surfaces).extracting(SurfaceSection::surface).containsExactly(Surface.GRASS, Surface.ASPHALT);
		assertThat(surfaces.getFirst().fromMeters()).isZero();
		assertThat(surfaces.getFirst().toMeters()).isCloseTo(3800, within(0.1));
		assertThat(surfaces.getLast().toMeters()).isCloseTo(LENGTH - 2400, within(0.1));
		assertThat(line.surfaces(null)).isEmpty();

		List<TripDay> days = line.days(List.of(new TripDay(1, 0, 900, 80, 1, 1), new TripDay(2, 900, 6000, 460, 2, 1),
			new TripDay(3, 6000, LENGTH, 460, 3, 0)));
		assertThat(days).extracting(TripDay::number).containsExactly(2, 3);
		assertThat(days.getFirst().fromMeters()).isZero();
		assertThat(days.getFirst().toMeters()).isCloseTo(4800, within(0.1));
		assertThat(days.getLast().toMeters()).isCloseTo(LENGTH - 2400, within(0.1));
	}

	@Test
	void placesDoNotTellWhereAHiddenPartIs() {
		VisibleLine line = line(START, END);
		assertThat(line.mayShow(LINE.getFirst())).isFalse();
		assertThat(line.mayShow(new Coordinate(8.01, 49))).as("beyond the start").isFalse();
		assertThat(line.mayShow(LINE.getLast())).isFalse();
		assertThat(line.mayShow(new Coordinate(8.001, 49.05))).isTrue();
	}

	@Test
	void aLineCanBeTooShort() {
		List<Coordinate> kilometer = LINE.subList(0, 11);
		assertThat(VisibleLine.of(kilometer, START, null)).as("does not leave the area").isEmpty();
		assertThat(VisibleLine.of(LINE.subList(0, 21), START, new HiddenArea(LINE.get(20)))).as("the areas overlap").isEmpty();
		assertThat(VisibleLine.of(kilometer, null, null)).isPresent();
	}

	/** Also those of a loop, and of a device that records while it lies at home. */
	@Test
	void metersCloseToTheStartDoNotCount() {
		List<Coordinate> line = new ArrayList<>();
		Random random = new Random(1);
		for (int i = 0; i < 1200; i++) {
			line.add(new Coordinate(8 + random.nextGaussian() * 0.0001, 49 + random.nextGaussian() * 0.0001));
		}
		// around the block, and back to the door
		line.addAll(List.of(new Coordinate(8.003, 49), new Coordinate(8.003, 49.003), new Coordinate(8, 49.003), new Coordinate(8, 49)));
		line.addAll(LINE);
		VisibleLine visible = VisibleLine.of(line, START, null).orElseThrow();
		assertThat(visible.coordinates()).allSatisfy(point -> assertThat(Geo.distance(LINE.getFirst(), point)).isGreaterThan(1199));
		assertThat(visible.distance(Geo.length(line))).isCloseTo(LENGTH - 1200, within(1.0));
	}

	/** Ten minutes at a place in the middle, and very different speeds before and after it. */
	@Test
	void pointsTellNeitherStopsNorSpeed() {
		List<Coordinate> line = new ArrayList<>();
		List<Instant> times = new ArrayList<>();
		Instant time = Instant.parse("2026-05-01T04:17:00Z");
		Random random = new Random(1);
		for (double meters = 0; meters < 5000; meters += 3) {
			line.add(Geo.move(LINE.getFirst(), meters, 0));
			times.add(time = time.plusSeconds(1));
		}
		for (int i = 0; i < 600; i++) {
			line.add(Geo.move(LINE.getFirst(), 5000 + random.nextDouble(10), random.nextDouble(0.001)));
			times.add(time = time.plusSeconds(1));
		}
		for (double meters = 5010; meters < 10_000; meters += 12) {
			line.add(Geo.move(LINE.getFirst(), meters, 0));
			times.add(time = time.plusSeconds(1));
		}
		double length = Geo.length(line);
		assertThat(length).isGreaterThan(11_000);
		VisibleLine visible = VisibleLine.of(line, null, null).orElseThrow().evenly(times);

		List<Coordinate> points = visible.coordinates();
		assertThat(points.getFirst()).isEqualTo(line.getFirst());
		assertThat(points.getLast()).isEqualTo(line.getLast());
		for (int i = 1; i < points.size() - 1; i++) {
			assertThat(Geo.distance(points.get(i - 1), points.get(i))).isCloseTo(15, within(0.01));
		}
		assertThat(Geo.length(points)).isCloseTo(10_000, within(20.0));

		// what follows the stop is still where it belongs
		double second = length - 1000;
		List<SurfaceSection> surfaces = visible.surfaces(List.of(new SurfaceSection(Surface.ASPHALT, 0, second), new SurfaceSection(Surface.GRASS, second, length)));
		assertThat(surfaces.getLast().toMeters() - surfaces.getLast().fromMeters()).isCloseTo(1000, within(5.0));
		assertThat(surfaces.getLast().toMeters()).isCloseTo(Geo.length(points), within(0.01));
	}
}
