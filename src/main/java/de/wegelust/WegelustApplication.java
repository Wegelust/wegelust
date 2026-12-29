package de.wegelust;

import de.wegelust.user.UserCommand;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class WegelustApplication {

	public static void main(String[] args) {
		if (UserCommand.isCommand(args)) {
			System.exit(UserCommand.run(args));
		}
		SpringApplication.run(WegelustApplication.class, args);
	}

}
