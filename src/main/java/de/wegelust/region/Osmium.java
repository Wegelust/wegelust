package de.wegelust.region;

import de.wegelust.WegelustProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Runs the command line tool osmium. All files are in one directory and are passed by their names, because the tool may
 * run in a container that has another path to it.
 */
@Component
class Osmium {

	private static final Logger LOG = LoggerFactory.getLogger(Osmium.class);

	/** Everything {@link de.wegelust.poi.PlaceTags} may recognize as a place, or as a former one. */
	private static final List<String> FILTERS = List.of(
		"nwr/shop=supermarket,convenience,bakery",
		"nwr/amenity=fuel,grave_yard,drinking_water,restaurant,cafe,biergarten,pub,fast_food",
		"nwr/landuse=cemetery",
		"nwr/tourism=alpine_hut,hotel,motel,guest_house,hostel,camp_site",
		"nwr/drinking_water=yes",
		"nwr/disused:shop", "nwr/disused:amenity", "nwr/disused:tourism",
		"nwr/abandoned:shop", "nwr/abandoned:amenity", "nwr/abandoned:tourism");

	private final List<String> command;
	private final List<String> cleanup;

	Osmium(WegelustProperties properties) {
		this.command = properties.places().osmium();
		this.cleanup = properties.places().osmiumCleanup();
	}

	/** Keeps only what may be a place, and the points of its outline. */
	void filter(Path directory, String extract, String places, BooleanSupplier cancelled) throws IOException {
		List<String> arguments = new ArrayList<>(List.of("tags-filter", "--no-progress", "--overwrite", "-o", places, extract));
		arguments.addAll(FILTERS);
		run(directory, arguments, _ -> {
		}, cancelled);
	}

	/** Passes every place to the consumer, as a feature in GeoJSON with "@type" and "@id" as further properties. */
	void export(Path directory, String places, Consumer<String> features, BooleanSupplier cancelled) throws IOException {
		run(directory, List.of("export", "--no-progress", "-f", "geojsonseq", "-x", "print_record_separator=false",
			"-a", "type,id", places), features, cancelled);
	}

	/** When the data was current, empty if the file does not tell. */
	String timestamp(Path directory, String extract) throws IOException {
		StringBuilder output = new StringBuilder();
		run(directory, List.of("fileinfo", "-g", "header.option.osmosis_replication_timestamp", extract), output::append, () -> false);
		return output.toString().strip();
	}

	/** Ends what is left of a previous call. In a container osmium continues after the command that started it has ended. */
	private void cleanUp() {
		if (cleanup.isEmpty()) {
			return;
		}
		try {
			new ProcessBuilder(cleanup).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
				.waitFor(20, TimeUnit.SECONDS);
		} catch (IOException e) {
			LOG.warn("Could not clean up after osmium", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private void run(Path directory, List<String> arguments, Consumer<String> lines, BooleanSupplier cancelled) throws IOException {
		Path log = directory.resolve("osmium.log");
		List<String> all = new ArrayList<>(command);
		all.addAll(arguments);
		cleanUp();
		Process process;
		try {
			process = new ProcessBuilder(all).directory(directory.toFile()).redirectError(log.toFile()).start();
		} catch (IOException e) {
			throw new RegionException("Das Programm „osmium“ fehlt auf dem Server.", e);
		}
		// ends the output, for which this thread waits
		Thread watcher = Thread.ofVirtual().name("osmium-watcher").start(() -> {
			try {
				while (!process.waitFor(500, TimeUnit.MILLISECONDS)) {
					if (cancelled.getAsBoolean()) {
						process.destroy();
						cleanUp();
						return;
					}
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
			String line;
			while ((line = reader.readLine()) != null) {
				lines.accept(line);
			}
			int status = process.waitFor();
			if (status != 0 && !cancelled.getAsBoolean()) {
				String output = Files.readString(log, StandardCharsets.UTF_8).strip();
				throw new IOException("osmium ended with status " + status + ": "
					+ output.substring(Math.max(0, output.length() - 500)));
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted", e);
		} finally {
			process.destroy();
			watcher.interrupt();
		}
	}
}
