package de.wegelust.garmin;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecretBoxTest {

	private static final String KEY = "0123456789abcdef0123456789abcdef";

	private final SecretBox box = new SecretBox(KEY);

	@Test
	void onlyTheOwnerCanReadIt() {
		byte[] encrypted = box.encrypt("geheim", "anna");

		assertThat(new String(encrypted, StandardCharsets.ISO_8859_1)).doesNotContain("geheim");
		assertThat(box.encrypt("geheim", "anna")).isNotEqualTo(encrypted);
		assertThat(box.decrypt(encrypted, "anna")).hasValue("geheim");
		assertThat(box.decrypt(encrypted, "ben")).isEmpty();
		assertThat(new SecretBox(KEY + "x").decrypt(encrypted, "anna")).isEmpty();
	}

	@Test
	void needsALongKey() {
		assertThatThrownBy(() -> new SecretBox("short")).isInstanceOf(IllegalArgumentException.class);
	}
}
