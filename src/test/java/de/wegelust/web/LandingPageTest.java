package de.wegelust.web;

import de.wegelust.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** It loads only what it needs, so that it is fast and browsers can keep its files when the app changes. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LandingPageTest {

	private static final Path STATIC = Path.of("src/main/resources/static");
	private static final String HASH = "-[0-9a-f]{32}";

	@Autowired
	private MockMvc mvc;

	private String load(String path) throws Exception {
		return mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
	}

	private static List<String> find(String pattern, String text) {
		return Pattern.compile(pattern).matcher(text).results().map(match -> match.group(1)).toList();
	}

	@Test
	void hasItsOwnStyles() throws Exception {
		for (String path : List.of("/", "/offline/startseite")) {
			assertThat(find("<link rel=\"stylesheet\" href=\"([^\"]+)\"", load(path))).satisfiesExactly(
				style -> assertThat(style).contains("/latin-400-"),
				style -> assertThat(style).contains("/latin-600-"),
				style -> assertThat(style).matches("/css/landing" + HASH + "\\.css"));
		}
	}

	@Test
	void hasSmallerPicturesForNarrowWindows() throws Exception {
		List<String> pictures = find("([^\" ,]+) \\d+w", load("/"));
		assertThat(pictures).hasSize(6).allSatisfy(picture -> assertThat(picture).matches("/images/[a-z0-9-]+" + HASH + "\\.webp"));
		for (String picture : pictures) {
			mvc.perform(get(picture)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "max-age=31536000"));
		}
	}

	@Test
	void definesAllTokensThatItUses() throws IOException {
		String style = Files.readString(STATIC.resolve("css/landing.css"));
		String scripts = "";
		for (String script : importedScripts()) {
			scripts += Files.readString(STATIC.resolve("js").resolve(script));
		}
		assertThat(find("(?m)^\\s*(--[a-z0-9-]+):", style)).containsAll(find("var\\((--(?:color|font|space|radius|shadow)-[a-z0-9-]+)", style + scripts));
	}

	/** With another address the browser would load them twice. */
	@Test
	void loadsTheFontsOfItsStylesEarly() throws Exception {
		String page = load("/");
		List<String> fonts = find("<link rel=\"preload\" as=\"font\"[^>]* href=\"([^\"]+)\"", page);
		assertThat(fonts).hasSize(2);
		List<String> styles = find("href=\"(/webjars/[^\"]+\\.css)\"", page);
		for (int i = 0; i < fonts.size(); i++) {
			String font = fonts.get(i);
			String directory = styles.get(i).substring(0, styles.get(i).lastIndexOf('/') + 1);
			assertThat(find("url\\(([^)]+\\.woff2)\\)", load(styles.get(i))))
				.singleElement().satisfies(address -> assertThat(Path.of(directory).resolve(address).normalize()).hasToString(font));
			mvc.perform(get(font)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "max-age=31536000"));
		}
	}

	/** A missing one would be loaded by its plain name, and browsers would not notice its changes. */
	@Test
	void knowsExactlyTheScriptsThatItImports() throws Exception {
		String page = load("/").replace("\\/", "/");
		Set<String> needed = importedScripts();
		needed.remove("landing.js");
		assertThat(find("\"/js/([a-z-]+\\.js)\":\"/js/[a-z-]+" + HASH + "\\.js\"", page)).containsExactlyInAnyOrderElementsOf(needed);
		assertThat(find("<link rel=\"modulepreload\" href=\"/js/([a-z-]+)" + HASH + "\\.js\"", page).stream().map(name -> name + ".js"))
			.containsExactlyInAnyOrderElementsOf(needed);
		assertThat(page).containsSubsequence("type=\"importmap\"", "rel=\"modulepreload\"", "src=\"/js/landing-");
	}

	/** Of landing.js and all that it imports, also indirectly. */
	private static Set<String> importedScripts() throws IOException {
		Set<String> found = new TreeSet<>();
		Deque<String> open = new ArrayDeque<>(List.of("landing.js"));
		while (!open.isEmpty()) {
			String script = open.pop();
			if (found.add(script)) {
				open.addAll(find("(?:from|import)\\s*\\(?\"\\./([^\"]+)\"", Files.readString(STATIC.resolve("js").resolve(script))));
			}
		}
		return found;
	}
}
