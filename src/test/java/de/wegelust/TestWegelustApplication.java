package de.wegelust;

import org.springframework.boot.SpringApplication;

public class TestWegelustApplication {

	public static void main(String[] args) {
		SpringApplication.from(WegelustApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
