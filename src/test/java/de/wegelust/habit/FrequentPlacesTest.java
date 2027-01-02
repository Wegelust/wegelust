package de.wegelust.habit;

import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import de.wegelust.geocoding.Address;
import de.wegelust.geocoding.FoundPlace;
import de.wegelust.geocoding.Geocoder;
import de.wegelust.habit.HomeRepository.HomeChoice;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.recording.RideEnds;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Somebody has entered their home and then rides from another place. */
class FrequentPlacesTest {

	private static final Coordinate OLD = new Coordinate(8.40, 49.00);
	private static final Coordinate NEW = new Coordinate(8.45, 49.00);

	private final RecordingRepository recordings = mock(RecordingRepository.class);
	private final HomeRepository homes = mock(HomeRepository.class);
	private final Geocoder geocoder = mock(Geocoder.class);
	private final FrequentPlaces places = new FrequentPlaces(recordings, homes, geocoder,
		new WegelustProperties(null, ZoneOffset.UTC, null, null, null, null, null, null, null, null, null, null, null, null));

	@BeforeEach
	void ridesFromTheNewHome() {
		Instant first = Instant.parse("2026-05-01T10:00:00Z");
		when(recordings.findEndsOfLastYear(1)).thenReturn(IntStream.range(0, 20)
			.mapToObj(day -> new RideEnds(first.plus(day, ChronoUnit.DAYS), NEW, NEW)).toList());
		when(geocoder.findAddress(any())).thenReturn(Optional.of(
			new Address("Neue Straße 3, Karlsruhe", new FoundPlace("Neue Straße", "Karlsruhe", "Straße", "Neue Straße, Karlsruhe", 8.45, 49))));
	}

	@Test
	void asksWhetherSomebodyHasMoved() {
		when(homes.find(1)).thenReturn(new HomeChoice(OLD, "Alte Straße 1", null));

		FrequentPlaces.Suggested suggested = places.find(1, true);

		assertThat(suggested.home()).extracting(FrequentPlace::name, FrequentPlace::details, FrequentPlace::lon)
			.containsExactly("Zuhause", "Alte Straße 1", 8.40);
		assertThat(suggested.moved()).isEqualTo(
			new FrequentPlace("Neue Straße", "Neue Straße 3, Karlsruhe", null, "Neue Straße, Karlsruhe", 8.45, 49));
		assertThat(suggested.starts()).extracting(FrequentPlace::name).containsExactly("Neue Straße");
	}

	@Test
	void doesNotAskAgain() {
		when(homes.find(1)).thenReturn(new HomeChoice(OLD, "Alte Straße 1", new Coordinate(8.4501, 49.0001)));

		assertThat(places.findHome(1).moved()).isNull();
	}

	@Test
	void doesNotAskAboutTheHomeThatWasJustReplaced() {
		places.enterHome(1, OLD, "Alte Straße 1");

		verify(homes).enter(1, OLD, "Alte Straße 1", NEW);
	}

	@Test
	void confirmedHomeIsNotRejected() {
		places.enterHome(1, new Coordinate(8.4501, 49.0001), "Neue Straße 3");

		verify(homes).enter(1, new Coordinate(8.4501, 49.0001), "Neue Straße 3", null);
	}

	@Test
	void recognizedHomeMovesWithoutAQuestion() {
		when(homes.find(1)).thenReturn(HomeChoice.NONE);

		assertThat(places.findHome(1)).isEqualTo(new Home(Home.Source.RECOGNIZED,
			new FrequentPlace("Zuhause", "Neue Straße 3, Karlsruhe", null, "Neue Straße, Karlsruhe", 8.45, 49), null, true));
	}

	@Test
	void sharedAccountHasNoHome() {
		when(homes.find(1)).thenReturn(HomeChoice.NONE);

		FrequentPlaces.Suggested suggested = places.find(1, false);

		assertThat(suggested.home()).isNull();
		assertThat(suggested.starts()).hasSize(1);
	}
}
