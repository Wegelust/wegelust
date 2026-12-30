package de.wegelust.gpx;

import de.wegelust.geo.Coordinate;
import de.wegelust.track.Track;
import de.wegelust.track.TrackPlace;
import de.wegelust.track.UnreadableFileException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GpxTest {

	@Test
	void readsTrackWithAllSegments() {
		List<Track> tracks = read("""
			<gpx xmlns="http://www.topografix.com/GPX/1/1">
			  <metadata><name>File</name><time>2020-01-01T00:00:00Z</time></metadata>
			  <trk><name>Feierabendrunde</name>
			    <trkseg>
			      <trkpt lat="49.1" lon="8.1"><ele>110.5</ele><time>2026-05-01T17:00:00Z</time>
			        <extensions><x:ele xmlns:x="x">1</x:ele></extensions></trkpt>
			    </trkseg>
			    <trkseg><trkpt lat="49.2" lon="8.2"/></trkseg>
			  </trk>
			</gpx>""");

		assertThat(tracks).containsExactly(new Track("Feierabendrunde",
			List.of(new Coordinate(8.1, 49.1, 110.5), new Coordinate(8.2, 49.2)),
			Arrays.asList(Instant.parse("2026-05-01T17:00:00Z"), null)));
		assertThat(tracks.getFirst().startedAt()).isEqualTo("2026-05-01T17:00:00Z");
	}

	@Test
	void readsRoute() {
		assertThat(read("<gpx><rte><rtept lat='49' lon='8'/><rtept lat='50' lon='8'/></rte></gpx>"))
			.singleElement().satisfies(track -> assertThat(track.coordinates()).hasSize(2));
	}

	@Test
	void ignoresTracksWithoutLine() {
		assertThat(read("<gpx><trk><trkseg><trkpt lat='49' lon='8'/></trkseg></trk></gpx>")).isEmpty();
	}

	@Test
	void rejectsBrokenFiles() {
		assertThatThrownBy(() -> read("no xml")).isInstanceOf(UnreadableFileException.class);
		assertThatThrownBy(() -> read("<gpx><trk><trkseg><trkpt lat='99' lon='8'/></trkseg></trk></gpx>"))
			.isInstanceOf(UnreadableFileException.class);
	}

	@Test
	void doesNotLoadExternalEntities() {
		assertThatThrownBy(() -> read("""
			<!DOCTYPE gpx [<!ENTITY secret SYSTEM "file:///etc/hosts">]>
			<gpx><trk><name>&secret;</name><trkseg><trkpt lat="49" lon="8"/><trkpt lat="50" lon="8"/></trkseg></trk></gpx>"""))
			.isInstanceOf(UnreadableFileException.class);
	}

	@Test
	void writtenFileCanBeReadAgain() {
		List<Coordinate> line = List.of(new Coordinate(8.1, 49.1, 110.5), new Coordinate(8.2, 49.2));

		byte[] gpx = Gpx.write("Käse & <Brot>", line, List.of());

		assertThat(Gpx.read(new ByteArrayInputStream(gpx)).tracks()).containsExactly(new Track("Käse & <Brot>", line, Arrays.asList(null, null)));
	}

	@Test
	void writesPlacesBeforeTheTrack() {
		List<Coordinate> line = List.of(new Coordinate(8.1, 49.1), new Coordinate(8.2, 49.2));

		byte[] gpx = Gpx.write("Runde", line, List.of(
			new TrackPlace("Brot & Butter", "Bäckerei, Mo-Fr 06:00-18:00", "Restaurant", "https://brot.example", new Coordinate(8.15, 49.15))));

		assertThat(new String(gpx, StandardCharsets.UTF_8)).contains("<wpt lat=\"49.15\" lon=\"8.15\">"
			+ "<name>Brot &amp; Butter</name><desc>Bäckerei, Mo-Fr 06:00-18:00</desc><link href=\"https://brot.example\"></link><sym>Restaurant</sym></wpt><trk>");
		assertThat(Gpx.read(new ByteArrayInputStream(gpx)).tracks()).singleElement()
			.satisfies(track -> assertThat(track.coordinates()).isEqualTo(line));
	}

	@Test
	void readsPlaces() {
		GpxFile file = Gpx.read(new ByteArrayInputStream("""
			<gpx><wpt lat="49.1" lon="8.1"><ele>120</ele><name>Aussicht</name><desc>Schöner Blick</desc>
			<link href="https://blick.example"><text>Aussicht</text></link><sym>Summit</sym>
			<extensions><x><name>nicht dieser</name></x></extensions></wpt><wpt lat="49.2" lon="8.2"/></gpx>"""
			.getBytes(StandardCharsets.UTF_8)));

		assertThat(file.tracks()).isEmpty();
		assertThat(file.places()).containsExactly(
			new TrackPlace("Aussicht", "Schöner Blick", "Summit", "https://blick.example", new Coordinate(8.1, 49.1)),
			new TrackPlace(null, null, null, null, new Coordinate(8.2, 49.2)));
	}

	private static List<Track> read(String xml) {
		return Gpx.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))).tracks();
	}
}
