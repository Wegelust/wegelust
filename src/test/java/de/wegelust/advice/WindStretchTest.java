package de.wegelust.advice;

import de.wegelust.advice.Advice.Part;
import de.wegelust.departure.Daylight.Light;
import de.wegelust.departure.RideDay;
import de.wegelust.departure.RideSection;
import de.wegelust.geo.Coordinate;
import de.wegelust.weather.RouteWeather.SectionWeather;
import de.wegelust.weather.RouteWeather.Wind;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class WindStretchTest {

	private static final ZonedDateTime TIME = ZonedDateTime.parse("2027-06-14T10:00:00+02:00");

	@Test
	void sectionsWithTheSameWindBelongTogether() {
		assertThat(WindStretch.of(day(1, 40, km -> km < 25 ? weather(Wind.TAIL, 30 + km / 10.0) : weather(Wind.HEAD, 40)))).containsExactly(
			new WindStretch(1, 0, 25_000, Wind.TAIL, 32.4), new WindStretch(1, 25_000, 40_000, Wind.HEAD, 40));
	}

	@Test
	void shortChangesAreLeftOut() {
		assertThat(WindStretch.of(day(1, 40, km -> weather(km % 5 == 4 ? Wind.LEFT : Wind.HEAD, km == 14 ? 45 : 40))))
			.containsExactly(new WindStretch(1, 0, 40_000, Wind.HEAD, 45));
	}

	@Test
	void aLongStretchDoesNotTakeOverWhereTheWindChangesOften() {
		Wind[] changing = {Wind.RIGHT, Wind.CALM, Wind.RIGHT, Wind.HEAD};

		List<WindStretch> stretches = WindStretch.of(day(1, 160, km -> weather(km < 80 ? Wind.TAIL : changing[km % 4], 30)));

		assertThat(stretches).extracting(WindStretch::wind).containsExactly(Wind.TAIL, Wind.RIGHT);
		assertThat(stretches.getFirst().toMeters()).isBetween(79_000.0, 84_000.0);
	}

	@Test
	void aWindingRouteStillHasOnlyAFew() {
		Wind[] winds = Wind.values();

		List<WindStretch> stretches = WindStretch.of(day(1, 400, km -> weather(winds[(km * 7 + km / 3) % winds.length], 20 + km % 50)));

		assertThat(stretches).hasSizeBetween(1, 8);
		assertThat(stretches.getFirst().fromMeters()).isZero();
		assertThat(stretches.getLast().toMeters()).isEqualTo(400_000);
		for (int i = 1; i < stretches.size(); i++) {
			assertThat(stretches.get(i).fromMeters()).isEqualTo(stretches.get(i - 1).toMeters());
		}
	}

	@Test
	void strongGustsAreTheirOwnStretch() {
		assertThat(WindStretch.of(day(1, 40, km -> weather(Wind.HEAD, km < 20 ? 70 : 30)))).containsExactly(
			new WindStretch(1, 0, 20_000, Wind.HEAD, 70), new WindStretch(1, 20_000, 40_000, Wind.HEAD, 30));
	}

	@Test
	void strongGustsAreNeverLittleWind() {
		SectionWeather weather = new SectionWeather(0, 0, false, 5, 270, 60, 0, Wind.CALM, Wind.LEFT);

		assertThat(WindStretch.of(day(1, 10, _ -> weather))).extracting(WindStretch::wind).containsExactly(Wind.LEFT);
		assertThat(WindStretch.of(day(1, 30, km -> km == 15 ? weather : weather(Wind.CALM, 15))))
			.containsExactly(new WindStretch(1, 0, 15_000, Wind.CALM, 15), new WindStretch(1, 15_000, 30_000, Wind.LEFT, 60));
	}

	@Test
	void stretchesEndWithTheDayAndWhereNothingIsKnown() {
		List<Part> course = new ArrayList<>(day(1, 30, km -> km >= 10 && km < 20 ? null : weather(Wind.TAIL, 30)));
		course.addAll(day(2, 30, _ -> weather(Wind.TAIL, 30)));

		assertThat(WindStretch.of(course)).containsExactly(new WindStretch(1, 0, 10_000, Wind.TAIL, 30),
			new WindStretch(1, 20_000, 30_000, Wind.TAIL, 30), new WindStretch(2, 0, 30_000, Wind.TAIL, 30));
	}

	@Test
	void thereAreNoneWithoutWeather() {
		assertThat(WindStretch.of(day(1, 10, _ -> null))).isEmpty();
	}

	private static List<Part> day(int number, int kilometers, IntFunction<@Nullable SectionWeather> weather) {
		RideDay day = new RideDay(number, 0, kilometers * 1000);
		return IntStream.range(0, kilometers).mapToObj(km -> new Part(
			new RideSection(day, km * 1000, (km + 1) * 1000, TIME, TIME, new Coordinate(8, 49, null), 1, 0), Light.DAY, weather.apply(km))).toList();
	}

	private static SectionWeather weather(Wind effect, double gusts) {
		return new SectionWeather(0, 0, false, 20, 270, gusts, 0, effect, effect == Wind.CALM ? Wind.LEFT : effect);
	}
}
