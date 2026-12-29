package de.wegelust.web;

import de.wegelust.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What browsers and messengers show of a page, without a login. */
@SpringBootTest(properties = "wegelust.base-url=https://wegelust.example/")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LinkPreviewTest {

	private static final Pattern ICON = Pattern.compile("<link rel=\"(?:icon|apple-touch-icon)\"[^>]* href=\"([^\"]+)\"");
	private static final Pattern IMAGE = Pattern.compile("<meta property=\"og:image\" content=\"https://wegelust\\.example(/[^\"]+)\"");

	@Autowired
	private MockMvc mvc;

	private List<String> addresses(Pattern pattern) throws Exception {
		String page = mvc.perform(get("/anmelden")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return pattern.matcher(page).results().map((MatchResult match) -> match.group(1)).toList();
	}

	@Test
	void theIconsOfThePageNeedNoLogin() throws Exception {
		List<String> icons = addresses(ICON);

		assertThat(icons).hasSize(3);
		for (String icon : icons) {
			mvc.perform(get(icon)).andExpect(status().isOk());
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"/favicon.ico", "/favicon.svg", "/apple-touch-icon.png"})
	void theIconsAreAlsoWhereBrowsersLookForThem(String path) throws Exception {
		mvc.perform(get(path)).andExpect(status().isOk());
	}

	@Test
	void messengersGetAnImage() throws Exception {
		List<String> images = addresses(IMAGE);

		assertThat(images).hasSize(1);
		mvc.perform(get(images.getFirst())).andExpect(status().isOk()).andExpect(content().contentType("image/png"));
	}
}
