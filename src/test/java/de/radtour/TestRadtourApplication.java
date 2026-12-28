package de.radtour;

import org.springframework.boot.SpringApplication;

public class TestRadtourApplication {

	public static void main(String[] args) {
		SpringApplication.from(RadtourApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
