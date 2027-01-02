package de.wegelust.user;

import de.wegelust.WegelustProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.util.unit.DataSize;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RequestLimitTest {

	private final RequestLimit limit = new RequestLimit(properties());

	private static WegelustProperties properties() {
		WegelustProperties properties = mock(WegelustProperties.class);
		when(properties.users()).thenReturn(new WegelustProperties.Users(DataSize.ofGigabytes(1), 5, 2));
		return properties;
	}

	private int request(String path, String address) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
		request.setRemoteAddr(address);
		MockHttpServletResponse response = new MockHttpServletResponse();
		limit.doFilter(request, response, new MockFilterChain());
		return response.getStatus();
	}

	@Test
	void slowsDownASingleAddress() throws Exception {
		for (int i = 0; i < 5; i++) {
			assertThat(request("/api/tours", "192.0.2.1")).isEqualTo(200);
		}
		assertThat(request("/api/tours", "192.0.2.1")).isEqualTo(429);
		assertThat(request("/js/planner.js", "192.0.2.1")).isEqualTo(200);
		assertThat(request("/api/tours", "192.0.2.2")).isEqualTo(200);
	}

	@Test
	void isStricterForPasswordsAndLinks() throws Exception {
		assertThat(request("/anmelden", "2001:db8::1")).isEqualTo(200);
		assertThat(request("/%61nmelden", "2001:db8::2")).isEqualTo(200);
		assertThat(request("/passwort/abc", "2001:db8::3")).isEqualTo(429);
		assertThat(request("/", "2001:db8::3")).isEqualTo(200);
		assertThat(request("/anmelden", "2001:db8:0:1::1")).isEqualTo(200);
	}

	@Test
	void networksOfTheSameCustomerCountTogetherAsWell() throws Exception {
		for (int i = 0; i < 2 * RequestLimit.LARGE_NETWORK; i++) {
			assertThat(request("/demo", "2001:db8:1:" + i + "::1")).isEqualTo(200);
		}
		assertThat(request("/demo", "2001:db8:1:ff::1")).isEqualTo(429);
		assertThat(request("/", "2001:db8:1:ff::1")).isEqualTo(200);
		assertThat(request("/demo", "2001:db8:2::1")).isEqualTo(200);
	}
}
