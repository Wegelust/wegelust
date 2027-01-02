package de.wegelust.web;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.geocoding.Geocoder;
import de.wegelust.habit.FrequentPlaces;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Which requests the {@link WorkLimit} is for, and what somebody gets to see who has to try again. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LimitedRequestsTest {

	private static final SignedInUser ANNA = new SignedInUser(1, "anna", Role.USER, false, null);
	private static final SignedInUser DEMO = new SignedInUser(2, "demo", Role.DEMO, false, null);

	@Autowired
	private MockMvc mvc;
	@MockitoBean
	private WorkLimit limit;

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
		POST | /api/pois/supplies    | {"coordinates": [[8, 49], [8, 49.1]], "types": ["BAKERY"]}
		POST | /api/pois/lodgings    | {"coordinates": [[8, 49], [8, 49.1]], "types": ["HOTEL"]}
		POST | /api/pois/nights      | {"coordinates": [[8, 49], [8, 49.1]], "nights": []}
		POST | /api/pois/area        | {"west": 8, "south": 49, "east": 9, "north": 50, "center": [8, 49], "types": ["HOTEL"]}
		POST | /api/places           | {"text": "Karlsruhe", "lon": 8, "lat": 49, "zoom": 10}
		GET  | /api/places/frequent  | {}
		POST | /api/ride-advice      | {"ride": {"coordinates": [[8, 49], [8, 49.1]], "speed": 20, "days": []}, "stops": [], "places": []}
		POST | /api/weather-area     | {"coordinates": [[8, 49], [8, 49.1]], "speed": 20, "days": []}
		""")
	void tellWhenThereIsTooMuchToDo(String method, String path, String body) throws Exception {
		when(limit.run(any(), any(), any())).thenThrow(new TooBusyException("Gerade nicht."));

		mvc.perform(request(HttpMethod.valueOf(method), path).with(user(ANNA)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.detail").value("Gerade nicht."));
	}

	@Test
	void allVisitorsOfTheDemoTogetherMaySearchSoManyPlacesPerMinute() {
		PlaceApiController controller = new PlaceApiController(mock(Geocoder.class), mock(FrequentPlaces.class), new WorkLimit());
		PlaceApiController.PlaceRequest request = new PlaceApiController.PlaceRequest("Karlsruhe", 8, 49, 10);
		for (int i = 0; i < PlaceApiController.MAX_DEMO_PER_MINUTE; i++) {
			assertThat(controller.search(DEMO, new MockHttpSession(), request)).isEmpty();
		}
		assertThatThrownBy(() -> controller.search(DEMO, new MockHttpSession(), request))
			.isInstanceOf(TooBusyException.class).hasMessageContaining("Testkonto");
		assertThat(controller.search(ANNA, new MockHttpSession(), request)).isEmpty();
	}
}
