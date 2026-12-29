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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ContentSecurityPolicyTest {

	private static final Pattern NONCE = Pattern.compile("'nonce-([^']+)'");

	@Autowired
	private MockMvc mvc;
	@Autowired
	private UserRepository users;

	private String policy(String path) throws Exception {
		return mvc.perform(get(path)).andReturn().getResponse().getHeader("Content-Security-Policy");
	}

	@Test
	void allowsTheServicesOfTheMaps() throws Exception {
		assertThat(policy("/anmelden")).contains("default-src 'self'", "https://tiles.openfreemap.org", "https://tile.waymarkedtrails.org",
			"https://tiles.mapterhorn.com", "https://ibasemaps-api.arcgis.com").doesNotContain("{", "/ArcGIS");
	}

	@Test
	void eachAnswerHasAnotherNonce() throws Exception {
		assertThat(policy("/anmelden")).isNotEqualTo(policy("/anmelden"));
	}

	@Test
	@Transactional
	void theImportMapHasTheNonceOfTheAnswer() throws Exception {
		long id = users.insert("nonce", "", Role.USER);
		MockHttpServletResponse response = mvc.perform(get("/")
			.with(user(new SignedInUser(id, "nonce", Role.USER, false, null)))).andReturn().getResponse();
		Matcher nonce = NONCE.matcher(response.getHeader("Content-Security-Policy"));
		assertThat(nonce.find()).isTrue();
		assertThat(response.getContentAsString()).contains("<script type=\"importmap\" nonce=\"" + nonce.group(1) + "\"");
	}

	/** They would do nothing in the browser, and only the console tells why. */
	@Test
	void templatesContainNoOtherScripts() throws IOException {
		try (Stream<Path> files = Files.walk(Path.of("src/main/resources/templates"))) {
			List<Path> templates = files.filter(Files::isRegularFile).toList();
			assertThat(templates).isNotEmpty().allSatisfy(file -> assertThat(Files.readString(file))
				.doesNotContainPattern("<script(?![^>]*(nonce=|src=))").doesNotContainPattern("\\son[a-z]+=\"").doesNotContain("<style", "javascript:"));
		}
	}
}
