package de.wegelust.routing;

import de.wegelust.WegelustProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;

/** The segments of BRouter. It does not tell how old they are, but the files keep the date they have at brouter.de. */
@Component
public class RoutingData {

	private static final Logger LOG = LoggerFactory.getLogger(RoutingData.class);

	private final Path directory;

	RoutingData(WegelustProperties properties) {
		this.directory = properties.brouter().segmentsDirectory();
	}

	/** Empty if there are no segments, or if they cannot be read. */
	public Optional<Period> period() {
		if (!Files.isDirectory(directory)) {
			return Optional.empty();
		}
		Instant oldest = null;
		Instant newest = null;
		try (DirectoryStream<Path> segments = Files.newDirectoryStream(directory, "*.rd5")) {
			for (Path segment : segments) {
				Instant time = Files.getLastModifiedTime(segment).toInstant();
				oldest = oldest == null || time.isBefore(oldest) ? time : oldest;
				newest = newest == null || time.isAfter(newest) ? time : newest;
			}
		} catch (IOException | RuntimeException e) {
			LOG.warn("Could not read the dates of the segments", e);
			return Optional.empty();
		}
		return oldest == null ? Optional.empty() : Optional.of(new Period(oldest, newest));
	}

	/** Segments are updated one by one, so they may differ. */
	public record Period(Instant oldest, Instant newest) {
	}
}
