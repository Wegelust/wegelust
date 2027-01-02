package de.wegelust.weather;

import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import de.wegelust.WegelustProperties;
import de.wegelust.usage.Usage;
import de.wegelust.weather.Quota.Purpose;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;

/** Remembers forecasts for all users together, and takes care that not too many are requested. */
@Component
class Forecasts {

	/** Including today. */
	static final int DAYS = 7;
	private static final Duration MAX_AGE = Duration.ofHours(1);

	private final WeatherProvider provider;
	private final MeterRegistry metrics;
	private final Quota quota;
	private final boolean enabled;
	private final AsyncCache<WeatherCell, Forecast> cache;

	@Autowired
	Forecasts(WeatherProvider provider, WegelustProperties properties, MeterRegistry metrics) {
		this(provider, properties, metrics, InstantSource.system());
	}

	Forecasts(WeatherProvider provider, WegelustProperties properties, MeterRegistry metrics, InstantSource clock) {
		this.provider = provider;
		this.metrics = metrics;
		this.quota = new Quota(clock, properties.weather().dailyLimit());
		this.enabled = properties.weather().enabled();
		this.cache = Caffeine.newBuilder().maximumSize(2_000)
			.ticker(() -> Duration.between(Instant.EPOCH, clock.instant()).toNanos())
			.expireAfter(Expiry.<WeatherCell, Forecast>writing((_, _) -> freshness(clock.instant()))).buildAsync();
		// known from the beginning, otherwise the first ones would not be seen as an increase
		for (boolean demo : List.of(false, true)) {
			for (Result result : Result.values()) {
				count(result, demo, 0);
			}
		}
	}

	/** An hour, but not longer than the day, because the new one has a forecast for one more day. */
	private static Duration freshness(Instant now) {
		Duration untilMidnight = Duration.between(now, now.truncatedTo(ChronoUnit.DAYS).plus(Duration.ofDays(1)));
		return untilMidnight.compareTo(MAX_AGE) < 0 ? untilMidnight : MAX_AGE;
	}

	boolean isEnabled() {
		return enabled;
	}

	/** Without the cells that can not be loaded right now. */
	Map<WeatherCell, Forecast> find(Collection<WeatherCell> cells, boolean demo, Purpose purpose) {
		if (!enabled) {
			return Map.of();
		}
		try {
			// who wants a cell that is already being loaded waits for it
			Set<WeatherCell> existing = cells.stream().filter(WeatherCell::exists).collect(Collectors.toSet());
			return cache.getAll(existing, (missing, _) -> CompletableFuture.completedFuture(load(missing, demo, purpose))).join();
		} catch (CompletionException e) {
			return Map.of();
		}
	}

	private Map<WeatherCell, Forecast> load(Collection<? extends WeatherCell> missing, boolean demo, Purpose purpose) {
		// their order does not tell the direction of the ride
		List<WeatherCell> sorted = new ArrayList<>(missing);
		sorted.sort(null);
		Map<WeatherCell, Forecast> loaded = new HashMap<>();
		for (int from = 0; from < sorted.size(); from += WeatherProvider.MAX_CELLS) {
			List<WeatherCell> part = sorted.subList(from, Math.min(sorted.size(), from + WeatherProvider.MAX_CELLS));
			if (!quota.take(part.size(), demo, purpose)) {
				count(Result.REFUSED, demo, sorted.size() - from);
				break;
			}
			try {
				List<Forecast> forecasts = provider.load(part);
				for (int i = 0; i < part.size(); i++) {
					loaded.put(part.get(i), forecasts.get(i));
				}
				count(Result.LOADED, demo, part.size());
			} catch (WeatherException e) {
				if (e.isTemporary()) {
					quota.pause();
				}
				count(Result.FAILED, demo, part.size());
				break;
			}
		}
		return loaded;
	}

	/** In cells, because that is what Open-Meteo counts. */
	private void count(Result result, boolean demo, int cells) {
		metrics.counter("wegelust.weather.cells", "result", result.name().toLowerCase(Locale.ROOT), "who", Usage.who(demo)).increment(cells);
	}

	private enum Result {
		LOADED, FAILED,
		/** By the own limit. */
		REFUSED
	}
}
