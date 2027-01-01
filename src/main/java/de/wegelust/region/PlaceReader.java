package de.wegelust.region;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.poi.PlaceTags;
import de.wegelust.poi.PoiProvider.Place;
import de.wegelust.poi.PoiType;
import de.wegelust.trail.TrailTags;
import de.wegelust.trail.TrailWay;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Reads places and trails from the features that osmium has exported. */
final class PlaceReader {

	private final JsonMapper mapper;

	PlaceReader(JsonMapper mapper) {
		this.mapper = mapper;
	}

	/** One for each category the feature belongs to, so usually one or none. */
	Stream<Place> read(String feature) {
		return places(mapper.readTree(feature));
	}

	/** Empty if the feature is no trail that may be ridden. */
	Optional<TrailWay> readTrail(String feature) {
		// most features are none, so it is not worth parsing them again
		return feature.contains("\"mtb:scale\"") ? Optional.ofNullable(trail(mapper.readTree(feature))) : Optional.empty();
	}

	private static @Nullable TrailWay trail(JsonNode node) {
		Map<String, String> tags = properties(node);
		if (!"way".equals(tags.get("@type")) || !"LineString".equals(node.path("geometry").path("type").asString(""))) {
			return null;
		}
		List<Coordinate> line = node.path("geometry").path("coordinates").valueStream()
			.map(point -> new Coordinate(point.path(0).asDouble(), point.path(1).asDouble())).toList();
		return TrailTags.read(Long.parseLong(tags.get("@id")), tags, line);
	}

	private static Map<String, String> properties(JsonNode node) {
		return node.path("properties").propertyStream()
			.collect(Collectors.toMap(Map.Entry::getKey, property -> property.getValue().asString("")));
	}

	private static Stream<Place> places(JsonNode node) {
		PlaceTags tags = new PlaceTags(properties(node));
		return Stream.of(PoiType.Category.SUPPLY, PoiType.Category.LODGING).map(tags::type)
			.mapMulti((@Nullable PoiType type, java.util.function.Consumer<Place> places) -> {
				if (type != null) {
					places.accept(place(type, tags, node));
				}
			});
	}

	private static Place place(PoiType type, PlaceTags tags, JsonNode feature) {
		Bounds bounds = new Bounds();
		bounds.add(feature.path("geometry").path("coordinates"));
		Coordinate min = new Coordinate(bounds.west, bounds.south);
		Coordinate max = new Coordinate(bounds.east, bounds.north);
		return new Place(tags.tags().get("@type") + "/" + tags.tags().get("@id"), type, tags.name(), tags.openingHours(),
			tags.website(), tags.bikeFriendly(), tags.tents(),
			new Coordinate((min.lon() + max.lon()) / 2, (min.lat() + max.lat()) / 2), Geo.distance(min, max) / 2);
	}

	private static final class Bounds {

		private double west = Double.POSITIVE_INFINITY;
		private double east = Double.NEGATIVE_INFINITY;
		private double south = Double.POSITIVE_INFINITY;
		private double north = Double.NEGATIVE_INFINITY;

		/** A point, or a list of whatever has points, depending on the kind of geometry. */
		private void add(JsonNode coordinates) {
			if (coordinates.path(0).isNumber()) {
				west = Math.min(west, coordinates.get(0).asDouble());
				east = Math.max(east, coordinates.get(0).asDouble());
				south = Math.min(south, coordinates.get(1).asDouble());
				north = Math.max(north, coordinates.get(1).asDouble());
			} else {
				coordinates.forEach(this::add);
			}
		}
	}
}
