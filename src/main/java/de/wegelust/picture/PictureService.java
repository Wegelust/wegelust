package de.wegelust.picture;

import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.gpx.StorageFullException;
import de.wegelust.gpx.StorageUsage;
import de.wegelust.recording.RecordingRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Semaphore;

@Service
public class PictureService {

	private final PictureRepository pictures;
	private final RecordingRepository recordings;
	private final StorageUsage storage;
	private final ZoneId timeZone;
	/** Pictures need a lot of memory while they are reduced. */
	private final Semaphore reducing = new Semaphore(2);

	PictureService(PictureRepository pictures, RecordingRepository recordings, StorageUsage storage, WegelustProperties properties) {
		this.pictures = pictures;
		this.recordings = recordings;
		this.storage = storage;
		this.timeZone = properties.timeZone();
	}

	/**
	 * The owner has to belong to the user.
	 *
	 * @throws PictureException     if the file is not a readable picture
	 * @throws StorageFullException if there is no space left
	 */
	public void add(long userId, PictureOwner owner, Source source, byte[] file) {
		String hash = hash(file);
		// a deleted one only comes back if the user wants that
		if (source == Source.KOMOOT && pictures.findHashes(userId, owner).contains(hash)) {
			return;
		}
		PhotoFile photo;
		reducing.acquireUninterruptibly();
		try {
			photo = PhotoFile.read(file, timeZone);
		} finally {
			reducing.release();
		}
		if (!storage.fits(userId, photo.content().length + photo.thumbnail().length)) {
			throw new StorageFullException();
		}
		pictures.insert(userId, owner, source, hash, photo,
			source == Source.KOMOOT ? passingTime(userId, owner, photo.position()) : photo.takenAt());
	}

	/** The time in files of Komoot is probably that of the upload, long after the ride. */
	private @Nullable Instant passingTime(long userId, PictureOwner owner, @Nullable Coordinate position) {
		return owner.kind() != PictureOwner.Kind.RECORDING || position == null ? null : recordings.findById(userId, owner.id())
			.map(ride -> PassingTime.of(position, ride.coordinates(), ride.times())).orElse(null);
	}

	/** In the order of the line, those without a position at the end. Without a line in the order in which they have been added. */
	public List<Picture> find(long userId, PictureOwner owner, List<Coordinate> line) {
		if (line.isEmpty()) {
			return pictures.find(userId, owner);
		}
		double[] distances = Geo.cumulativeDistances(line);
		return pictures.find(userId, owner).stream()
			.map(picture -> new Located(picture, along(picture, line, distances)))
			.sorted(Comparator.comparingDouble(Located::along)
				.thenComparing(located -> located.picture().takenAt(), Comparator.nullsLast(Comparator.naturalOrder())))
			.map(Located::picture)
			.toList();
	}

	private static double along(Picture picture, List<Coordinate> line, double[] distances) {
		return picture.lon() == null || picture.lat() == null ? Double.MAX_VALUE
			: Geo.project(new Coordinate(picture.lon(), picture.lat()), line, distances).along();
	}

	/** SHA-256 of the files that do not have to be sent again. */
	public Set<String> findHashes(long userId, PictureOwner owner) {
		return pictures.findHashes(userId, owner);
	}

	/** A JPEG file. */
	public Optional<byte[]> findContent(long userId, long id, boolean thumbnail) {
		return pictures.findContent(userId, id, thumbnail);
	}

	/** @return what it belonged to, empty if there is no such picture */
	public Optional<PictureOwner> delete(long userId, long id) {
		return pictures.delete(userId, id);
	}

	private static String hash(byte[] content) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	public enum Source {
		UPLOAD, KOMOOT
	}

	private record Located(Picture picture, double along) {
	}
}
