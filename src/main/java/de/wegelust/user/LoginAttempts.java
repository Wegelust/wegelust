package de.wegelust.user;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.github.benmanes.caffeine.cache.Scheduler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.time.Duration;
import java.time.InstantSource;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Slows down guessing passwords. An attempt counts before the password is checked, so that many at the same time are not
 * more than one after the other. Successful ones are taken back.
 */
@Component
public class LoginAttempts {

	static final int MAX_PER_ADDRESS = 10;
	/** Some customers get a whole network of IPv6 addresses. Others share one, so it has more. */
	static final int MAX_PER_NETWORK = 50;
	/** More than for an address, so that a single one can not keep somebody else from signing in. */
	static final int MAX_PER_USER = 30;
	static final Duration WINDOW = Duration.ofMinutes(15);

	private final Cache<String, Window> addresses;
	private final Cache<String, Window> networks;
	private final Cache<String, Window> users;
	private final InstantSource clock;

	@Autowired
	LoginAttempts() {
		this(InstantSource.system());
	}

	LoginAttempts(InstantSource clock) {
		this.clock = clock;
		this.addresses = cache();
		this.networks = cache();
		this.users = cache();
	}

	/** Nothing is kept longer than necessary, also if nobody tries again. */
	private Cache<String, Window> cache() {
		return Caffeine.newBuilder()
			.expireAfter(Expiry.<String, Window>writing((_, window) -> Duration.ofMillis(Math.max(window.end - clock.millis(), 1))))
			.scheduler(Scheduler.systemScheduler()).maximumSize(100_000).build();
	}

	/** Whether another attempt is allowed, which counts from now on. */
	public boolean start(String username, String address) {
		if (!start(addresses, network(address), MAX_PER_ADDRESS) || !start(networks, largeNetwork(address), MAX_PER_NETWORK)) {
			return false;
		}
		return start(users, key(username), MAX_PER_USER);
	}

	/** Somebody who knows one password must not get new attempts for others, so only this one is taken back for the address. */
	public void succeeded(String username, String address) {
		takeBack(addresses, network(address));
		takeBack(networks, largeNetwork(address));
		users.invalidate(key(username));
	}

	private static void takeBack(Cache<String, Window> windows, String key) {
		windows.asMap().computeIfPresent(key, (_, window) -> new Window(window.count - 1, window.end));
	}

	/** For an account many people use, so that nobody can block it for all of them. */
	public void forgetUser(String username) {
		users.invalidate(key(username));
	}

	private boolean start(Cache<String, Window> windows, String key, int max) {
		long now = clock.millis();
		boolean[] allowed = {true};
		windows.asMap().compute(key, (_, window) -> {
			if (window == null || window.end <= now) {
				return new Window(1, now + WINDOW.toMillis());
			}
			allowed[0] = window.count < max;
			return allowed[0] ? new Window(window.count + 1, window.end) : window;
		});
		return allowed[0];
	}

	private static String key(String username) {
		String name = username.strip().toLowerCase(Locale.ROOT);
		return name.substring(0, Math.min(name.length(), 100));
	}

	/** Every customer gets at least 64 bits of IPv6 addresses, they count as one. */
	static String network(String address) {
		return network(address, 8);
	}

	/** Some customers get up to 80 bits, so they have many of the networks above. For IPv4 it is only the address. */
	static String largeNetwork(String address) {
		return network(address, 6);
	}

	private static String network(String address, int bytes) {
		try {
			// an address, never a name, so nothing is looked up
			return InetAddress.ofLiteral(address) instanceof Inet6Address ip
				? HexFormat.of().formatHex(Arrays.copyOf(ip.getAddress(), bytes)) : address;
		} catch (IllegalArgumentException e) {
			return address;
		}
	}

	private record Window(int count, long end) {
	}
}
