package de.wegelust.web;

import de.wegelust.web.ServiceNotices.Notice;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ServiceNoticesTest {

	@Test
	void summaryIsAsSeriousAsTheWorstNotice() {
		assertThat(ServiceNotices.summarize(Map.of())).isEmpty();

		Map<String, Notice> notices = new LinkedHashMap<>();
		notices.put("Garmin", new Notice(false, "Läuft bald ab"));
		assertThat(ServiceNotices.summarize(notices)).contains(new Notice(false, "Garmin: Läuft bald ab"));

		notices.put("Apple Watch", new Notice(true, "Geht nicht mehr"));
		assertThat(ServiceNotices.summarize(notices)).contains(new Notice(true, "Garmin: Läuft bald ab. Apple Watch: Geht nicht mehr"));
	}
}
