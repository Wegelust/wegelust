package de.radtour;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class RadtourApplication {

	public static void main(String[] args) {
		SpringApplication.run(RadtourApplication.class, args);
	}

}
