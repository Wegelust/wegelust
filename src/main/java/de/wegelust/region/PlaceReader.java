package de.wegelust.region;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.poi.PlaceTags;
import de.wegelust.poi.PoiProvider.Place;
import de.wegelust.poi.PoiType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Reads places from the features that osmium has exported. */
final class PlaceReader {

	private final JsonMapper mapper;

	PlaceReader(JsonMapper mapper) {
		this.mapper = mapper;
	}

	/** Passes one for each category the feature belongs to, so usually one or none. Or the id of what is not in use any longer. */
	void read(String feature, Consumer<Place> places, Consumer<String> closed) {
		JsonNode node = mapper.readTree(feature);
		Map<String, String> properties = node.path("properties").propertyStream()
			.collect(Collectors.toMap(Map.Entry::getKey, property -> property.getValue().asString("")));
		PlaceTags tags = new PlaceTags(properties);
		List<PoiType> types = Stream.of(PoiType.Category.SUPPLY, PoiType.Category.LODGING).map(tags::type).filter(Objects::nonNull).toList();
		types.forEach(type -> places.accept(place(type, tags, node)));
		// a hotel may only have closed its restaurant
		if (types.isEmpty() && tags.isClosed()) {
			closed.accept(id(tags));
		}
	}

	private static String id(PlaceTags tags) {
		return tags.tags().get("@type") + "/" + tags.tags().get("@id");
	}

	private static Place place(PoiType type, PlaceTags tags, JsonNode feature) {
		Bounds bounds = new Bounds();
		bounds.add(feature.path("geometry").path("coordinates"));
		Coordinate min = new Coordinate(bounds.west, bounds.south);
		Coordinate max = new Coordinate(bounds.east, bounds.north);
		return new Place(id(tags), type, tags.name(), tags.openingHours(),
			tags.website(), new Coordinate((min.lon() + max.lon()) / 2, (min.lat() + max.lat()) / 2), Geo.distance(min, max) / 2);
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
