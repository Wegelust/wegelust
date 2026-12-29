package de.wegelust.picture;

/** The tour or recording a picture belongs to. */
public record PictureOwner(boolean isTour, long id) {

	public static PictureOwner tour(long id) {
		return new PictureOwner(true, id);
	}

	public static PictureOwner recording(long id) {
		return new PictureOwner(false, id);
	}

	String column() {
		return isTour ? "tour_id" : "recording_id";
	}

	public String path() {
		return (isTour ? "/touren/" : "/aufzeichnungen/") + id;
	}
}
