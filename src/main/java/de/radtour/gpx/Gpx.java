package de.radtour.gpx;

import de.radtour.geo.Coordinate;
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

/** Reads and writes GPX 1.1. */
public final class Gpx {

	private static final String NAMESPACE = "http://www.topografix.com/GPX/1/1";

	private Gpx() {
	}

	/** Reads all tracks and routes that have at least two points. The segments of a track are joined. */
	public static List<GpxTrack> read(InputStream input) {
		XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
		// uploaded files must not be able to load other files or URLs
		factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
		factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
		try {
			XMLStreamReader reader = factory.createXMLStreamReader(input);
			List<GpxTrack> tracks = new ArrayList<>();
			while (reader.hasNext()) {
				if (reader.next() == XMLStreamConstants.START_ELEMENT) {
					switch (reader.getLocalName()) {
						case "trk" -> addIfUsable(tracks, readTrack(reader, "trk", "trkpt"));
						case "rte" -> addIfUsable(tracks, readTrack(reader, "rte", "rtept"));
						default -> {
						}
					}
				}
			}
			return tracks;
		} catch (XMLStreamException | IllegalArgumentException e) {
			throw new GpxException("Not a readable GPX file", e);
		}
	}

	private static void addIfUsable(List<GpxTrack> tracks, GpxTrack track) {
		if (track.coordinates().size() > 1) {
			tracks.add(track);
		}
	}

	private static GpxTrack readTrack(XMLStreamReader reader, String trackElement, String pointElement)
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
		return new GpxTrack(name, coordinates, times);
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
	public static byte[] write(String name, List<Coordinate> coordinates, List<GpxPlace> places) {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try {
			XMLStreamWriter writer = XMLOutputFactory.newDefaultFactory()
				.createXMLStreamWriter(output, StandardCharsets.UTF_8.name());
			writer.writeStartDocument(StandardCharsets.UTF_8.name(), "1.0");
			writer.writeStartElement("gpx");
			writer.writeDefaultNamespace(NAMESPACE);
			writer.writeAttribute("version", "1.1");
			writer.writeAttribute("creator", "Radtour");
			// GPX requires them to be before the track
			for (GpxPlace place : places) {
				writePlace(writer, place);
			}
			writer.writeStartElement("trk");
			writeText(writer, "name", name);
			writer.writeStartElement("trkseg");
			for (Coordinate coordinate : coordinates) {
				writer.writeStartElement("trkpt");
				writer.writeAttribute("lat", Double.toString(coordinate.lat()));
				writer.writeAttribute("lon", Double.toString(coordinate.lon()));
				if (coordinate.elevation() != null) {
					writeText(writer, "ele", coordinate.elevation().toString());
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
	private static void writePlace(XMLStreamWriter writer, GpxPlace place) throws XMLStreamException {
		writer.writeStartElement("wpt");
		writer.writeAttribute("lat", Double.toString(place.position().lat()));
		writer.writeAttribute("lon", Double.toString(place.position().lon()));
		writeText(writer, "name", place.name());
		if (place.description() != null) {
			writeText(writer, "desc", place.description());
		}
		writeText(writer, "sym", place.symbol());
		writer.writeEndElement();
	}

	private static void writeText(XMLStreamWriter writer, String element, String text) throws XMLStreamException {
		writer.writeStartElement(element);
		writer.writeCharacters(text);
		writer.writeEndElement();
	}
}
