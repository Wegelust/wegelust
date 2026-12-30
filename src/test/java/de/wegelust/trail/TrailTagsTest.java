package de.wegelust.trail;

import de.wegelust.geo.Coordinate;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TrailTagsTest {

	private static final List<Coordinate> LINE = List.of(new Coordinate(8.4, 49), new Coordinate(8.41, 49));

	@Test
	void readsATrail() {
		assertThat(read(Map.of("mtb:scale", "2+", "bicycle", "designated", "name", "Flow", "oneway", "-1")))
			.isEqualTo(new TrailWay(1, "Flow", 2, true, true, LINE.reversed()));
		assertThat(read(Map.of("mtb:scale", "1", "oneway", "yes", "oneway:bicycle", "no")).oneway()).isFalse();
	}

	@Test
	void ignoresOrdinaryTracksAndWaysWithoutDifficulty() {
		assertThat(read(Map.of("mtb:scale", "0"))).isNotNull();
		assertThat(read(Map.of("mtb:scale", "0", "highway", "track"))).isNull();
		assertThat(read(Map.of("mtb:scale", "1", "highway", "steps"))).isNull();
		assertThat(read(Map.of("mtb:scale", "yes"))).isNull();
		assertThat(read(Map.of())).isNull();
	}

	@Test
	void ignoresForbiddenTrails() {
		assertThat(read(Map.of("mtb:scale", "1", "bicycle", "no"))).isNull();
		assertThat(read(Map.of("mtb:scale", "1", "access", "private"))).isNull();
		assertThat(read(Map.of("mtb:scale", "1", "vehicle", "forestry"))).isNull();
		assertThat(read(Map.of("mtb:scale", "1", "access", "no", "bicycle", "yes"))).isNotNull();
	}

	private static TrailWay read(Map<String, String> tags) {
		Map<String, String> all = new HashMap<>(Map.of("highway", "path"));
		all.putAll(tags);
		return TrailTags.read(1, all, LINE);
	}
}
