package de.wegelust.web;

import de.wegelust.TestcontainersConfiguration;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LegalTest {

	@Autowired
	private MockMvc mvc;

	private String page(String path) throws Exception {
		return mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
	}

	@Test
	void theNoticeTellsWhomToContact() throws Exception {
		assertThat(page("/impressum")).contains("Benjamin Seber", "mailto:wegelust@mailbox.org", "Über Wegelust");
	}

	@Test
	void thePrivacyPolicyOnlyTellsAboutWhatIsAvailable() throws Exception {
		assertThat(page("/datenschutz")).contains("Benjamin Seber", "OpenFreeMap", "Waymarked Trails").doesNotContain("Esri", "Demo:", "Garmin Connect");
	}

	@Test
	void itCanBeReachedFromTheLogin() throws Exception {
		assertThat(page("/anmelden")).contains("href=\"/impressum\"", "href=\"/datenschutz\"");
	}

	@Nested
	@TestPropertySource(properties = "wegelust.map.cycle-routes-enabled=false")
	class WithoutCycleRoutes {

		@Test
		void theirServiceIsNotAllowed() throws Exception {
			assertThat(mvc.perform(get("/anmelden")).andReturn().getResponse().getHeader("Content-Security-Policy")).doesNotContain("waymarkedtrails");
			assertThat(page("/datenschutz")).doesNotContain("Waymarked Trails");
		}
	}
}
