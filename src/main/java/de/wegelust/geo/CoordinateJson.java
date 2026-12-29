package de.wegelust.geo;

import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;
import java.util.List;

/** Stores polylines as compact GeoJSON coordinate arrays. */
@Component
public class CoordinateJson {

	private final JsonMapper mapper;

	CoordinateJson(JsonMapper mapper) {
		this.mapper = mapper;
	}

	public String write(List<Coordinate> coordinates) {
		return mapper.writeValueAsString(coordinates.stream().map(Coordinate::toArray).toList());
	}

	public List<Coordinate> read(String json) {
		return Arrays.stream(mapper.readValue(json, double[][].class)).map(Coordinate::fromArray).toList();
	}
}
