package de.wegelust.web;

import org.hibernate.validator.HibernateValidatorConfiguration;
import org.springframework.boot.validation.autoconfigure.ValidationConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ValidationConfiguration {

	/**
	 * Ends at the first problem. Otherwise a list that is much too long would still be checked until its end. Nobody gets to see
	 * what exactly is wrong with a request, the pages only send valid ones.
	 */
	@Bean
	ValidationConfigurationCustomizer endAtFirstProblem() {
		return configuration -> {
			if (configuration instanceof HibernateValidatorConfiguration hibernate) {
				hibernate.failFast(true);
			}
		};
	}
}
