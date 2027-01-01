package de.wegelust.usage;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.InstantSource;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * Tells the monitoring how much Wegelust is used, separately for the demo account and all others. These are only numbers, nothing
 * tells who it was.
 */
@Component
public class Usage {

	private static final String ACCOUNT = "account";
	private static final String DEMO = "demo";
	private static final List<String> WHO = List.of(ACCOUNT, DEMO);
	private static final List<Integer> DAYS = List.of(1, 7);

	private final JdbcClient jdbc;
	private final MeterRegistry metrics;
	private final InstantSource clock = InstantSource.system();
	private final Map<Active, AtomicLong> active = WHO.stream()
		.flatMap(who -> DAYS.stream().map(days -> new Active(who, days)))
		.collect(Collectors.toUnmodifiableMap(key -> key, _ -> new AtomicLong()));

	Usage(JdbcClient jdbc, MeterRegistry metrics) {
		this.jdbc = jdbc;
		this.metrics = metrics;
		active.forEach((key, count) -> Gauge.builder("wegelust.usage.active", count, AtomicLong::get)
			.tag("who", key.who()).tag("days", String.valueOf(key.days())).register(metrics));
		metrics.counter("wegelust.usage.visits");
		// known from the beginning, otherwise the first one would not be seen as an increase
		for (String name : List.of("sign.ins", "routes", "tours")) {
			WHO.forEach(who -> metrics.counter("wegelust.usage." + name, "who", who));
		}
	}

	/** Somebody who is not signed in has opened the landing page, or a search engine. */
	public void visited() {
		metrics.counter("wegelust.usage.visits").increment();
	}

	public void signedIn(boolean demo) {
		count("sign.ins", demo);
	}

	/** A route has been calculated while planning, which happens with every change. */
	public void routeCalculated(boolean demo) {
		count("routes", demo);
	}

	/** A new tour has been saved. */
	public void tourSaved(boolean demo) {
		count("tours", demo);
	}

	private void count(String name, boolean demo) {
		metrics.counter("wegelust.usage." + name, "who", who(demo)).increment();
	}

	/** For the metrics of others. */
	public static String who(boolean demo) {
		return demo ? DEMO : ACCOUNT;
	}

	/**
	 * Comes from the sessions, so it does not start again after a deployment. Many people share the demo account, so there each
	 * session counts. Who has signed out is missing, and so are visitors of the demo after some hours, when their session has ended.
	 */
	@Scheduled(fixedDelayString = "PT1M")
	void countActive() {
		for (int days : DAYS) {
			Count count = jdbc.sql("""
					select count(distinct app_user.id) filter (where role <> 'DEMO') as accounts, count(*) filter (where role = 'DEMO') as demos
					from spring_session join app_user on username = principal_name
					where last_access_time > :since""")
				.param("since", clock.instant().minus(Duration.ofDays(days)).toEpochMilli())
				.query(Count.class).single();
			active.get(new Active(ACCOUNT, days)).set(count.accounts());
			active.get(new Active(DEMO, days)).set(count.demos());
		}
	}

	private record Active(String who, int days) {
	}

	private record Count(long accounts, long demos) {
	}
}
