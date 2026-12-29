package de.wegelust.user;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.time.Duration;
import java.util.function.LongFunction;

/** Keeps what has been calculated for a user, as long as they use it. */
public final class UserCache<T> {

	private static final Duration MAX_IDLE = Duration.ofMinutes(30);

	private final Cache<Long, T> values = Caffeine.newBuilder().expireAfterAccess(MAX_IDLE).build();
	private final LongFunction<T> create;

	/** @param create makes the empty value for a user, which then calculates and keeps what it is asked for */
	public UserCache(LongFunction<T> create) {
		this.create = create;
	}

	public T get(long userId) {
		return values.get(userId, create::apply);
	}

	/** The next one asking gets a new value. Whoever is still calculating with the old one does not disturb that. */
	public void forget(long userId) {
		values.invalidate(userId);
	}
}
