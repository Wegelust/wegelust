package de.wegelust.web;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;

/**
 * What Wegelust has been built from. Both are parameters of the Maven build, empty if they were not given.
 *
 * @param commit hash, shortened if necessary
 * @param time   when the commit was created or changed the last time
 */
@ConfigurationProperties("wegelust.version")
public record Version(@Nullable String commit, @Nullable Instant time) {

	private static final int COMMIT_LENGTH = 8;

	public Version {
		// the deployment builds with the full one
		if (commit != null && commit.length() > COMMIT_LENGTH) {
			commit = commit.substring(0, COMMIT_LENGTH);
		}
	}

	public boolean isKnown() {
		return commit != null && !commit.isBlank();
	}

	/**
	 * While developing nobody sets the parameters, the version is the current commit then. A packaged application does
	 * not ask Git, because it may have been built from another commit.
	 */
	Version orHead() {
		try {
			Path classes = Path.of(Version.class.getProtectionDomain().getCodeSource().getLocation().toURI());
			return isKnown() || !Files.isDirectory(classes) ? this : head(classes);
		} catch (IOException | URISyntaxException | RuntimeException e) {
			// packaged, or there is no Git
			return this;
		}
	}

	private Version head(Path directory) throws IOException {
		Process git = new ProcessBuilder("git", "log", "-1", "--format=%h %cI").directory(directory.toFile())
			.redirectError(ProcessBuilder.Redirect.DISCARD).start();
		String[] head = new String(git.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim().split(" ");
		return head.length == 2 ? new Version(head[0], OffsetDateTime.parse(head[1]).toInstant()) : this;
	}
}
