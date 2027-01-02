package de.wegelust.weather;

import de.wegelust.geo.Coordinate;
import de.wegelust.weather.Quota.Purpose;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** The rain around a route, for the map. */
@Component
public class AreaWeather {

	/** Of large areas the grid becomes coarser instead. */
	static final int MAX_CELLS = 80;
	/** Parts between two cells in the answer, so that it can show what is known in more detail at the route. */
	static final int PARTS = 2;

	private final Forecasts forecasts;

	AreaWeather(Forecasts forecasts) {
		this.forecasts = forecasts;
	}

	/** Empty if it is not known for most of the area. */
	public Optional<Grid> find(List<Coordinate> line, Instant start, Instant end, Instant now, boolean demo) {
		if (!start.isBefore(RouteWeather.endOfForecast(now))) {
			return Optional.empty();
		}
		Layout layout = Layout.around(line);
		// those of the route have already been loaded for the advice
		Set<WeatherCell> route = line.stream().map(WeatherCell::of).collect(Collectors.toSet());
		Set<WeatherCell> wanted = new HashSet<>(layout.cells());
		wanted.addAll(route);
		Map<WeatherCell, Forecast> found = forecasts.find(wanted, demo, Purpose.AREA);
		if (layout.cells().stream().filter(found::containsKey).count() * 2 < layout.cells().size()) {
			return Optional.empty();
		}
		Forecast any = found.values().iterator().next();
		Instant first = start.truncatedTo(ChronoUnit.HOURS);
		Instant last = end.truncatedTo(ChronoUnit.HOURS).plus(Duration.ofHours(1));
		// one more on each side, because the rain of an hour is in its middle
		int from = Math.max(0, any.indexOf(first));
		int to = Math.min(any.rain().length - 1, any.indexOf(last) + 1);
		if (from > to) {
			return Optional.empty();
		}
		List<Instant> hours = IntStream.rangeClosed(from, to).mapToObj(hour -> any.start().plus(Duration.ofHours(hour))).toList();
		RainField field = new RainField(layout, route, PARTS);
		List<List<@Nullable Double>> rain = hours.stream().map(hour -> field.at(cell -> rain(found.get(cell), hour))).toList();
		WeatherCell corner = layout.cells().getFirst();
		return Optional.of(new Grid(corner.lon(), corner.lat(), (double) layout.stepX() / PARTS / WeatherCell.PER_DEGREE,
			(double) layout.stepY() / PARTS / WeatherCell.PER_DEGREE, field.columns(), field.rows(), hours, rain));
	}

	private static @Nullable Double rain(@Nullable Forecast forecast, Instant hour) {
		int index = forecast == null ? -1 : forecast.indexOf(hour);
		return index < 0 || index >= forecast.rain().length || Double.isNaN(forecast.rain()[index]) ? null : forecast.rain()[index];
	}

	/**
	 * Row by row from the southwest. All cells are multiples of the steps, so that routes in the same region share them.
	 *
	 * @param stepX between two cells to the east
	 * @param stepY the same to the north
	 */
	record Layout(List<WeatherCell> cells, int stepX, int stepY, int columns, int rows) {

		/** About as far from each other on the ground in both directions. */
		private static final int[][] STEPS = {{1, 1}, {2, 1}, {3, 2}, {4, 3}, {6, 4}, {9, 6}, {12, 8}, {18, 12}, {24, 16}, {36, 24}, {48, 32}, {72, 48}, {96, 64}};
		private static final double KILOMETERS = 111.2 / WeatherCell.PER_DEGREE;
		/** Of short routes as well, in kilometers from the middle to each side. */
		private static final double LEAST_BESIDES = 55;
		private static final double LEAST_ABOVE = 38;

		/** So large that it fills the map on a wide screen when the whole route is visible, and beyond it there is room to fade out. */
		static Layout around(List<Coordinate> line) {
			List<WeatherCell> cells = line.stream().map(WeatherCell::of).toList();
			int west = cells.stream().mapToInt(WeatherCell::x).min().orElseThrow();
			int east = cells.stream().mapToInt(WeatherCell::x).max().orElseThrow();
			int south = cells.stream().mapToInt(WeatherCell::y).min().orElseThrow();
			int north = cells.stream().mapToInt(WeatherCell::y).max().orElseThrow();
			double wideCell = KILOMETERS * Math.max(0.1, Math.cos(Math.toRadians((south + north + 1) / 2.0 / WeatherCell.PER_DEGREE)));
			double width = (east - west + 1) * wideCell;
			double height = (north - south + 1) * KILOMETERS;
			double besides = Math.max(LEAST_BESIDES, Math.max(width, 1.7 * height)) / wideCell;
			double above = Math.max(LEAST_ABOVE, Math.max(0.6 * width, 0.9 * height)) / KILOMETERS;
			double x = (west + east) / 2.0;
			double y = (south + north) / 2.0;
			Layout layout = null;
			for (int[] step : STEPS) {
				layout = of((int) Math.floor(x - besides), (int) Math.ceil(x + besides), (int) Math.floor(y - above), (int) Math.ceil(y + above), step[0], step[1]);
				if (layout.columns * layout.rows <= MAX_CELLS) {
					break;
				}
			}
			return layout;
		}

		private static Layout of(int west, int east, int south, int north, int stepX, int stepY) {
			int left = Math.floorDiv(west, stepX);
			int bottom = Math.floorDiv(south, stepY);
			int columns = Math.ceilDiv(east, stepX) - left + 1;
			int rows = Math.ceilDiv(north, stepY) - bottom + 1;
			List<WeatherCell> grid = new ArrayList<>();
			for (int row = 0; row < rows; row++) {
				for (int column = 0; column < columns; column++) {
					grid.add(new WeatherCell((left + column) * stepX, (bottom + row) * stepY));
				}
			}
			return new Layout(grid, stepX, stepY, columns, rows);
		}
	}

	/**
	 * @param west    center of the first column
	 * @param south   center of the first row
	 * @param stepLon between two centers in degrees, to the east
	 * @param stepLat the same to the north
	 * @param hours   the rain has fallen during the one before
	 * @param rain    in mm, for each hour all cells, row by row from the southwest, null where nothing is known
	 */
	public record Grid(double west, double south, double stepLon, double stepLat, int columns, int rows, List<Instant> hours, List<List<@Nullable Double>> rain) {
	}
}
