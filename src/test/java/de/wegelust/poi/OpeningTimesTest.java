package de.wegelust.poi;

import de.wegelust.poi.OpeningTimes.Line;
import de.wegelust.poi.OpeningTimes.Period;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OpeningTimesTest {

	/** In the middle of a week. */
	private static final LocalDate TODAY = LocalDate.parse("2027-06-16");

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
		"24/7 | rund um die Uhr",
		"closed | geschlossen",
		"Mo-Su 05:00-00:00 | 5–24 Uhr",
		"Mo-Sa 07:00-20:00 | 7–20 Uhr, sonntags zu",
		"Mo-Sa 07:30-20:00; Su,PH off | 7:30–20 Uhr, sonntags zu",
		"Tu-Sa 10:00-18:00 | 10–18 Uhr, montags und sonntags zu",
		"Th-Su 18:00-02:00 | 18–2 Uhr, montags bis mittwochs zu",
		"Mo-Fr 06:00-18:00; Sa 06:00-13:00; Su 08:00-11:00 | 6–18 Uhr, samstags bis 13 Uhr, sonntags 8–11 Uhr",
		"Mo-Fr 06:00-22:00; Sa 07:00-22:00; Su 08:00-22:00 | meist 6–22 Uhr, sonntags ab 8 Uhr",
		"Mo-Fr 08:00-12:00,14:00-18:00; Sa 08:00-12:00 | 8–12 und 14–18 Uhr, sonntags zu, samstags bis 12 Uhr",
		// a short break is none
		"Mo-Su 08:00-12:00,12:30-18:00 | 8–18 Uhr",
		// closed days come first, the third exception is left out
		"Mo-Th 08:00-18:00; Fr 08:00-12:00; Sa 10:00-14:00 | meist 8–18 Uhr, sonntags zu, freitags bis 12 Uhr",
		"Mo,Tu 09:00-14:00; We 09:00-20:00; Th-Sa 09:00-22:00 | wechselnde Zeiten, sonntags zu",
		"Fr 14:00-18:00; Sa,Su 12:00-18:00 | nur freitags bis sonntags",
		"Sa 08:00-12:00 | nur samstags 8–12 Uhr",
	})
	void tellsWhatIsUsualAndWhatDiffers(String text, String summary) {
		assertThat(OpeningTimes.of(text, PoiType.CAFE, TODAY)).map(OpeningTimes::summary).contains(summary);
	}

	private static final String LE_BON = "Feb: Mo-Sa 10:00-19:00; Feb: Su,PH 12:00-19:00; Mar: Mo-Sa 10:00-20:00; Mar: Su,PH 12:00-20:00; "
		+ "Apr-Sep: Mo-Sa 10:00-22:00; Apr-Sep: Su,PH 12:00-22:00; Oct: Mo-Sa 10:00-20:00; Oct: Su,PH 12:00-20:00; Nov-Jan off";

	/** In January and in June. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
		LE_BON + " | Nov–Jan zu, sonst meist 10–22 Uhr | 10–22 Uhr, sonntags ab 12 Uhr, Nov–Jan zu",
		"Nov-Jan off | Nov–Jan zu, sonst Uhrzeiten unbekannt | Nov–Jan zu, sonst Uhrzeiten unbekannt",
		"Apr-Oct Tu-Su 10:00-18:00 | Nov–März zu, sonst 10–18 Uhr, montags zu | 10–18 Uhr, montags zu, Nov–März zu",
		"Mar 15-Oct 31: Mo-Su 10:00-18:00 | 1. Nov–14. März zu, sonst 10–18 Uhr | 10–18 Uhr, 1. Nov–14. März zu",
		"Jun-Aug | nur Juni–Aug, Uhrzeiten unbekannt | nur Juni–Aug, Uhrzeiten unbekannt",
		"Jun-Aug Sa,Su 10:00-18:00 | nur Juni–Aug, samstags und sonntags 10–18 Uhr | nur Juni–Aug, samstags und sonntags 10–18 Uhr",
		// open all year
		"Oct-Mar: Mo-Su 11:00-18:00; Apr-Sep: Mo-Su 11:00-21:00 | 11–18 Uhr, im Sommer bis 21 Uhr | 11–21 Uhr, im Winter bis 18 Uhr",
		"Oct-Mar: Mo-Su 08:00-20:00; Apr-Sep: Mo-Su 08:00-21:00 | meist 8–20 Uhr | meist 8–21 Uhr",
		"Jan-Dec: Mo-Sa 12:00-20:30; May-Sep: Su 12:00-18:00 | 12–20:30 Uhr, sonntags nur Mai–Sep | 12–20:30 Uhr, sonntags bis 18 Uhr, Okt–Apr sonntags zu",
		// some days are no season
		"Mo-Su 08:00-18:00; Dec 24-26 off | 8–18 Uhr | 8–18 Uhr",
		"Mo-Su 08:00-18:00; easter off | 8–18 Uhr | 8–18 Uhr",
	})
	void tellsTheSeasonLikeAClosedDay(String text, String january, String june) {
		assertThat(OpeningTimes.of(text, PoiType.CAFE, LocalDate.parse("2027-01-29"))).map(OpeningTimes::summary).contains(january);
		assertThat(OpeningTimes.of(text, PoiType.CAFE, TODAY)).map(OpeningTimes::summary).contains(june);
	}

	@Test
	void nobodyExpectsTimesOfAFountain() {
		assertThat(OpeningTimes.of("Nov-Mar closed", PoiType.DRINKING_WATER, TODAY)).map(OpeningTimes::summary).contains("Nov–März zu");
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "nach Vereinbarung", "Mo-Fr 17:00+", "We[1] 08:00-18:00", "Mo-Sa 08:00-18:00; Su sunrise-sunset", "PH off",
		"11:00-19:00+ open; Oct 29-Mar 01 closed"})
	void isEmptyWhenADayIsNotClear(String text) {
		assertThat(OpeningTimes.of(text, PoiType.CAFE, TODAY)).isEmpty();
	}

	@Test
	void listsDaysInARowTogether() {
		OpeningTimes times = OpeningTimes.of("Mo-Tu,Th-Sa 08:00-18:00; PH off", PoiType.CAFE, TODAY).orElseThrow();

		assertThat(times.periods()).containsExactly(new Period(null, List.of(new Line("Mo–Di", "8–18 Uhr"), new Line("Mi", "geschlossen"),
			new Line("Do–Sa", "8–18 Uhr"), new Line("So, Feiertage", "geschlossen"))));
		assertThat(times.complete()).isTrue();
		assertThat(OpeningTimes.of("Mo-Su,PH 08:00-18:00", PoiType.CAFE, TODAY).orElseThrow().periods().getFirst().lines())
			.containsExactly(new Line("Täglich, Feiertage", "8–18 Uhr"));
	}

	@Test
	void listsEachSeasonAndClosedOnesLast() {
		OpeningTimes times = OpeningTimes.of(LE_BON, PoiType.ICE_CREAM, TODAY).orElseThrow();

		assertThat(times.periods()).extracting(Period::title).containsExactly("Feb", "März", "Apr–Sep", "Okt", null);
		assertThat(times.periods().get(2).lines()).containsExactly(new Line("Mo–Sa", "10–22 Uhr"), new Line("So, Feiertage", "12–22 Uhr"));
		assertThat(times.periods().getLast().lines()).containsExactly(new Line("Nov–Jan", "geschlossen"));
		assertThat(times.complete()).isTrue();
		assertThat(OpeningTimes.of("Nov-Jan off", PoiType.ICE_CREAM, TODAY).orElseThrow().periods()).flatExtracting(Period::lines)
			.containsExactly(new Line("Feb–Okt", "Uhrzeiten unbekannt"), new Line("Nov–Jan", "geschlossen"));
	}

	@Test
	void shortBreaksAreOnlyInTheList() {
		OpeningTimes times = OpeningTimes.of("Mo-Su 08:00-18:00; Dec 24-26 off; easter off", PoiType.CAFE, TODAY).orElseThrow();

		assertThat(times.periods()).containsExactly(new Period(null, List.of(new Line("Täglich", "8–18 Uhr"))),
			new Period(null, List.of(new Line("24.–26. Dez", "geschlossen"))));
		// Easter is missing
		assertThat(times.complete()).isFalse();
	}
}
