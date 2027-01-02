package de.wegelust.web;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.MethodArgumentNotValidException;

import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Checking a request must not take longer the more is wrong with it. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ValidationTest {

	private static final SignedInUser ANNA = new SignedInUser(1, "anna", Role.USER, false, null);

	@Autowired
	private MockMvc mvc;

	/** As many as are allowed, and more. */
	@ParameterizedTest
	@ValueSource(ints = {300, 1000})
	void endsAtTheFirstProblem(int count) throws Exception {
		String waypoints = many("{\"lon\": 999, \"lat\": 999}", count);
		String places = many("{\"id\": \"\", \"lon\": 999, \"lat\": 999}", count);
		String stops = many("{\"types\": [], \"meters\": -1}", count);
		assertOneProblem("/api/routes", "{\"waypoints\": " + waypoints + "}");
		assertOneProblem("/api/tours", "{\"name\": \"\", \"waypoints\": " + waypoints + ", \"pois\": " + places + ", \"waypointPois\": " + places + "}");
		assertOneProblem("/api/alternatives", "{\"waypoints\": " + waypoints + ", \"fromMeters\": 0, \"toMeters\": 1}");
		assertOneProblem("/api/suggestions", """
			{"distanceMeters": 0, "distanceToleranceMeters": 0, "ascentToleranceMeters": 0, "stops": %s}""".formatted(stops));
		assertOneProblem("/api/pois/nights", """
			{"coordinates": [], "nights": %s}""".formatted(many("{\"distanceFromStart\": -1, \"lon\": 999, \"lat\": 999}", count)));
	}

	@Test
	void refusesMissingNightsWhileReading() throws Exception {
		assertThat(problem("/api/pois/nights", "{\"coordinates\": [[8, 49], [8, 49.1]], \"nights\": [null, null]}"))
			.isInstanceOf(HttpMessageNotReadableException.class);
	}

	private static String many(String element, int count) {
		return Collections.nCopies(count, element).toString();
	}

	private void assertOneProblem(String path, String body) throws Exception {
		assertThat(problem(path, body)).as(path).isInstanceOfSatisfying(MethodArgumentNotValidException.class,
			problem -> assertThat(problem.getErrorCount()).isEqualTo(1));
	}

	private Exception problem(String path, String body) throws Exception {
		return mvc.perform(post(path).with(user(ANNA)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isBadRequest()).andReturn().getResolvedException();
	}
}
