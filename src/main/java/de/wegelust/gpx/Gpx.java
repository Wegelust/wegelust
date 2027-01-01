package de.wegelust.gpx;

import de.wegelust.geo.Coordinate;
import de.wegelust.track.Track;
import de.wegelust.track.TrackPlace;
import de.wegelust.track.UnreadableFileException;
import org.jspecify.annotations.Nullable;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads and writes GPX 1.1. */
public final class Gpx {

	private static final String NAMESPACE = "http://www.topografix.com/GPX/1/1";
	private static final Pattern KOMOOT_TOUR = Pattern.compile("https?://www\\.komoot\\.(?:de|com)/(?:[a-z-]+/)?tour/(\\d{1,20})(?:[/?#].*)?");

	private Gpx() {
	}

	/** Reads all places, and all tracks and routes that have at least two points. The segments of a track are joined. */
	public static GpxFile read(InputStream input) {
		try {
			XMLStreamReader reader = inputFactory().createXMLStreamReader(input);
			List<Track> tracks = new ArrayList<>();
			List<TrackPlace> places = new ArrayList<>();
			String komootId = null;
			while (reader.hasNext()) {
				if (reader.next() == XMLStreamConstants.START_ELEMENT) {
					switch (reader.getLocalName()) {
						case "trk" -> addIfUsable(tracks, readTrack(reader, "trk", "trkpt"));
						case "rte" -> addIfUsable(tracks, readTrack(reader, "rte", "rtept"));
						case "wpt" -> places.add(readPlace(reader));
						// those of tracks and places have been read with them, so this one belongs to the whole file
						case "link" -> {
							Matcher tour = KOMOOT_TOUR.matcher(Objects.requireNonNullElse(reader.getAttributeValue(null, "href"), ""));
							if (tour.matches()) {
								komootId = tour.group(1);
							}
						}
						default -> {
						}
					}
				}
			}
			// at Komoot other people have written them
			return new GpxFile(tracks, komootId == null ? places : List.of(), komootId);
		} catch (XMLStreamException | IllegalArgumentException e) {
			throw new UnreadableFileException("Not a readable GPX file", e);
		}
	}

	/** Uploaded files must not be able to load other files or URLs. */
	static XMLInputFactory inputFactory() {
		XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
		factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
		factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
		return factory;
	}

	private static void addIfUsable(List<Track> tracks, Track track) {
		if (track.coordinates().size() > 1) {
			tracks.add(track);
		}
	}

	private static Track readTrack(XMLStreamReader reader, String trackElement, String pointElement)
		throws XMLStreamException {

		String name = null;
		List<Coordinate> coordinates = new ArrayList<>();
		List<@Nullable Instant> times = new ArrayList<>();

		double lon = 0;
		double lat = 0;
		Double elevation = null;
		Instant time = null;
		boolean inPoint = false;

		while (reader.hasNext()) {
			int event = reader.next();
			if (event == XMLStreamConstants.START_ELEMENT) {
				String element = reader.getLocalName();
				if (element.equals(pointElement)) {
					inPoint = true;
					elevation = null;
					time = null;
					lon = coordinateAttribute(reader, "lon");
					lat = coordinateAttribute(reader, "lat");
				} else if (element.equals("extensions")) {
					skip(reader);
				} else if (inPoint && element.equals("ele")) {
					elevation = parseElevation(reader.getElementText());
				} else if (inPoint && element.equals("time")) {
					time = parseTime(reader.getElementText());
				} else if (!inPoint && element.equals("name") && name == null) {
					name = reader.getElementText().strip();
				}
			} else if (event == XMLStreamConstants.END_ELEMENT) {
				if (reader.getLocalName().equals(pointElement)) {
					inPoint = false;
					if (!Coordinate.isValid(lon, lat)) {
						throw new IllegalArgumentException("Coordinate out of range");
					}
					coordinates.add(new Coordinate(lon, lat, elevation));
					times.add(time);
				} else if (reader.getLocalName().equals(trackElement)) {
					break;
				}
			}
		}
		return new Track(name, coordinates, times);
	}

	private static TrackPlace readPlace(XMLStreamReader reader) throws XMLStreamException {
		double lon = coordinateAttribute(reader, "lon");
		double lat = coordinateAttribute(reader, "lat");
		if (!Coordinate.isValid(lon, lat)) {
			throw new IllegalArgumentException("Coordinate out of range");
		}
		String name = null;
		String description = null;
		String symbol = null;
		String website = null;
		while (reader.hasNext()) {
			int event = reader.next();
			if (event == XMLStreamConstants.START_ELEMENT) {
				switch (reader.getLocalName()) {
					case "name" -> name = reader.getElementText().strip();
					case "desc" -> description = reader.getElementText().strip();
					case "sym" -> symbol = reader.getElementText().strip();
					case "link" -> {
						website = reader.getAttributeValue(null, "href");
						skip(reader);
					}
					default -> skip(reader);
				}
			} else if (event == XMLStreamConstants.END_ELEMENT) {
				// everything inside has been read completely, so this is the end of the place
				break;
			}
		}
		return new TrackPlace(name, description, symbol, website, new Coordinate(lon, lat));
	}

	private static double coordinateAttribute(XMLStreamReader reader, String attribute) {
		String value = reader.getAttributeValue(null, attribute);
		if (value == null) {
			throw new IllegalArgumentException("Missing attribute " + attribute);
		}
		return Double.parseDouble(value);
	}

	private static void skip(XMLStreamReader reader) throws XMLStreamException {
		int depth = 1;
		while (depth > 0) {
			int event = reader.next();
			if (event == XMLStreamConstants.START_ELEMENT) {
				depth++;
			} else if (event == XMLStreamConstants.END_ELEMENT) {
				depth--;
			}
		}
	}

	private static @Nullable Double parseElevation(String text) {
		try {
			double value = Double.parseDouble(text.strip());
			return Double.isFinite(value) ? value : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static @Nullable Instant parseTime(String text) {
		try {
			return OffsetDateTime.parse(text.strip()).toInstant();
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	/**
	 * Writes a track, which Garmin devices follow exactly instead of calculating their own route.
	 * The places are not part of it.
	 */
	public static byte[] write(String name, List<Coordinate> coordinates, List<TrackPlace> places) {
		return write(name, coordinates, List.of(), places);
	}

	/** @param times one for each coordinate, or empty if there are none */
	public static byte[] write(String name, List<Coordinate> coordinates, List<@Nullable Instant> times, List<TrackPlace> places) {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try {
			XMLStreamWriter writer = XMLOutputFactory.newDefaultFactory()
				.createXMLStreamWriter(output, StandardCharsets.UTF_8.name());
			writer.writeStartDocument(StandardCharsets.UTF_8.name(), "1.0");
			writer.writeStartElement("gpx");
			writer.writeDefaultNamespace(NAMESPACE);
			writer.writeAttribute("version", "1.1");
			writer.writeAttribute("creator", "Wegelust");
			// GPX requires them to be before the track
			for (TrackPlace place : places) {
				writePlace(writer, place);
			}
			writer.writeStartElement("trk");
			writeText(writer, "name", name);
			writer.writeStartElement("trkseg");
			for (int i = 0; i < coordinates.size(); i++) {
				Coordinate coordinate = coordinates.get(i);
				writer.writeStartElement("trkpt");
				writer.writeAttribute("lat", Double.toString(coordinate.lat()));
				writer.writeAttribute("lon", Double.toString(coordinate.lon()));
				if (coordinate.elevation() != null) {
					writeText(writer, "ele", coordinate.elevation().toString());
				}
				if (!times.isEmpty() && times.get(i) != null) {
					writeText(writer, "time", times.get(i).toString());
				}
				writer.writeEndElement();
			}
			writer.writeEndElement();
			writer.writeEndElement();
			writer.writeEndElement();
			writer.writeEndDocument();
			writer.close();
			return output.toByteArray();
		} catch (XMLStreamException e) {
			throw new IllegalStateException("Could not write GPX", e);
		}
	}

	/** GPX also defines the order of the elements. */
	private static void writePlace(XMLStreamWriter writer, TrackPlace place) throws XMLStreamException {
		writer.writeStartElement("wpt");
		writer.writeAttribute("lat", Double.toString(place.position().lat()));
		writer.writeAttribute("lon", Double.toString(place.position().lon()));
		if (place.name() != null) {
			writeText(writer, "name", place.name());
		}
		if (place.description() != null) {
			writeText(writer, "desc", place.description());
		}
		if (place.website() != null) {
			writer.writeStartElement("link");
			writer.writeAttribute("href", place.website());
			writer.writeEndElement();
		}
		if (place.symbol() != null) {
			writeText(writer, "sym", place.symbol());
		}
		writer.writeEndElement();
	}

	private static void writeText(XMLStreamWriter writer, String element, String text) throws XMLStreamException {
		writer.writeStartElement(element);
		writer.writeCharacters(text);
		writer.writeEndElement();
	}
}
