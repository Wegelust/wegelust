package de.wegelust.share;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

/**
 * A public link to a tour or a ride. Whoever knows the token can look at it without an account.
 *
 * @param tourId      null if it is a ride
 * @param recordingId null if it is a planned tour
 */
public record Share(String token, long userId, @Nullable Long tourId, @Nullable Long recordingId, boolean showStart, boolean showEnd,
					boolean showPictures, Instant createdAt) {

	public String path() {
		return path(token);
	}

	static String path(String token) {
		return "/geteilt/" + token;
	}

	public Options options() {
		return new Options(showStart, showEnd, showPictures);
	}

	/** What the owner decides. Whatever is not mentioned stays hidden. */
	public record Options(boolean showStart, boolean showEnd, boolean showPictures) {

		public static final Options DEFAULTS = new Options(false, false, false);
	}

	/** What is shared. */
	public record Target(boolean isTour, long id) {

		public static Target tour(long id) {
			return new Target(true, id);
		}

		public static Target recording(long id) {
			return new Target(false, id);
		}

		String column() {
			return isTour ? "tour_id" : "recording_id";
		}

		public String path() {
			return (isTour ? "/touren/" : "/aufzeichnungen/") + id;
		}
	}
}
