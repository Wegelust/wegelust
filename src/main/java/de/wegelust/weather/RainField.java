package de.wegelust.weather;

import de.wegelust.weather.AreaWeather.Layout;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * The rain between the cells of a layout, which may be far from each other. The cells of the route are between them as well. Near to
 * these it rains as much as they tell, so that the map agrees with the chart.
 */
class RainField {

	/** Less is not noticeable. */
	private static final double LEAST_SHARE = 0.01;

	private final Layout layout;
	private final List<WeatherCell> route;
	private final int parts;
	private final List<List<Share>> shares = new ArrayList<>();

	/** @param parts between two cells of the layout */
	RainField(Layout layout, Collection<WeatherCell> route, int parts) {
		this.layout = layout;
		this.parts = parts;
		Set<WeatherCell> others = new HashSet<>(route);
		layout.cells().forEach(others::remove);
		this.route = List.copyOf(others);
		for (int row = 0; row < rows(); row++) {
			for (int column = 0; column < columns(); column++) {
				shares.add(shares((double) column / parts, (double) row / parts));
			}
		}
	}

	int columns() {
		return (layout.columns() - 1) * parts + 1;
	}

	int rows() {
		return (layout.rows() - 1) * parts + 1;
	}

	/** Row by row from the southwest, null where nothing is known. */
	List<@Nullable Double> at(Function<WeatherCell, @Nullable Double> rain) {
		@Nullable Double[] known = layout.cells().stream().map(rain).toArray(Double[]::new);
		@Nullable Double[] differences = new Double[route.size()];
		for (int i = 0; i < differences.length; i++) {
			Double exact = rain.apply(route.get(i));
			Double rough = between(known, column(route.get(i)), row(route.get(i)));
			differences[i] = exact == null || rough == null ? null : exact - rough;
		}
		List<@Nullable Double> result = new ArrayList<>();
		for (int i = 0; i < shares.size(); i++) {
			Double rough = between(known, (double) (i % columns()) / parts, (double) (i / columns()) / parts);
			result.add(rough == null ? null : Math.round(Math.max(0, rough + correction(shares.get(i), differences)) * 100) / 100.0);
		}
		return result;
	}

	private List<Share> shares(double column, double row) {
		List<Share> near = new ArrayList<>();
		for (int i = 0; i < route.size(); i++) {
			double right = column(route.get(i)) - column;
			double up = row(route.get(i)) - row;
			double share = Math.exp(-2 * (right * right + up * up));
			if (share > LEAST_SHARE) {
				near.add(new Share(i, share));
			}
		}
		return near;
	}

	/** The mean of the cells nearby, and less of it with more distance to the nearest one. */
	private static double correction(List<Share> shares, @Nullable Double[] differences) {
		double sum = 0;
		double all = 0;
		double nearest = 0;
		for (Share share : shares) {
			Double difference = differences[share.index()];
			if (difference != null) {
				sum += share.value() * difference;
				all += share.value();
				nearest = Math.max(nearest, share.value());
			}
		}
		return all == 0 ? 0 : nearest * sum / all;
	}

	/** Between four cells of the layout, as far as they are known. */
	private @Nullable Double between(@Nullable Double[] known, double column, double row) {
		int left = (int) Math.floor(column);
		int bottom = (int) Math.floor(row);
		double sum = 0;
		double all = 0;
		for (int corner = 0; corner < 4; corner++) {
			int x = left + (corner & 1);
			int y = bottom + (corner >> 1);
			double share = (1 - Math.abs(column - x)) * (1 - Math.abs(row - y));
			Double value = share > 0 && x < layout.columns() && y < layout.rows() ? known[y * layout.columns() + x] : null;
			if (value != null) {
				sum += share * value;
				all += share;
			}
		}
		return all == 0 ? null : sum / all;
	}

	private double column(WeatherCell cell) {
		return (double) (cell.x() - layout.cells().getFirst().x()) / layout.stepX();
	}

	private double row(WeatherCell cell) {
		return (double) (cell.y() - layout.cells().getFirst().y()) / layout.stepY();
	}

	private record Share(int index, double value) {
	}
}
