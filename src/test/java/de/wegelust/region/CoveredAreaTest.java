package de.wegelust.region;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CoveredAreaTest {

	private static Outline rectangle(double west, double south, double east, double north) {
		return Outline.parse("name\n1\n%s %s\n%s %s\n%s %s\n%s %s\nEND\nEND\n"
			.formatted(west, south, east, south, east, north, west, north));
	}

	@Test
	void mergesRegionsThatOverlap() {
		List<List<List<double[]>>> polygons = CoveredArea.merge(List.of(rectangle(8, 49, 9, 50), rectangle(8.9, 49, 10, 50)));

		assertThat(polygons).hasSize(1);
		assertThat(polygons.getFirst()).hasSize(1);
		assertThat(polygons.getFirst().getFirst()).extracting(point -> point[0]).contains(8.0, 10.0);
		// nothing is left of the borders between them
		assertThat(polygons.getFirst().getFirst()).allSatisfy(point -> assertThat(point[1]).isIn(49.0, 50.0));
		assertThat(polygons.getFirst().getFirst().getFirst()).isEqualTo(polygons.getFirst().getFirst().getLast());
	}

	@Test
	void keepsHolesAndSeparateAreas() {
		List<List<List<double[]>>> polygons = CoveredArea.merge(List.of(Outline.parse(OutlineTest.POLY), rectangle(20, 40, 21, 41)));

		assertThat(polygons).hasSize(3);
		assertThat(polygons).filteredOn(polygon -> polygon.size() == 2).singleElement()
			.satisfies(polygon -> assertThat(polygon.getLast()).extracting(point -> point[0]).containsOnly(8.4, 8.6));
	}

	@Test
	void closesSmallGapsBetweenRegions() {
		List<List<List<double[]>>> polygons = CoveredArea.merge(List.of(rectangle(8, 49, 9, 50), rectangle(9.01, 49, 10, 50),
			rectangle(8, 48, 10, 49.1), rectangle(8, 49.9, 10, 51)));

		assertThat(polygons).singleElement().satisfies(polygon -> assertThat(polygon).hasSize(1));
	}

	/** Real outlines have many points and cross each other at tiny angles. */
	@Test
	void mergesRealNeighbours() throws IOException {
		List<Outline> outlines = new ArrayList<>();
		for (String region : List.of("alsace", "lorraine", "franche-comte")) {
			outlines.add(Outline.parse(new ClassPathResource("regions/" + region + ".poly").getContentAsString(StandardCharsets.UTF_8)));
		}

		assertThat(CoveredArea.merge(outlines)).singleElement().satisfies(polygon -> assertThat(polygon).hasSize(1));
	}

	@Test
	void isEmptyWithoutRegions() {
		assertThat(CoveredArea.merge(List.of())).isEmpty();
	}
}
