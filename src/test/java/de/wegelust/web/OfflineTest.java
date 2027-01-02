package de.wegelust.web;

import de.wegelust.TestcontainersConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Everybody gets the same saved pages, so nothing in them may belong to a single visitor. */
@SpringBootTest(properties = "wegelust.demo.password=ein langes Passwort")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OfflineTest {

	@Autowired
	private MockMvc mvc;
	@Autowired
	private MeterRegistry metrics;

	private String page(String path) throws Exception {
		return mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
	}

	@Test
	void theLandingPageOffersNothingThatNeedsTheApp() throws Exception {
		double visits = metrics.counter("wegelust.usage.visits").count();
		assertThat(page("/offline/startseite")).contains("Die Wege gehören allen", "gerade nicht erreichbar", "Wissen, was unterwegs kommt")
			.doesNotContain("<form", "_csrf", "Demo ausprobieren", "<script");
		assertThat(metrics.counter("wegelust.usage.visits").count()).isEqualTo(visits);
		assertThat(page("/")).contains("Demo ausprobieren", "Wissen, was unterwegs kommt", "/js/landing").doesNotContain("gerade nicht erreichbar");
	}

	@Test
	void theLandingPageTellsSearchEnginesAndPreviewsWhatWegelustIs() throws Exception {
		for (String path : new String[] {"/", "/offline/startseite"}) {
			assertThat(page(path)).contains("<title>Wegelust: Kostenloser Fahrrad-Routenplaner, Open Source</title>",
				"<meta property=\"og:title\" content=\"Wegelust: Kostenloser Fahrrad-Routenplaner, Open Source\">",
				"<meta name=\"description\" content=\"Plane Rundtouren", "<meta property=\"og:description\" content=\"Plane Rundtouren");
		}
		assertThat(page("/anmelden")).contains("<meta name=\"description\" content=\"Fahrradtouren planen und entdecken\">");
	}

	@Test
	void otherPagesTellThatItIsBackSoon() throws Exception {
		assertThat(page("/offline/hinweis")).contains("Gleich wieder da", "href=\"/impressum\"").doesNotContain("<form", "_csrf", "<script");
	}
}
