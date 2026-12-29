package de.wegelust.map;

import java.time.LocalDate;

/** The API key of Esri. Browsers need it as well, so it is no secret. Esri only accepts it from the address of Wegelust. */
public record MapKey(String apiKey, LocalDate expiresOn) {

	/** Enough to recognize it. */
	public String shortened() {
		return apiKey.substring(0, 6) + "…" + apiKey.substring(apiKey.length() - 4);
	}
}
