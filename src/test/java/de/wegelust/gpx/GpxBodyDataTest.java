package de.wegelust.gpx;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class GpxBodyDataTest {

	private static final String FILE = """
		<?xml version="1.0" encoding="ISO-8859-1"?>
		<gpx version="1.1" creator="Gerät" xmlns="http://www.topografix.com/GPX/1/1" xmlns:t="http://www.garmin.com/xmlschemas/TrackPointExtension/v1">
		<trk><name>Straße &amp; Wald</name><extensions><MaxHeartRateBpm><Value>181</Value></MaxHeartRateBpm></extensions><trkseg>
		<trkpt lat="49.0" lon="8.0"><ele>100</ele><time>2026-05-01T10:00:00Z</time><extensions><t:TrackPointExtension><t:hr>142</t:hr><t:cad>85</t:cad><t:atemp>21</t:atemp></t:TrackPointExtension><power>210</power></extensions></trkpt>
		<trkpt lat="49.1" lon="8.1"><extensions><heartrate>143</heartrate><x hr="144" chr="1"/><Calories>145</Calories></extensions></trkpt>
		</trkseg></trk></gpx>""";

	@Test
	void removesNothingButDataAboutTheBody() {
		byte[] file = FILE.getBytes(StandardCharsets.ISO_8859_1);
		byte[] cleaned = GpxBodyData.remove(file);

		assertThat(new String(cleaned, StandardCharsets.UTF_8)).doesNotContain("142", "143", "144", "145", "181")
			.contains("creator=\"Gerät\"", "<t:cad>85</t:cad>", "<t:atemp>21</t:atemp>", "<power>210</power>", "chr=\"1\"", "encoding=\"UTF-8\"");
		assertThat(Gpx.read(new ByteArrayInputStream(cleaned))).isEqualTo(Gpx.read(new ByteArrayInputStream(file)));
		assertThat(GpxBodyData.remove(cleaned)).isSameAs(cleaned);
	}
}
