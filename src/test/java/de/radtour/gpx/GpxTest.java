package de.radtour.gpx;

import de.radtour.geo.Coordinate;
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
		List<GpxTrack> tracks = read("""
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

		assertThat(tracks).containsExactly(new GpxTrack("Feierabendrunde",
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
		assertThatThrownBy(() -> read("no xml")).isInstanceOf(GpxException.class);
		assertThatThrownBy(() -> read("<gpx><trk><trkseg><trkpt lat='99' lon='8'/></trkseg></trk></gpx>"))
			.isInstanceOf(GpxException.class);
	}

	@Test
	void doesNotLoadExternalEntities() {
		assertThatThrownBy(() -> read("""
			<!DOCTYPE gpx [<!ENTITY secret SYSTEM "file:///etc/hosts">]>
			<gpx><trk><name>&secret;</name><trkseg><trkpt lat="49" lon="8"/><trkpt lat="50" lon="8"/></trkseg></trk></gpx>"""))
			.isInstanceOf(GpxException.class);
	}

	@Test
	void writtenFileCanBeReadAgain() {
		List<Coordinate> line = List.of(new Coordinate(8.1, 49.1, 110.5), new Coordinate(8.2, 49.2));

		byte[] gpx = Gpx.write("Käse & <Brot>", line, List.of());

		assertThat(Gpx.read(new ByteArrayInputStream(gpx))).containsExactly(new GpxTrack("Käse & <Brot>", line, Arrays.asList(null, null)));
	}

	@Test
	void writesPlacesBeforeTheTrack() {
		List<Coordinate> line = List.of(new Coordinate(8.1, 49.1), new Coordinate(8.2, 49.2));

		byte[] gpx = Gpx.write("Runde", line, List.of(
			new GpxPlace("Brot & Butter", "Bäckerei, Mo-Fr 06:00-18:00", "Restaurant", new Coordinate(8.15, 49.15))));

		assertThat(new String(gpx, StandardCharsets.UTF_8)).contains("<wpt lat=\"49.15\" lon=\"8.15\">"
			+ "<name>Brot &amp; Butter</name><desc>Bäckerei, Mo-Fr 06:00-18:00</desc><sym>Restaurant</sym></wpt><trk>");
		assertThat(Gpx.read(new ByteArrayInputStream(gpx))).singleElement()
			.satisfies(track -> assertThat(track.coordinates()).isEqualTo(line));
	}

	private static List<GpxTrack> read(String xml) {
		return Gpx.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
	}
}
