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
	void whatIsMissingCanNotBeOverlooked() throws Exception {
		assertThat(page("/impressum")).contains("Entwurf", "fehlt noch: WEGELUST_LEGAL_NAME", "fehlt noch: WEGELUST_LEGAL_EMAIL", "Zu prüfen")
			.doesNotContain("Telefon:");
		assertThat(page("/datenschutz")).contains("fehlt noch: WEGELUST_LEGAL_CITY", "Zu prüfen", "Waymarked Trails").doesNotContain("Esri");
	}

	@Test
	void theyCanBeReachedFromTheLogin() throws Exception {
		assertThat(page("/anmelden")).contains("href=\"/impressum\"", "href=\"/datenschutz\"");
	}

	@Nested
	@TestPropertySource(properties = {"wegelust.legal.name=Erika Mustermann", "wegelust.legal.street=Heidestraße 17", "wegelust.legal.city=51147 Köln",
		"wegelust.legal.email=erika@example.org", "wegelust.legal.phone=0221 1", "wegelust.legal.reviewed=true", "wegelust.map.cycle-routes-enabled=false"})
	class Configured {

		@Test
		void showsWhoIsResponsible() throws Exception {
			for (String path : new String[]{"/impressum", "/datenschutz"}) {
				assertThat(page(path)).contains("Erika Mustermann", "Heidestraße 17", "51147 Köln", "mailto:erika@example.org", "0221 1")
					.doesNotContain("Entwurf", "fehlt noch", "Zu prüfen");
			}
		}

		@Test
		void onlyMentionsServicesThatAreUsed() throws Exception {
			assertThat(page("/datenschutz")).doesNotContain("Waymarked Trails");
			assertThat(mvc.perform(get("/anmelden")).andReturn().getResponse().getHeader("Content-Security-Policy")).doesNotContain("waymarkedtrails");
		}
	}
}
