package de.wegelust.picture;

/** What a picture belongs to. */
public record PictureOwner(Kind kind, long id) {

	public enum Kind {
		TOUR("tour_id", "/touren/"), RECORDING("recording_id", "/aufzeichnungen/"), HIGHLIGHT("highlight_id", "/highlights#");

		private final String column;
		private final String path;

		Kind(String column, String path) {
			this.column = column;
			this.path = path;
		}
	}

	public static PictureOwner tour(long id) {
		return new PictureOwner(Kind.TOUR, id);
	}

	public static PictureOwner recording(long id) {
		return new PictureOwner(Kind.RECORDING, id);
	}

	public static PictureOwner highlight(long id) {
		return new PictureOwner(Kind.HIGHLIGHT, id);
	}

	String column() {
		return kind.column;
	}

	public String path() {
		return kind.path + id;
	}
}
