package de.wegelust.weather;

import de.wegelust.departure.Arrivals;
import de.wegelust.departure.RideSection;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.weather.AreaWeather.Layout;
import de.wegelust.weather.Forecast.Weather;
import de.wegelust.weather.RouteWeather.SectionWeather;
import de.wegelust.weather.RouteWeather.Wind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RouteWeatherTest {

	/** The direction of the wind is where it comes from. */
	@ParameterizedTest
	@CsvSource({
		"0, 1, 0, HEAD", "0, 1, 180, TAIL", "0, 1, 90, RIGHT", "0, 1, 270, LEFT",
		"1, 0, 90, HEAD", "1, 0, 270, TAIL", "1, 0, 0, LEFT", "1, 0, 180, RIGHT",
		"-1, 0, 270, HEAD", "-1, 0, 90, TAIL", "-1, 0, 180, LEFT", "-1, 0, 0, RIGHT",
		"0, -1, 180, HEAD", "0, -1, 360, TAIL", "0, -1, 45, TAIL", "0, 1, 320, HEAD",
	})
	void knowsWhereTheWindComesFrom(double east, double north, double direction, Wind expected) {
		SectionWeather weather = RouteWeather.of(section(east * 0.02, north * 0.02), wind(20, direction));

		assertThat(weather.effect()).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource({"2027-01-02T12:00+01:00[Europe/Berlin], 2027-01-08", "2027-06-12T12:00+02:00[Europe/Berlin], 2027-06-18",
		// it is still the day before in UTC, so there is no newer forecast yet
		"2027-06-12T00:30+02:00[Europe/Berlin], 2027-06-17", "2027-01-02T12:00-05:00[America/New_York], 2027-01-07"})
	void theLastDayHasAForecastUntilItsEnd(ZonedDateTime now, LocalDate last) {
		assertThat(RouteWeather.lastDay(now)).isEqualTo(last);
		assertThat(last.plusDays(1).atStartOfDay(now.getZone()).toInstant()).isBeforeOrEqualTo(RouteWeather.endOfForecast(now.toInstant()));
	}

	@Test
	void littleWindDoesNotMatter() {
		assertThat(RouteWeather.of(section(0, 0.02), wind(7.9, 0)).effect()).isEqualTo(Wind.CALM);
		assertThat(RouteWeather.of(section(0, 0.02), wind(8.1, 0)).effect()).isEqualTo(Wind.HEAD);
		assertThat(RouteWeather.of(section(0, 0.02), wind(7.9, 90)).effect()).isEqualTo(Wind.CALM);
		// gusts come from somewhere anyway
		assertThat(RouteWeather.of(section(0, 0.02), wind(7.9, 0)).gustsFrom()).isEqualTo(Wind.HEAD);
		assertThat(RouteWeather.of(section(0, 0.02), wind(7.9, 90)).gustsFrom()).isEqualTo(Wind.RIGHT);
	}

	@ParameterizedTest
	@ValueSource(doubles = {0, 90, 200, 300})
	void inHairpinsItComesFromEverywhere(double direction) {
		List<Coordinate> line = new ArrayList<>();
		for (int i = 0; i <= 12; i++) {
			line.add(new Coordinate(8 + (i % 2) * 0.0015, 49 + i * 0.00002, null));
		}

		assertThat(RouteWeather.of(sections(line).getFirst(), wind(20, direction)).effect()).isEqualTo(Wind.CALM);
	}

	@Test
	void thunderstormsInOneOfBothHoursCount() {
		Instant start = Instant.parse("2027-06-12T00:00:00Z");
		double[] zero = new double[4];
		Forecast forecast = new Forecast(start, start, zero, zero, new double[]{0, 0, 95, 0}, zero, zero, zero, zero);

		assertThat(forecast.at(start.plusSeconds(1800)).orElseThrow().thunderstorm()).isFalse();
		assertThat(forecast.at(start.plusSeconds(5400)).orElseThrow().thunderstorm()).isTrue();
		assertThat(forecast.at(start.plusSeconds(9000)).orElseThrow().thunderstorm()).isTrue();
		assertThat(forecast.at(start.plusSeconds(3 * 3600))).isEmpty();
		assertThat(forecast.at(start.minusSeconds(1))).isEmpty();
	}

	@Test
	void cellsAlsoWorkWestOfGreenwich() {
		assertThat(WeatherCell.of(new Coordinate(-0.01, 49.01, null))).isEqualTo(new WeatherCell(-1, 490));
	}

	@Test
	void theAreaFillsTheMapAroundTheRoute() {
		Layout layout = Layout.around(List.of(new Coordinate(8.45, 49.01, null), new Coordinate(8.52, 49.52, null)));

		WeatherCell first = layout.cells().getFirst();
		WeatherCell last = layout.cells().getLast();
		// more than twice as wide as the route is high, because most screens are wide
		assertThat((last.x() - first.x()) * 7.3).isGreaterThan(2.5 * 57);
		assertThat((last.y() - first.y()) * 11.1).isGreaterThan(1.6 * 57);
		assertThat(layout.cells()).hasSize(layout.columns() * layout.rows()).hasSizeLessThanOrEqualTo(AreaWeather.MAX_CELLS);
	}

	@Test
	void theAreaOfLongRoutesIsCoarser() {
		Layout layout = Layout.around(List.of(new Coordinate(6, 47, null), new Coordinate(13, 54, null)));

		assertThat(layout.cells().size()).isEqualTo(layout.columns() * layout.rows()).isLessThanOrEqualTo(AreaWeather.MAX_CELLS);
		assertThat(layout.cells().getFirst().x()).isLessThan(60);
		assertThat(layout.cells().getLast().x()).isGreaterThan(130);
		assertThat(layout.cells().getLast().y()).isGreaterThan(540);
	}

	@Test
	void routesInTheSameRegionShareTheirCells() {
		Layout one = Layout.around(List.of(new Coordinate(8.45, 49.01, null), new Coordinate(8.52, 49.52, null)));
		Layout other = Layout.around(List.of(new Coordinate(8.65, 49.11, null), new Coordinate(8.72, 49.62, null)));

		assertThat(one.stepX()).isGreaterThan(1);
		assertThat(other.cells().stream().filter(one.cells()::contains).count()).isGreaterThan(other.cells().size() / 2);
	}

	@Test
	void atTheRouteItRainsAsMuchAsTheForecastTells() {
		Layout layout = Layout.around(List.of(new Coordinate(8.45, 49.01, null), new Coordinate(8.52, 49.52, null)));
		WeatherCell middle = layout.cells().get(layout.cells().size() / 2);
		WeatherCell route = new WeatherCell(middle.x() + 1, middle.y());
		RainField field = new RainField(layout, List.of(route), layout.stepX());

		List<Double> rain = field.at(cell -> cell.equals(route) ? 4.0 : 1.0);

		int column = (middle.x() - layout.cells().getFirst().x()) + 1;
		int row = (middle.y() - layout.cells().getFirst().y()) / layout.stepY() * layout.stepX();
		assertThat(rain).hasSize(field.columns() * field.rows());
		assertThat(rain.get(row * field.columns() + column)).isEqualTo(4.0);
		assertThat(rain.getFirst()).isEqualTo(1.0);
		assertThat(field.at(_ -> null)).containsOnlyNulls();
	}

	private static Weather wind(double speed, double direction) {
		return new Weather(0, 0, false, speed, direction, speed, 0);
	}

	private static RideSection section(double east, double north) {
		return sections(List.of(new Coordinate(8, 49, null), new Coordinate(8 + east / 0.656, 49 + north, null))).getFirst();
	}

	private static List<RideSection> sections(List<Coordinate> line) {
		return RideSection.of(line, Arrivals.of(LocalDateTime.parse("2027-06-12T09:00"), ZoneOffset.UTC, 20, Geo.length(line), List.of()));
	}
}
