package de.wegelust.routing;

import de.wegelust.WegelustProperties;
import de.wegelust.routing.RoutingData.Period;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class RoutingDataTest {

	private static final Instant OLDEST = Instant.parse("2026-11-10T02:00:00Z");
	private static final Instant NEWEST = Instant.parse("2026-12-10T02:00:00Z");

	@TempDir
	private Path directory;

	@Test
	void tellsTheDatesOfTheSegments() throws IOException {
		create("E5_N45.rd5", NEWEST);
		create("E5_N50.rd5", OLDEST);
		// a download that is not complete
		create("E10_N45.rd5.part", Instant.parse("2026-12-20T02:00:00Z"));

		assertThat(data(directory).period()).contains(new Period(OLDEST, NEWEST));
	}

	@Test
	void isEmptyWithoutSegments() {
		assertThat(data(directory).period()).isEmpty();
		assertThat(data(directory.resolve("missing")).period()).isEmpty();
	}

	private void create(String name, Instant time) throws IOException {
		Files.setLastModifiedTime(Files.createFile(directory.resolve(name)), FileTime.from(time));
	}

	private static RoutingData data(Path directory) {
		return new RoutingData(new WegelustProperties(null, null, null,
			new WegelustProperties.Brouter(null, directory, 1), null, null, null, null, null, null, null, null, null, null));
	}
}
