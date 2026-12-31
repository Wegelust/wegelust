package de.wegelust.user;

import de.wegelust.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** With the settings of deploy/compose.yaml. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
	properties = {"management.server.port=0", "management.endpoints.web.exposure.include=health,prometheus"})
@AutoConfigureMetrics
@Import(TestcontainersConfiguration.class)
class MetricsTest {

	@Value("${local.server.port}")
	private int port;
	@Value("${local.management.port}")
	private int managementPort;

	@Test
	void metricsAreOnlyOnTheirOwnPort() throws Exception {
		HttpResponse<String> metrics = get(managementPort, "/actuator/prometheus");
		assertThat(metrics.statusCode()).isEqualTo(200);
		assertThat(metrics.body()).contains("jvm_memory_used_bytes", "hikaricp_connections_active", "wegelust_planned_legs_total");
		assertThat(get(managementPort, "/actuator/health").statusCode()).isEqualTo(200);
		assertThat(get(managementPort, "/actuator/env").statusCode()).isNotEqualTo(200);

		assertThat(get(port, "/actuator/prometheus").statusCode()).isEqualTo(404);
	}

	@Test
	void addressesInMetricsDoNotContainTokens() throws Exception {
		get(port, "/einladung/geheim");
		assertThat(get(managementPort, "/actuator/prometheus").body())
			.contains("uri=\"/einladung/{token}\"")
			.doesNotContain("geheim");
	}

	private static HttpResponse<String> get(int port, String path) throws IOException, InterruptedException {
		try (HttpClient client = HttpClient.newHttpClient()) {
			return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
				HttpResponse.BodyHandlers.ofString());
		}
	}
}
