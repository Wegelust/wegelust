package de.wegelust.user;

import de.wegelust.WegelustProperties;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

/** Commands for an admin who can not sign in any longer. They need access to the server and run beside the application. */
public final class UserCommand {

	private static final String PASSWORD_LINK = "passwort-link";
	private static final String RESET_PASSKEYS = "passkeys-entfernen";

	private UserCommand() {
	}

	public static boolean isCommand(String[] args) {
		return args.length > 0 && List.of(PASSWORD_LINK, RESET_PASSKEYS).contains(args[0]);
	}

	/** Returns the exit status. */
	public static int run(String[] args) {
		if (args.length < 2) {
			System.err.println("Es fehlt der Benutzername: " + args[0] + " BENUTZERNAME");
			return 1;
		}
		try (ConfigurableApplicationContext context = new SpringApplicationBuilder(Beans.class)
			.web(WebApplicationType.NONE).bannerMode(Banner.Mode.OFF).logStartupInfo(false)
			.properties("logging.level.root=warn", "spring.docker.compose.enabled=false").run()) {
			execute(context, args[0], args[1]);
			return 0;
		} catch (AccountException e) {
			System.err.println(e.getMessage());
			return 1;
		}
	}

	private static void execute(ConfigurableApplicationContext context, String command, String username) {
		AccountService accounts = context.getBean(AccountService.class);
		if (command.equals(PASSWORD_LINK)) {
			String link = accounts.createPasswordLink(username);
			System.out.println("Link für ein neues Passwort, gültig für 24 Stunden:");
			System.out.println(link);
			return;
		}
		String name = accounts.find(username).username();
		context.getBean(Passkeys.class).removeAll(name);
		accounts.endSessions(name);
		System.out.println("Alle Passkeys von " + name + " sind entfernt. Ein Admin richtet beim nächsten Anmelden einen neuen ein.");
	}

	/**
	 * Only what the commands need. The whole application would also start imports and updates. Without the annotation for
	 * configurations, because the application would find it.
	 */
	@EnableConfigurationProperties(WegelustProperties.class)
	@ImportAutoConfiguration({DataSourceAutoConfiguration.class, DataSourceTransactionManagerAutoConfiguration.class,
		TransactionAutoConfiguration.class, JdbcTemplateAutoConfiguration.class, JdbcClientAutoConfiguration.class})
	@Import({UserRepository.class, OneTimeLinkRepository.class, UserSessions.class, AccountService.class, Passkeys.class})
	static class Beans {

		@Bean
		PasswordEncoder passwordEncoder() {
			return new BCryptPasswordEncoder(12);
		}
	}
}
