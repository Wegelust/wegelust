package de.wegelust.region;

import de.wegelust.WegelustProperties;
import de.wegelust.region.RegionRepository.Outlined;
import org.jspecify.annotations.Nullable;
import org.locationtech.jts.geom.Geometry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Compares the regions with those for which scripts/build-search-data.sh has built the data of Photon. It lies next to that
 * data, in the format of {@link Outlined}.
 */
@Component
public class SearchRegions {

	private static final Logger LOG = LoggerFactory.getLogger(SearchRegions.class);

	/** Outlines change a little from month to month. */
	private static final double TOLERANCE = 0.01;

	private final RegionRepository regions;
	private final JsonMapper mapper;
	private final Path data;
	private @Nullable Path comparedWith;
	private Optional<SearchArea> area = Optional.empty();

	SearchRegions(RegionRepository regions, JsonMapper mapper, WegelustProperties properties) {
		this.regions = regions;
		this.mapper = mapper;
		this.data = properties.geocoding().directory().resolve("current");
	}

	@EventListener
	synchronized void on(RegionsChanged event) {
		comparedWith = null;
	}

	/** Empty if there is no data. Each page asks for it, so it is only compared again after one of both has changed. */
	public synchronized Optional<SearchArea> area() {
		Path current;
		try {
			// each version has its own directory
			current = data.toRealPath();
		} catch (IOException e) {
			comparedWith = null;
			return Optional.empty();
		}
		if (!current.equals(comparedWith)) {
			area = Optional.of(compare(current.resolve("regions.json")));
			comparedWith = current;
		}
		return area;
	}

	private SearchArea compare(Path file) {
		if (!Files.exists(file)) {
			return new SearchArea(false, List.of(), List.of());
		}
		try {
			List<Outlined> searched = List.of(mapper.readValue(Files.readString(file), Outlined[].class));
			Geometry covered = CoveredArea.union(searched.stream().map(region -> Outline.parse(region.outline())).toList());
			return new SearchArea(true, names(searched.stream()),
				names(regions.findOutlined().stream().filter(region -> !isWithin(covered, region))));
		} catch (IOException | RuntimeException e) {
			LOG.warn("Could not read for which regions the search is", e);
			return new SearchArea(false, List.of(), List.of());
		}
	}

	/** Not by its id, as it may be part of a larger one. */
	private static boolean isWithin(Geometry covered, Outlined region) {
		Geometry geometry = CoveredArea.geometry(Outline.parse(region.outline()));
		return geometry.difference(covered).getArea() <= TOLERANCE * geometry.getArea();
	}

	/** Each country on its own. */
	private static List<String> names(Stream<Outlined> regions) {
		return regions.map(RegionMap::nameOf).flatMap(name -> Arrays.stream(name.split(", "))).distinct().sorted(RegionMap.BY_NAME).toList();
	}
}
