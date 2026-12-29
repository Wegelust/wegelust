package de.wegelust.web;

import de.wegelust.WegelustProperties;
import org.springframework.stereotype.Component;

/** Complete addresses for the templates. Messengers do not find the image of a page with only its path. */
@Component("site")
public class Site {

	private final String origin;

	Site(WegelustProperties properties) {
		// the paths already begin with that of the application
		this.origin = properties.baseUrl().resolve("/").toString().replaceFirst("/$", "");
	}

	public String address(String path) {
		return origin + path;
	}
}
