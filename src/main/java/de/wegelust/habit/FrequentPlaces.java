package de.wegelust.habit;

import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import de.wegelust.geocoding.Address;
import de.wegelust.geocoding.FoundPlace;
import de.wegelust.geocoding.Geocoder;
import de.wegelust.geocoding.GeocodingException;
import de.wegelust.habit.Home.Source;
import de.wegelust.habit.HomeRepository.HomeChoice;
import de.wegelust.recording.RecordingRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.util.List;

/** Suggests where a tour could start and end before somebody has typed anything. */
@Service
public class FrequentPlaces {

	private final RecordingRepository recordings;
	private final HomeRepository homes;
	private final Geocoder geocoder;
	private final ZoneId zone;

	FrequentPlaces(RecordingRepository recordings, HomeRepository homes, Geocoder geocoder, WegelustProperties properties) {
		this.recordings = recordings;
		this.homes = homes;
		this.geocoder = geocoder;
		this.zone = properties.timeZone();
	}

	/** @param withHome false for an account that several people use */
	public Suggested find(long userId, boolean withHome) {
		Habits habits = habits(userId);
		HomeChoice choice = homes.find(userId);
		Home home = withHome ? home(habits, choice) : new Home(Source.UNKNOWN, null, null, false);
		Coordinate known = !withHome ? null : choice.entered() != null ? choice.entered() : habits.home();
		try {
			return new Suggested(home.place(), home.moved(),
				name(habits.starts(known), "Oft dein Start"), name(habits.destinations(known), "Oft dein Ziel"));
		} catch (GeocodingException e) {
			// only home can be recognized without the name of the street
			return new Suggested(home.place(), home.moved(), List.of(), List.of());
		}
	}

	public Home findHome(long userId) {
		return home(habits(userId), homes.find(userId));
	}

	/** The rides may still start at the previous home, or at one that was recognized wrongly. The user is not asked about that. */
	public void enterHome(long userId, Coordinate position, String address) {
		Coordinate recognized = habits(userId).home();
		homes.enter(userId, position, address, recognized == null || Habits.isSame(recognized, position) ? null : recognized);
	}

	/** From now on it is recognized from the rides again. */
	public void forgetHome(long userId) {
		homes.remove(userId);
	}

	/** The user has not moved to this place and is not asked about it again. */
	public void rejectHome(long userId, Coordinate position) {
		homes.reject(userId, position);
	}

	private Habits habits(long userId) {
		return Habits.of(recordings.findEndsOfLastYear(userId), zone);
	}

	private Home home(Habits habits, HomeChoice choice) {
		Coordinate recognized = habits.home();
		Coordinate entered = choice.entered();
		if (entered != null) {
			boolean moved = recognized != null && !Habits.isSame(recognized, entered)
				&& (choice.rejected() == null || !Habits.isSame(recognized, choice.rejected()));
			return new Home(Source.ENTERED, place(entered, "Zuhause", choice.address()), moved ? moved(recognized) : null, recognized != null);
		}
		return recognized == null ? new Home(Source.UNKNOWN, null, null, false)
			: new Home(Source.RECOGNIZED, place(recognized, "Zuhause", null), null, true);
	}

	/** Without an address nobody could answer whether they have moved there. */
	private @Nullable FrequentPlace moved(Coordinate position) {
		Address address = address(position);
		return address == null ? null : place(position, address.street().name(), null, address);
	}

	private FrequentPlace place(Coordinate position, String name, @Nullable String entered) {
		return place(position, name, entered, address(position));
	}

	private static FrequentPlace place(Coordinate position, String name, @Nullable String entered, @Nullable Address address) {
		String details = entered != null ? entered : address == null ? "" : address.text();
		return new FrequentPlace(name, details, null, address == null ? null : address.street().label(), position.lon(), position.lat());
	}

	private @Nullable Address address(Coordinate position) {
		try {
			return geocoder.findAddress(position).orElse(null);
		} catch (GeocodingException e) {
			return null;
		}
	}

	private List<FrequentPlace> name(List<Coordinate> positions, String kind) {
		return positions.stream()
			.flatMap(position -> geocoder.findAddress(position).stream().map(address -> {
				FoundPlace street = address.street();
				return new FrequentPlace(street.name(), street.details(), kind, street.label(), position.lon(), position.lat());
			}))
			.toList();
	}

	/**
	 * @param home  null if it is not known
	 * @param moved see {@link Home#moved()}
	 */
	public record Suggested(@Nullable FrequentPlace home, @Nullable FrequentPlace moved, List<FrequentPlace> starts,
							List<FrequentPlace> destinations) {
	}
}
