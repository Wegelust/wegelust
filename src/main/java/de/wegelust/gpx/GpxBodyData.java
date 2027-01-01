package de.wegelust.gpx;

import de.wegelust.track.UnreadableFileException;

import javax.xml.namespace.QName;
import javax.xml.stream.XMLEventFactory;
import javax.xml.stream.XMLEventReader;
import javax.xml.stream.XMLEventWriter;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.events.Attribute;
import javax.xml.stream.events.StartElement;
import javax.xml.stream.events.XMLEvent;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Removes what a GPX file tells about the body of the rider, such as the heart rate or the calories. Each vendor has its own
 * extensions for that, so only the name of the element counts.
 */
public final class GpxBodyData {

	/** Without regard to case, and without _, - and dots. */
	private static final Pattern NAME = Pattern.compile("(avg|average|mean|max|maximum|min|minimum|resting|total|active|current)?"
		+ "(hr|heartrate|pulse|calories|kcal|energy|respirationrate|breathingrate|stress|spo2|smo2|thb|oxygensaturation|coretemp|coretemperature|"
		+ "corebodytemperature|bodytemperature|skintemp|skintemperature|weight|bodyweight|age|gender|sex|vo2|vo2max)"
		+ "(avg|average|max|maximum|min|minimum)?(bpm|inbeatsperminute)?|hrv|heartratevariability|rr|rrintervals?");

	private GpxBodyData() {
	}

	/**
	 * @return the same array if there is nothing to remove
	 * @throws UnreadableFileException if the file is not readable
	 */
	public static byte[] remove(byte[] file) {
		ByteArrayOutputStream output = new ByteArrayOutputStream(file.length);
		XMLEventFactory events = XMLEventFactory.newDefaultFactory();
		boolean found = false;
		try {
			XMLEventReader reader = Gpx.inputFactory().createXMLEventReader(new ByteArrayInputStream(file));
			XMLEventWriter writer = XMLOutputFactory.newDefaultFactory().createXMLEventWriter(output, StandardCharsets.UTF_8.name());
			while (reader.hasNext()) {
				XMLEvent event = reader.nextEvent();
				if (event.isStartDocument()) {
					// the file may have had another encoding
					writer.add(events.createStartDocument(StandardCharsets.UTF_8.name(), "1.0"));
				} else if (event.isStartElement()) {
					StartElement element = event.asStartElement();
					if (isBodyData(element.getName())) {
						found = true;
						skip(reader);
						continue;
					}
					List<Attribute> others = new ArrayList<>();
					boolean complete = true;
					for (Iterator<Attribute> attributes = element.getAttributes(); attributes.hasNext(); ) {
						Attribute attribute = attributes.next();
						if (isBodyData(attribute.getName())) {
							complete = false;
						} else {
							others.add(attribute);
						}
					}
					found |= !complete;
					writer.add(complete ? element : events.createStartElement(element.getName(), others.iterator(), element.getNamespaces()));
				} else if (event.getEventType() != XMLEvent.DTD) {
					writer.add(event);
				}
			}
			writer.close();
		} catch (XMLStreamException | IllegalArgumentException e) {
			throw new UnreadableFileException("Not a readable GPX file", e);
		}
		return found ? output.toByteArray() : file;
	}

	private static boolean isBodyData(QName name) {
		return NAME.matcher(name.getLocalPart().toLowerCase(Locale.ROOT).replaceAll("[_.-]", "")).matches();
	}

	private static void skip(XMLEventReader reader) throws XMLStreamException {
		int depth = 1;
		while (depth > 0) {
			XMLEvent event = reader.nextEvent();
			if (event.isStartElement()) {
				depth++;
			} else if (event.isEndElement()) {
				depth--;
			}
		}
	}
}
