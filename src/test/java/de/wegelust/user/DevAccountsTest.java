package de.wegelust.user;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.WegelustProperties;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The profile must not download any region here. */
@SpringBootTest(properties = {"wegelust.places.default-regions=", "wegelust.demo.password="})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DevAccountsTest {

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private DevAccounts accounts;
	@Autowired
	private UserRepository users;
	@Autowired
	private PasswordEncoder encoder;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, spring_session cascade").update();
		accounts.create();
	}

	private Cookie signIn(String username) throws Exception {
		return mvc.perform(post("/anmelden").with(csrf()).param("username", username).param("password", DevAccounts.PASSWORD))
			.andExpect(redirectedUrl("/")).andReturn().getResponse().getCookie("SESSION");
	}

	@Test
	void theLoginPageOffersBoth() throws Exception {
		mvc.perform(get("/anmelden")).andExpect(status().isOk())
			.andExpect(content().string(containsString("Als Admin anmelden")))
			.andExpect(content().string(containsString("Als Nutzer anmelden")));
	}

	@Test
	void bothAreSignedInWithoutAPasskey() throws Exception {
		mvc.perform(get("/verwaltung/nutzer").cookie(signIn(DevAccounts.ADMIN))).andExpect(status().isOk());
		Cookie user = signIn(DevAccounts.USER);
		mvc.perform(get("/touren").cookie(user)).andExpect(status().isOk());
		mvc.perform(get("/verwaltung/nutzer").cookie(user)).andExpect(status().isForbidden());
	}

	@Test
	void theApplicationDoesNotStartOnAServer() {
		new ApplicationContextRunner().withInitializer(context -> context.getEnvironment().setActiveProfiles("dev"))
			.withBean(UserRepository.class, () -> users).withBean(PasswordEncoder.class, () -> encoder)
			.withUserConfiguration(Properties.class, DevAccounts.class)
			.withPropertyValues("wegelust.base-url=https://wegelust.example")
			.run(context -> assertThat(context).getFailure().rootCause().hasMessageContaining("only for development"));
	}

	@EnableConfigurationProperties(WegelustProperties.class)
	static class Properties {
	}

	@Test
	void otherAdminsStillNeedAPasskey() throws Exception {
		users.insert("chefin", encoder.encode(DevAccounts.PASSWORD), Role.ADMIN);
		mvc.perform(post("/anmelden").with(csrf()).param("username", "chefin").param("password", DevAccounts.PASSWORD))
			.andExpect(redirectedUrl("/anmelden/einrichten"));
	}

	@Test
	void aRestartKeepsTheAccountsAndRestoresThePassword() throws Exception {
		long id = users.findByName(DevAccounts.USER).orElseThrow().id();
		users.setPassword(id, encoder.encode("ein anderes Passwort"));
		accounts.create();
		assertThat(users.findByName(DevAccounts.USER).orElseThrow().id()).isEqualTo(id);
		signIn(DevAccounts.USER);
	}
}
