package de.wegelust.habit;

import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import de.wegelust.geocoding.FoundPlace;
import de.wegelust.geocoding.Geocoder;
import de.wegelust.geocoding.GeocodingException;
import de.wegelust.recording.RecordingRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.util.List;

/** Suggests where a tour could start and end before somebody has typed anything. */
@Service
public class FrequentPlaces {

	private final RecordingRepository recordings;
	private final Geocoder geocoder;
	private final ZoneId zone;

	FrequentPlaces(RecordingRepository recordings, Geocoder geocoder, WegelustProperties properties) {
		this.recordings = recordings;
		this.geocoder = geocoder;
		this.zone = properties.timeZone();
	}

	/** @param withHome false for an account that several people use */
	public Suggested find(long userId, boolean withHome) {
		Habits habits = Habits.of(recordings.findEndsOfLastYear(userId), zone, withHome);
		Coordinate home = habits.home();
		try {
			return new Suggested(home == null ? null : home(home, geocoder.findStreet(home).orElse(null)),
				name(habits.starts(), "Oft dein Start"), name(habits.destinations(), "Oft dein Ziel"));
		} catch (GeocodingException e) {
			// only home can be recognized without the name of the street
			return new Suggested(home == null ? null : home(home, null), List.of(), List.of());
		}
	}

	private static FrequentPlace home(Coordinate position, @Nullable FoundPlace street) {
		String label = street == null ? null : street.label();
		return new FrequentPlace("Zuhause", label == null ? "" : label, null, label, position.lon(), position.lat());
	}

	private List<FrequentPlace> name(List<Coordinate> positions, String kind) {
		return positions.stream()
			.flatMap(position -> geocoder.findStreet(position).stream().map(street ->
				new FrequentPlace(street.name(), street.details(), kind, street.label(), position.lon(), position.lat())))
			.toList();
	}

	/** @param home null if it is not known */
	public record Suggested(@Nullable FrequentPlace home, List<FrequentPlace> starts, List<FrequentPlace> destinations) {
	}
}
