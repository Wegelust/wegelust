package de.wegelust.web;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class VersionTest {

	@Test
	void keepsTheVersionOfTheBuild() {
		Version version = new Version("abc1234", Instant.parse("2026-12-29T10:00:00Z"));

		assertThat(version.orHead()).isEqualTo(version);
	}

	@Test
	void shortensTheCommit() {
		assertThat(new Version("d901873aaaabbbbccccddddeeeeffff000011112", null).commit()).isEqualTo("d901873a");
		assertThat(new Version(null, null).isKnown()).isFalse();
	}

	@Test
	void isTheCurrentCommitWhileDeveloping() {
		assumeTrue(Files.exists(Path.of(".git")));

		Version version = new Version("", null).orHead();

		assertThat(version.commit()).matches("[0-9a-f]{7,}");
		assertThat(version.time()).isNotNull();
	}
}
