package de.wegelust.region;

import de.wegelust.WegelustProperties;
import de.wegelust.region.RegionRepository.Outlined;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SearchRegionsTest {

	private final RegionRepository regions = mock(RegionRepository.class);
	private final JsonMapper mapper = JsonMapper.builder().build();
	@TempDir
	private Path directory;
	private SearchRegions search;

	@BeforeEach
	void setUp() {
		WegelustProperties properties = mock(WegelustProperties.class);
		when(properties.geocoding()).thenReturn(new WegelustProperties.Geocoding(URI.create("http://localhost:9"), directory));
		search = new SearchRegions(regions, mapper, properties);
	}

	private static Outlined region(String id, String name, double west, double east) {
		return new Outlined(id, name, "%s\n1\n%s 49\n%s 49\n%s 50\n%s 50\nEND\nEND\n".formatted(id, west, east, east, west));
	}

	/** As the script does it, each version has its own directory. */
	private void build(String version, Outlined... searched) throws IOException {
		Path data = Files.createDirectory(directory.resolve(version));
		Files.writeString(data.resolve("regions.json"), mapper.writeValueAsString(searched));
		use(version);
	}

	private void use(String version) throws IOException {
		Files.deleteIfExists(directory.resolve("current"));
		Files.createSymbolicLink(directory.resolve("current"), Path.of(version));
	}

	@Test
	void isEmptyWithoutData() {
		assertThat(search.area()).isEmpty();
	}

	@Test
	void doesNotKnowTheRegionsOfOlderData() throws IOException {
		Files.createDirectory(directory.resolve("old"));
		use("old");

		assertThat(search.area()).contains(new SearchArea(false, List.of(), List.of()));
	}

	@Test
	void doesNotFailWithDamagedData() throws IOException {
		Files.writeString(Files.createDirectory(directory.resolve("damaged")).resolve("regions.json"), "[{");
		use("damaged");

		assertThat(search.area()).contains(new SearchArea(false, List.of(), List.of()));
	}

	@Test
	void tellsWhichRegionsAreMissing() throws IOException {
		when(regions.findOutlined()).thenReturn(List.of(region("dach", "Europe › DACH", 8, 10), region("lorraine", "Europe › Lorraine", 6, 7)));
		build("1", region("dach", "Europe › DACH", 8, 10));

		assertThat(search.area()).contains(new SearchArea(true, List.of("Deutschland", "Österreich", "Schweiz"), List.of("Lothringen")));
	}

	@Test
	void nothingIsMissingWithinLargerRegionsAndWithSlightlyOtherBorders() throws IOException {
		when(regions.findOutlined()).thenReturn(List.of(region("part", "Europe › Part", 8.5, 9), region("whole", "Europe › Whole", 7.999, 10)));
		build("1", region("whole", "Europe › Whole", 8, 10));

		assertThat(search.area()).contains(new SearchArea(true, List.of("Whole"), List.of()));
	}

	@Test
	void noticesNewDataAndNewRegions() throws IOException {
		Outlined a = region("a", "A", 8, 9);
		Outlined b = region("b", "B", 10, 11);
		when(regions.findOutlined()).thenReturn(List.of(a));
		build("1", a);
		assertThat(search.area().orElseThrow().missing()).isEmpty();

		when(regions.findOutlined()).thenReturn(List.of(a, b));
		search.on(new RegionsChanged());
		assertThat(search.area().orElseThrow().missing()).containsExactly("B");

		build("2", a, b);
		assertThat(search.area()).contains(new SearchArea(true, List.of("A", "B"), List.of()));
	}
}
