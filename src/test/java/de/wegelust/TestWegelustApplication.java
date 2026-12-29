package de.wegelust;

import org.springframework.boot.SpringApplication;

public class TestWegelustApplication {

	public static void main(String[] args) {
		// The database comes from Testcontainers instead of compose.yaml.
		System.setProperty("spring.docker.compose.enabled", "false");
		SpringApplication.from(WegelustApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
