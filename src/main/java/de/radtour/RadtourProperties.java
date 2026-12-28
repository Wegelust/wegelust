package de.radtour;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;

@ConfigurationProperties("radtour")
public record RadtourProperties(Map map, Brouter brouter, Overpass overpass) {

	public record Map(URI styleUrl, double longitude, double latitude, double zoom) {
	}

	public record Brouter(URI url) {
	}

	public record Overpass(URI url, double privacyTrimMeters) {
	}
}
