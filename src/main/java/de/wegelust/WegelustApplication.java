package de.wegelust;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class WegelustApplication {

	public static void main(String[] args) {
		SpringApplication.run(WegelustApplication.class, args);
	}

}
