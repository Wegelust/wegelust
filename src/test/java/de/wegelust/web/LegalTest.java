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
	void nobodyIsNamedByDefault() throws Exception {
		assertThat(page("/impressum")).contains("noch nichts eingetragen", "Über Wegelust").doesNotContain("mailto:");
		assertThat(page("/datenschutz")).contains("noch nichts eingetragen").doesNotContain("mailto:");
	}

	@Test
	void thePrivacyPolicyOnlyTellsAboutWhatIsAvailable() throws Exception {
		assertThat(page("/datenschutz")).contains("OpenFreeMap", "Waymarked Trails").doesNotContain("Esri", "Demo:", "Garmin Connect");
	}

	@Test
	void itCanBeReachedFromTheLogin() throws Exception {
		assertThat(page("/anmelden")).contains("href=\"/impressum\"", "href=\"/datenschutz\"");
	}

	@Nested
	@TestPropertySource(properties = {"wegelust.legal.name=Erika Mustermann", "wegelust.legal.street=Musterweg 1",
		"wegelust.legal.city=12345 Musterstadt", "wegelust.legal.email=erika@example.org"})
	class WithAnAddress {

		@Test
		void bothPagesShowIt() throws Exception {
			for (String path : new String[] {"/impressum", "/datenschutz"}) {
				assertThat(page(path)).contains("Erika Mustermann", "Musterweg 1", "12345 Musterstadt", "href=\"mailto:erika@example.org\"")
					.doesNotContain("noch nichts eingetragen");
			}
		}
	}

	@Nested
	@TestPropertySource(properties = "wegelust.garmin.encryption-key=0123456789abcdef0123456789abcdef")
	class WithGarmin {

		@Test
		void thePrivacyPolicyTellsAboutIt() throws Exception {
			assertThat(page("/datenschutz")).contains("Garmin Connect");
		}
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
