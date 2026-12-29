package de.wegelust.demo;

import de.wegelust.WegelustProperties;
import de.wegelust.user.DemoAccount;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** An account for everybody who wants to try Wegelust. It only exists if a password is configured. */
@Component
class DemoUser {

	private static final Logger LOG = LoggerFactory.getLogger(DemoUser.class);

	private final DemoAccount account;
	private final DemoData data;
	private final WegelustProperties.Demo properties;

	DemoUser(DemoAccount account, DemoData data, WegelustProperties properties) {
		this.account = account;
		this.data = data;
		this.properties = properties.demo();
	}

	/** Applies the configuration. All at once, so that there never is an account without data. */
	@EventListener(ApplicationReadyEvent.class)
	@Transactional
	void start() {
		if (properties.password().isBlank()) {
			account.remove();
			return;
		}
		account.create(properties.username(), properties.password()).ifPresent(id -> {
			data.reset(id);
			LOG.info("Created the demo user {}", properties.username());
		});
	}

	/** What others have stored since yesterday disappears. */
	@Scheduled(cron = "${wegelust.demo.reset-cron}", zone = "${wegelust.time-zone}")
	void reset() {
		account.find().ifPresent(data::reset);
	}
}
