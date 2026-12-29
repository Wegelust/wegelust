package de.wegelust.picture;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class PhotoFileTest {

	private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

	@Test
	void reducesPhotosAndReadsWhereAndWhenTheyWereTaken() throws IOException {
		PhotoFile photo = PhotoFile.read(Photos.jpeg(4000, 3000, 1, "2026:05:01 12:00:00", 49.5, 8.25), BERLIN);

		assertThat(photo.width()).isEqualTo(1600);
		assertThat(photo.height()).isEqualTo(1200);
		assertThat(read(photo.content()).getWidth()).isEqualTo(1600);
		assertThat(read(photo.thumbnail()).getWidth()).isEqualTo(320);
		assertThat(photo.position().lat()).isCloseTo(49.5, within(1e-5));
		assertThat(photo.position().lon()).isCloseTo(8.25, within(1e-5));
		assertThat(photo.takenAt()).isEqualTo(Instant.parse("2026-05-01T10:00:00Z"));
		assertThat(new String(photo.content(), StandardCharsets.ISO_8859_1)).doesNotContain("Exif", "2026:05:01");
	}

	/** Phones store the picture as the sensor sees it, and how they were held. */
	@Test
	void turnsPhotosUpright() throws IOException {
		PhotoFile right = PhotoFile.read(Photos.jpeg(400, 200, 6, "2026:05:01 12:00:00", 49.5, 8.25), BERLIN);
		assertThat(right.width()).isEqualTo(200);
		assertThat(right.height()).isEqualTo(400);
		assertThat(isRed(right, 100, 50)).isTrue();
		assertThat(isRed(right, 100, 350)).isFalse();

		assertThat(isRed(PhotoFile.read(Photos.jpeg(400, 200, 8, "2026:05:01 12:00:00", 49.5, 8.25), BERLIN), 100, 50)).isFalse();
		assertThat(isRed(PhotoFile.read(Photos.jpeg(400, 200, 3, "2026:05:01 12:00:00", 49.5, 8.25), BERLIN), 50, 100)).isFalse();
	}

	@Test
	void acceptsPicturesWithoutInformation() {
		PhotoFile photo = PhotoFile.read(Photos.plain(300, 200, "png"), BERLIN);
		assertThat(photo.width()).isEqualTo(300);
		assertThat(photo.position()).isNull();
		assertThat(photo.takenAt()).isNull();
	}

	@Test
	void rejectsOtherFiles() {
		assertThatThrownBy(() -> PhotoFile.read("<svg/>".getBytes(), BERLIN)).isInstanceOf(PictureException.class);
		assertThatThrownBy(() -> PhotoFile.read(Photos.plain(30, 20, "gif"), BERLIN)).isInstanceOf(PictureException.class);
		assertThatThrownBy(() -> PhotoFile.read(new byte[0], BERLIN)).isInstanceOf(PictureException.class);
	}

	private static BufferedImage read(byte[] content) throws IOException {
		return ImageIO.read(new ByteArrayInputStream(content));
	}

	private static boolean isRed(PhotoFile photo, int x, int y) throws IOException {
		Color color = new Color(read(photo.content()).getRGB(x, y));
		return color.getRed() > color.getBlue();
	}
}
