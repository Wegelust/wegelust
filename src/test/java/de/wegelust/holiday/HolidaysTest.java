package de.wegelust.holiday;

import de.wegelust.geo.Coordinate;
import de.wegelust.geocoding.AdministrativeRegion;
import de.wegelust.geocoding.Geocoder;
import de.wegelust.geocoding.GeocodingException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HolidaysTest {

	private static final Coordinate PLACE = new Coordinate(8.4, 49.0, null);
	private static final LocalDate CORPUS_CHRISTI = LocalDate.of(2027, 5, 27);

	private final Geocoder geocoder = mock(Geocoder.class);
	private final Holidays holidays = new Holidays(geocoder);

	/** With the names that Photon really uses. */
	@ParameterizedTest
	@CsvSource({
		"2027-05-27, DE, Baden-Württemberg, , Karlsruhe, YES",
		"2027-05-27, DE, Niedersachsen, Region Hannover, Hannover, NO",
		"2027-05-27, DE, , , Berlin, NO",
		"2027-03-08, DE, , , Berlin, YES",
		"2027-03-08, DE, , , Hamburg, NO",
		"2027-10-31, DE, , , Hamburg, YES",
		"2027-10-31, DE, Freie Hansestadt Bremen, , Bremen, YES",
		"2027-11-17, DE, Sachsen, , Dresden, YES",
		"2027-11-17, DE, Bayern, , München, NO",
		"2027-08-15, DE, Bayern, , Garmisch-Partenkirchen, POSSIBLE",
		"2027-08-15, DE, Saarland, , Saarbrücken, YES",
		"2027-10-26, AT, , , Wien, YES",
		"2027-10-26, DE, Bayern, , Passau, NO",
		"2027-12-24, AT, Tirol, , Innsbruck, POSSIBLE",
		"2027-08-01, CH, Genf, , Genf, YES",
		"2027-07-14, FR, Groß-Osten, Unterelsass, Straßburg, YES",
		"2027-07-14, DE, Baden-Württemberg, , Kehl, NO",
		"2027-03-26, FR, Groß-Osten, Unterelsass, Straßburg, YES",
		"2027-03-26, FR, Groß-Osten, Oberelsass, Colmar, YES",
		"2027-03-26, FR, Groß-Osten, Meurthe-et-Moselle, Nancy, NO",
		"2027-05-27, DE, Atlantis, , Atlantis, POSSIBLE",
		"2027-06-16, DE, Hessen, , Kassel, NO",
		// other countries work as soon as there are addresses
		"2027-07-21, BE, Wallonien, Lüttich, Lüttich, YES",
		"2027-06-23, LU, , Kanton Luxemburg, Luxemburg, YES",
		"2027-06-02, IT, Südtirol, , Bozen, YES",
		"2027-06-16, IT, Südtirol, , Bozen, NO",
		"2027-06-16, XX, , , , POSSIBLE"})
	void dependOnTheRegion(LocalDate date, String country, String state, String county, String city, PublicHoliday expected) {
		when(geocoder.findRegion(any())).thenReturn(Optional.of(new AdministrativeRegion(country, state, county, city)));

		assertThat(holidays.lookup().at(date, PLACE)).isEqualTo(expected);
	}

	@Test
	void theRegionIsSearchedOnce() {
		when(geocoder.findRegion(any())).thenReturn(Optional.of(new AdministrativeRegion("DE", "Hessen", null, "Kassel")));

		holidays.lookup().at(CORPUS_CHRISTI, PLACE);
		holidays.lookup().at(CORPUS_CHRISTI, PLACE);

		verify(geocoder, times(1)).findRegion(any());
	}

	@Test
	void everyDayMayBeAHolidayWhenTheRegionIsNotKnown() {
		when(geocoder.findRegion(any())).thenThrow(mock(GeocodingException.class));

		assertThat(holidays.lookup().at(CORPUS_CHRISTI, PLACE)).isEqualTo(PublicHoliday.POSSIBLE);
		assertThat(holidays.lookup().at(CORPUS_CHRISTI, new Coordinate(9, 50, null))).isEqualTo(PublicHoliday.POSSIBLE);
		// it does not wait for an answer again and again
		verify(geocoder, times(1)).findRegion(any());
	}

	@Test
	void oneRequestOnlySearchesForSomeRegions() {
		when(geocoder.findRegion(any())).thenReturn(Optional.of(new AdministrativeRegion("DE", "Hessen", null, "Kassel")));
		Holidays.Lookup lookup = holidays.lookup();

		for (int i = 0; i < 100; i++) {
			lookup.at(CORPUS_CHRISTI, new Coordinate(8 + i * 0.1, 50, null));
		}

		verify(geocoder, times(30)).findRegion(any());
		// those that have been found are still known
		assertThat(lookup.at(CORPUS_CHRISTI, new Coordinate(8, 50, null))).isEqualTo(PublicHoliday.YES);
		assertThat(lookup.at(CORPUS_CHRISTI, new Coordinate(17, 50, null))).isEqualTo(PublicHoliday.POSSIBLE);
	}
}
