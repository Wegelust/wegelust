package de.wegelust.weather;

import java.util.List;

/** Where the forecasts come from. */
interface WeatherProvider {

	/** In one request. */
	int MAX_CELLS = 100;

	/**
	 * One forecast for each cell, in the same order.
	 *
	 * @throws WeatherException if there is no usable answer
	 */
	List<Forecast> load(List<WeatherCell> cells);
}
