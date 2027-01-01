package de.wegelust.importing;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.fit.FitFiles;
import de.wegelust.fit.FitBodyData;
import de.wegelust.geo.Coordinate;
import de.wegelust.gpx.Gpx;
import de.wegelust.importing.ImportService.ImportResult;
import de.wegelust.importing.ImportService.ImportType;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.recording.RecordingSummary;
import de.wegelust.routing.Bike;
import de.wegelust.user.Role;
import de.wegelust.user.UserRepository;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.simple.JdbcClient;

import javax.sql.DataSource;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The same ride may come from several devices and services. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SameRideImportTest {

	private static final Instant START = Instant.parse("2026-05-01T10:00:00Z");

	@Autowired
	private ImportService service;
	@Autowired
	private RecordingRepository recordings;
	@Autowired
	private UserRepository users;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private DataSource dataSource;

	private long anna;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, tour, recording cascade").update();
		anna = users.insert("anna", "", Role.USER);
	}

	/** One point each minute, about 220 m apart. */
	private static List<Coordinate> line(int minutes, double lon) {
		return IntStream.rangeClosed(0, minutes).mapToObj(i -> new Coordinate(lon, 49 + i * 0.002, 100.0)).toList();
	}

	private static byte[] fit(Instant start, int minutes, double lon) {
		return FitFiles.ride(start, 60, line(minutes, lon));
	}

	private static byte[] gpx(Instant start, int minutes, double lon) {
		return Gpx.write("Komoot", line(minutes, lon), IntStream.rangeClosed(0, minutes).mapToObj(i -> start.plusSeconds(60L * i)).toList(),
			List.of());
	}

	private ImportResult importRide(String fileName, byte[] content) {
		return importRide(anna, fileName, content);
	}

	private ImportResult importRide(long user, String fileName, byte[] content) {
		return service.importFiles(user, List.of(
			new Upload(fileName, content.length, new ByteArrayResource(content), ImportType.RIDDEN, Bike.ROAD)), null);
	}

	private RecordingSummary onlyRide() {
		List<RecordingSummary> rides = recordings.findAll(anna);
		assertThat(rides).hasSize(1);
		return rides.getFirst();
	}

	@Test
	void importsAZipFileOfGarminConnect() throws IOException {
		byte[] fit = fit(START, 60, 8);
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(output)) {
			zip.putNextEntry(new ZipEntry("123_ACTIVITY.fit"));
			zip.write(fit);
		}
		assertThat(importRide("123.zip", output.toByteArray()).recordings()).hasSize(1);

		RecordingSummary ride = onlyRide();
		assertThat(ride.name()).isEqualTo("Fahrt vom 01.05.2026");
		assertThat(ride.startedAt().toInstant()).isEqualTo(START);
		assertThat(recordings.findFit(anna, ride.id())).hasValue(fit);
		assertThat(recordings.findGpx(anna, ride.id())).isEmpty();
	}

	@Test
	void neverStoresDataAboutTheBody() {
		importRide("Albtal.fit", FitFiles.withBodyData(142));
		assertThat(recordings.findFit(anna, onlyRide().id())).hasValue(FitBodyData.remove(FitFiles.withBodyData(142)));
	}

	@Test
	void theMigrationRemovesItFromStoredFiles() throws Exception {
		importRide("Albtal.fit", fit(START, 60, 8));
		importRide("Murgtal.gpx", gpx(START.plusSeconds(86_400), 60, 8));
		String gpx = new String(gpx(START, 2, 8), StandardCharsets.UTF_8);
		jdbc.sql("update recording set fit = :fit where fit is not null").param("fit", FitFiles.withBodyData(142)).update();
		jdbc.sql("update recording set gpx = :gpx where gpx is not null")
			.param("gpx", gpx.replaceFirst("</trkpt>", "<extensions><hr>142</hr></extensions></trkpt>").getBytes(StandardCharsets.UTF_8)).update();

		try (Connection connection = dataSource.getConnection()) {
			Context context = mock();
			when(context.getConnection()).thenReturn(connection);
			new V37__Remove_body_data().migrate(context);
		}

		assertThat(jdbc.sql("select fit from recording where fit is not null").query((rs, _) -> rs.getBytes(1)).single())
			.isEqualTo(FitBodyData.remove(FitFiles.withBodyData(142)));
		assertThat(new String(jdbc.sql("select gpx from recording where gpx is not null").query((rs, _) -> rs.getBytes(1)).single(),
			StandardCharsets.UTF_8)).contains("<trkpt").doesNotContain("142");
		assertThat(jdbc.sql("select count(*) from flyway_schema_history where version = '37' and success").query(Long.class).single()).isOne();
	}

	@Test
	void keepsTheNameOfAFileThatHasOne() {
		importRide("Albtal.fit", fit(START, 60, 8));
		assertThat(onlyRide().name()).isEqualTo("Albtal");
	}

	@Test
	void rejectsZipFilesWithoutOneRide() throws IOException {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(output)) {
			zip.putNextEntry(new ZipEntry("a.fit"));
			zip.write(fit(START, 60, 8));
			zip.putNextEntry(new ZipEntry("b.fit"));
			zip.write(fit(START, 60, 8));
		}
		assertThat(importRide("two.zip", output.toByteArray()).failed()).containsExactly("two.zip");
	}

	@Test
	void theOriginalReplacesTheTrackButNotTheNameAndTheBike() {
		importRide("komoot.gpx", gpx(START.plusSeconds(60), 58, 8.001));
		long id = onlyRide().id();
		recordings.rename(anna, id, "Feierabend");
		recordings.changeBike(anna, id, Bike.GRAVEL);

		ImportResult result = importRide("1.fit", fit(START, 60, 8));

		assertThat(result.replaced()).isEqualTo(1);
		assertThat(result.recordings()).isEmpty();
		assertThat(onlyRide().id()).isEqualTo(id);
		assertThat(onlyRide().name()).isEqualTo("Feierabend");
		assertThat(onlyRide().bike()).isEqualTo(Bike.GRAVEL);
		assertThat(onlyRide().startedAt().toInstant()).isEqualTo(START);
		assertThat(recordings.findFit(anna, id)).isPresent();
		assertThat(recordings.findGpx(anna, id)).isEmpty();
	}

	@Test
	void theOrderDoesNotMatter() {
		importRide("1.fit", fit(START, 60, 8));
		assertThat(importRide("komoot.gpx", gpx(START.plusSeconds(60), 58, 8.001)).duplicates()).isEqualTo(1);
		assertThat(recordings.findFit(anna, onlyRide().id())).isPresent();
	}

	@Test
	void aMuchLongerTrackWins() {
		importRide("1.fit", fit(START, 60, 8));
		assertThat(importRide("watch.gpx", gpx(START, 120, 8.001)).replaced()).isEqualTo(1);
		assertThat(importRide("1.fit", fit(START, 60, 8)).duplicates()).isEqualTo(1);
		assertThat(onlyRide().distanceMeters()).isGreaterThan(20_000);
	}

	@Test
	void aRideWithSeveralPartsReplacesNoneOfThem() {
		importRide("1.fit", fit(START, 60, 8));
		importRide("2.fit", FitFiles.ride(START.plusSeconds(61 * 60), 60, line(121, 8).subList(61, 122)));

		assertThat(importRide("watch.gpx", gpx(START, 121, 8.001)).duplicates()).isEqualTo(1);
		assertThat(recordings.findAll(anna)).hasSize(2);
	}

	@Test
	void otherRidesAreKept() {
		importRide("1.fit", fit(START, 60, 8));
		// the next day, just after it, and somewhere else because the clock of the device was wrong
		importRide("2.fit", fit(START.plusSeconds(86_400), 60, 8));
		importRide("3.fit", fit(START.plusSeconds(55 * 60), 60, 8));
		importRide("4.fit", fit(START, 60, 9));
		assertThat(recordings.findAll(anna)).hasSize(4);

		// the same ride of somebody else
		long ben = users.insert("ben", "", Role.USER);
		importRide(ben, "1.fit", fit(START, 60, 8));
		assertThat(recordings.findAll(ben)).hasSize(1);
	}
}
