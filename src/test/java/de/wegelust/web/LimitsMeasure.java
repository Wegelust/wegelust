package de.wegelust.web;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.geo.*;
import de.wegelust.poi.*;
import de.wegelust.user.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import java.util.*;
import java.util.stream.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LimitsMeasure {
	@Autowired MockMvc mvc;

	void send(String path, String body) throws Exception {
		long t = System.nanoTime();
		int s = mvc.perform(post(path).with(user(new SignedInUser(1, "a", Role.USER, false, null))).with(csrf())
			.contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
		System.out.printf("MEASURE %s %.2f MB -> %d in %d ms%n", path, body.length() / 1e6, s, (System.nanoTime() - t) / 1_000_000);
	}

	static String repeat(String element, double mb) {
		return String.join(",", Collections.nCopies((int) (mb * 1e6 / (element.length() + 1)), element));
	}

	@Test
	void validation() throws Exception {
		send("/api/routes", "{}");
		for (String mb : System.getProperty("mb", "0.1,0.2,0.4").split(",")) {
			double size = Double.parseDouble(mb);
			send("/api/routes", "{\"mode\":\"A_TO_B\",\"profile\":\"ROAD_QUIET\",\"waypoints\":[" + repeat("{\"lon\":999,\"lat\":0}", size) + "]}");
			send("/api/pois/nights", "{\"coordinates\":[[8,49],[8,49.1]],\"nights\":[" + repeat("null", size) + "]}");
		}
	}

}
