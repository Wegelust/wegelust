package de.wegelust.web;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.WegelustProperties.Support;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import de.wegelust.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Others run Wegelust as well, so nobody is asked for money unless the server has an own page for it. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SupportTest {

	private static final SignedInUser USER = new SignedInUser(1, "anna", Role.USER, false, null);

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private UserRepository users;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user restart identity cascade").update();
		assertThat(users.insert(USER.getUsername(), "-", USER.role())).isEqualTo(USER.id());
	}

	private String page(String path) throws Exception {
		return mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
	}

	private String signedInPage(String path) throws Exception {
		return mvc.perform(get(path).with(user(USER))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
	}

	@Test
	void nobodyIsAskedByDefault() throws Exception {
		assertThat(page("/")).doesNotContain("ko-fi", "Unterstützen", "landing__support");
		assertThat(page("/offline/startseite")).doesNotContain("ko-fi", "Unterstützen", "landing__support");
	}

	@Test
	void theSettingsDoNotMentionItByDefault() throws Exception {
		assertThat(signedInPage("/einstellungen")).doesNotContain("unterstuetzen", "id=\"support\"");
		mvc.perform(get("/einstellungen/unterstuetzen").with(user(USER))).andExpect(status().isNotFound());
	}

	@ParameterizedTest
	@ValueSource(strings = {"ko-fi.com/somebody", "/support", "javascript:alert(1)", "ftp://example.org/support"})
	void theAddressHasToBeComplete(String url) {
		assertThatIllegalArgumentException().isThrownBy(() -> new Support(URI.create(url)));
	}

	@Test
	void theLinkToKofiHasItsNameAndLogo() {
		assertThat(new Support(URI.create("https://www.Ko-fi.com/somebody"))).returns("Ko-fi", Support::site).returns(true, Support::isKofi);
		assertThat(new Support(URI.create("https://ko-fi.com.example.org"))).returns(false, Support::isKofi);
	}

	@Nested
	@TestPropertySource(properties = "wegelust.support.url=https://ko-fi.com/somebody")
	class WithKofi {

		@Test
		void bothLinksShowIt() throws Exception {
			assertThat(page("/")).contains("class=\"kofi\"", "Auf Ko-fi unterstützen");
			assertThat(signedInPage("/einstellungen/unterstuetzen")).contains("class=\"kofi\"", "Auf Ko-fi unterstützen");
		}
	}

	@Nested
	@TestPropertySource(properties = "wegelust.support.url=https://www.example.org/support?from=wegelust")
	class WithAPage {

		@Test
		void theLandingPageLeadsToIt() throws Exception {
			for (String path : new String[] {"/", "/offline/startseite"}) {
				assertThat(page(path)).contains("href=\"https://www.example.org/support?from=wegelust\"", "Auf example.org unterstützen").doesNotContain("class=\"kofi\"");
			}
		}

		@Test
			void theSettingsLeadToIt() throws Exception {
			assertThat(signedInPage("/einstellungen")).contains("href=\"/einstellungen/unterstuetzen\"");
			assertThat(signedInPage("/einstellungen/unterstuetzen")).contains("data-view=\"support\"", "<title>Unterstützen</title>",
				"href=\"/einstellungen/unterstuetzen\" aria-current=\"page\"", "href=\"https://www.example.org/support?from=wegelust\"",
				"Auf example.org unterstützen");
		}
	}
}
