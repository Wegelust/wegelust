package de.wegelust.web;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import de.wegelust.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Only the landing page is meant to be found. */
@SpringBootTest(properties = "wegelust.base-url=https://wegelust.example")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SearchEnginesTest {

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private UserRepository users;

	@Test
	void mayListTheLandingPage() throws Exception {
		mvc.perform(get("/")).andExpect(status().isOk())
			.andExpect(header().stringValues("X-Robots-Tag", "all"))
			.andExpect(content().string(containsString("<link rel=\"canonical\" href=\"https://wegelust.example/\">")))
			.andExpect(content().string(containsString("<meta property=\"og:url\" content=\"https://wegelust.example/\">")));
	}

	@Test
	void mayNotListAnythingElse() throws Exception {
		for (String path : List.of("/anmelden", "/impressum", "/datenschutz", "/offline/startseite", "/offline/hinweis")) {
			mvc.perform(get(path)).andExpect(status().isOk()).andExpect(header().stringValues("X-Robots-Tag", "noindex, nofollow"));
		}
		mvc.perform(get("/impressum")).andExpect(content().string(not(containsString("canonical"))));
	}

	@Test
	void mayNotListThePlannerAtTheSameAddress() throws Exception {
		jdbc.sql("truncate app_user cascade").update();
		SignedInUser anna = new SignedInUser(users.insert("anna", "", Role.USER), "anna", Role.USER, false, null);
		mvc.perform(get("/").with(user(anna))).andExpect(status().isOk())
			.andExpect(header().stringValues("X-Robots-Tag", "noindex, nofollow"));
	}

	@Test
	void mayReadTheLandingPage() throws Exception {
		mvc.perform(get("/robots.txt")).andExpect(status().isOk())
			.andExpect(content().string(containsString("Disallow: /\nAllow: /$\n")));
	}
}
