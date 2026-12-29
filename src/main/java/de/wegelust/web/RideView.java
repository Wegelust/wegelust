package de.wegelust.web;

import de.wegelust.analysis.RideTimes;
import de.wegelust.analysis.RideTimes.Stop;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The times of a ride as shown to the user.
 *
 * @param pauses   stops that are long enough to be a pause
 * @param timeline the whole ride, divided by the pauses
 */
record RideView(Instant start, Instant end, Duration elapsed, Duration moving, Duration standing,
				double kilometersPerHour, List<Stop> pauses, List<Section> timeline) {

	static RideView of(RideTimes times, double distanceMeters, Duration minimumPause) {
		List<Stop> pauses = times.pauses(minimumPause);
		List<Section> timeline = new ArrayList<>();
		Instant from = times.start();
		for (Stop pause : pauses) {
			add(timeline, false, from, pause.start());
			add(timeline, true, pause.start(), pause.end());
			from = pause.end();
		}
		add(timeline, false, from, times.end());
		long movingSeconds = times.moving().toSeconds();
		double speed = movingSeconds == 0 ? 0 : distanceMeters / movingSeconds * 3.6;
		return new RideView(times.start(), times.end(), times.elapsed(), times.moving(), times.standing(), speed,
			pauses, timeline);
	}

	private static void add(List<Section> timeline, boolean pause, Instant from, Instant to) {
		if (to.isAfter(from)) {
			timeline.add(new Section(pause, Duration.between(from, to).toSeconds()));
		}
	}

	public Duration pausing() {
		return pauses.stream().map(Stop::duration).reduce(Duration.ZERO, Duration::plus);
	}

	record Section(boolean pause, long seconds) {
	}
}
