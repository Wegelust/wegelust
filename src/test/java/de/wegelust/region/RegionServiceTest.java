package de.wegelust.region;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import de.wegelust.TestcontainersConfiguration;
import de.wegelust.geo.Area;
import de.wegelust.geo.Coordinate;
import de.wegelust.poi.PoiCoverage;
import de.wegelust.poi.PoiProvider;
import de.wegelust.poi.PoiProvider.Place;
import de.wegelust.poi.PoiType;
import de.wegelust.region.Region.State;
import de.wegelust.trail.TrailCoverage;
import de.wegelust.trail.TrailService;
import de.wegelust.trail.TrailWay;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionOperations;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** Imports from a server and with an osmium that only pretend to be the real ones. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RegionServiceTest {

	private static final List<Coordinate> LINE = List.of(new Coordinate(8.1, 49.1), new Coordinate(8.2, 49.2));

	/** The extract already consists of the features that osmium would export. */
	private static final String OSMIUM = """
		case "$1" in
		fileinfo) echo 2026-12-28T21:20:00Z ;;
		tags-filter) cp "$6" "$5"; if grep -q broken "$6"; then echo "PBF error" >&2; exit 1; fi ;;
		export) cat "$9" ;;
		esac
		""";

	private static final Map<String, byte[]> FILES = new ConcurrentHashMap<>();
	private static HttpServer server;
	/** The first answer ends after so many bytes, as if the connection was lost. */
	private static int interruptedAfter;
	/** The first answer with an extract stops after a few bytes, but the connection stays open. */
	private static volatile boolean stalls;

	@TempDir
	private static Path directory;

	@Autowired
	private RegionService service;
	@Autowired
	private PoiProvider places;
	@Autowired
	private TrailService trails;
	@Autowired
	private TrailCoverage trailCoverage;
	@Autowired
	private PoiCoverage coverage;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private TransactionOperations transactions;

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", RegionServiceTest::answer);
		server.start();
		Path script = Files.writeString(directory.resolve("osmium.sh"), OSMIUM);
		registry.add("wegelust.places.geofabrik-url", RegionServiceTest::url);
		registry.add("wegelust.places.directory", () -> directory.resolve("work"));
		registry.add("wegelust.places.reserve", () -> "1MB");
		registry.add("wegelust.places.retry-delay", () -> "10ms");
		registry.add("wegelust.places.stall-timeout", () -> "2s");
		registry.add("wegelust.places.osmium", () -> "sh," + script);
	}

	private static String url() {
		return "http://127.0.0.1:" + server.getAddress().getPort();
	}

	private static void answer(HttpExchange exchange) throws IOException {
		byte[] file = FILES.get(exchange.getRequestURI().getPath());
		if (file == null) {
			exchange.sendResponseHeaders(404, -1);
		} else if (exchange.getRequestMethod().equals("HEAD")) {
			exchange.getResponseHeaders().add("Content-Length", String.valueOf(file.length));
			exchange.sendResponseHeaders(200, -1);
		} else {
			String range = exchange.getRequestHeaders().getFirst("Range");
			int from = range == null ? 0 : Integer.parseInt(range.replaceAll("\\D", ""));
			exchange.sendResponseHeaders(range == null ? 200 : 206, file.length - from);
			int end = interruptedAfter > 0 && exchange.getRequestURI().getPath().endsWith(".pbf") ? interruptedAfter : file.length;
			interruptedAfter = end < file.length ? 0 : interruptedAfter;
			if (stalls && exchange.getRequestURI().getPath().endsWith(".pbf")) {
				stalls = false;
				exchange.getResponseBody().write(file, 0, 5);
				exchange.getResponseBody().flush();
				return;
			}
			exchange.getResponseBody().write(file, from, end - from);
			exchange.getResponseBody().flush();
		}
		exchange.close();
	}

	@AfterAll
	static void stopServer() {
		server.stop(0);
	}

	@BeforeEach
	void setUp() {
		service.findAll().forEach(region -> service.remove(region.id()));
		interruptedAfter = 0;
		stalls = false;
		FILES.clear();
		FILES.put("/index-v1-nogeom.json", """
			{"features": [
			 {"properties": {"id": "europe", "name": "Europe"}},
			 {"properties": {"id": "north", "name": "North", "parent": "europe", "urls": {"pbf": "%1$s/north.pbf", "poly": "%1$s/north.poly"}}},
			 {"properties": {"id": "south", "name": "South", "parent": "europe", "urls": {"pbf": "%1$s/south.pbf", "poly": "%1$s/south.poly"}}},
			 {"properties": {"id": "elsewhere", "name": "X", "urls": {"pbf": "https://other.example/x.pbf", "poly": "https://other.example/x.poly"}}}]}"""
			.formatted(url()).getBytes(StandardCharsets.UTF_8));
		extract("north", bakery(1, "Backstube", 8.1), bakery(2, "Am Rand", 8.2));
		extract("south", bakery(2, "Am Rand", 8.2), bakery(3, "Mühle", 8.15));
	}

	private static void extract(String region, String... features) {
		byte[] content = String.join("\n", features).getBytes(StandardCharsets.UTF_8);
		FILES.put("/" + region + ".pbf", content);
		FILES.put("/" + region + ".pbf.md5", (md5(content) + "  " + region + ".pbf\n").getBytes(StandardCharsets.UTF_8));
		FILES.put("/" + region + ".poly", OutlineTest.POLY.getBytes(StandardCharsets.UTF_8));
	}

	private static String md5(byte[] content) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(content));
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static String bakery(int id, String name, double lon) {
		return """
			{"geometry":{"type":"Point","coordinates":[%s,49.15]},"properties":{"@type":"node","@id":%d,"shop":"bakery","name":"%s"}}"""
			.formatted(lon, id, name);
	}

	private void request(String... regions) throws InterruptedException {
		for (String region : regions) {
			service.request(region);
		}
		long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
		while (service.findAll().stream().anyMatch(region -> Set.of(State.WAITING, State.RUNNING).contains(region.state()))
			|| service.progress().isPresent()) {
			assertThat(System.nanoTime()).as("import takes too long").isLessThan(deadline);
			Thread.sleep(20);
		}
	}

	private List<String> found() {
		return places.findNear(LINE, Set.of(PoiType.Category.SUPPLY), 5000).stream().map(Place::name).sorted().toList();
	}

	@Test
	void offersOnlyExtractsOfGeofabrik() {
		assertThat(service.available()).extracting(RegionService.Available::name)
			.containsExactly("Europe › North", "Europe › South");
		assertThatThrownBy(() -> service.request("elsewhere")).isInstanceOf(RegionException.class);
	}

	@Test
	void importsRegionsThatOverlap() throws Exception {
		assertThat(coverage.covers(LINE.getFirst())).isFalse();

		request("north", "south");

		assertThat(found()).containsExactly("Am Rand", "Backstube", "Mühle");
		assertThat(coverage.covers(LINE.getFirst())).isTrue();
		assertThat(service.findAll()).first().satisfies(region -> {
			assertThat(region.name()).isEqualTo("Europe › North");
			assertThat(region.state()).isEqualTo(State.DONE);
			assertThat(region.placeCount()).isEqualTo(2);
			assertThat(region.dataFrom()).hasToString("2026-12-28T21:20Z");
		});
		try (var files = Files.list(directory.resolve("work"))) {
			assertThat(files.map(file -> file.getFileName().toString())).containsExactly("osmium.log");
		}
	}

	@Test
	void findsPlacesInAnArea() throws Exception {
		request("north", "south");
		Area area = new Area(8.12, 49.1, 8.3, 49.2);

		assertThat(places.findIn(area, Set.of(PoiType.BAKERY), new Coordinate(8.2, 49.15), 10)).extracting(Place::name)
			.containsExactly("Am Rand", "Mühle");
		assertThat(places.findIn(area, Set.of(PoiType.BAKERY), new Coordinate(8.13, 49.15), 1)).extracting(Place::name)
			.containsExactly("Mühle");
		assertThat(places.findIn(area, Set.of(PoiType.CAFE), new Coordinate(8.2, 49.15), 10)).isEmpty();
		// one of them is in both regions
		assertThat(places.findIn(new Area(-180, -90, 180, 90), Set.of(PoiType.BAKERY), new Coordinate(8.2, 49.15), 2)).hasSize(2);
	}

	/** Somebody may look at the whole world. */
	@Test
	void doesNotSortAllPlacesOfALargeArea() throws Exception {
		request("north");
		jdbc.sql("""
				insert into place (region_id, id, category, type, name, lon, lat, radius, tile_x, tile_y)
				select 'north', 'node/many/' || i, 'SUPPLY', 'CAFE', repeat('Café ', 20), 10 + i / 100000.0, 50, 0, floor((10 + i / 100000.0) / 0.15), 500
				from generate_series(1, 60000) i""").update();

		List<Place> closest = transactions.execute(_ -> {
			jdbc.sql("set local max_parallel_workers_per_gather = 0").update();
			// what does not fit into the memory would need a file
			jdbc.sql("set local temp_file_limit = 0").update();
			return places.findIn(new Area(-180, -90, 180, 90), Set.of(PoiType.CAFE), new Coordinate(10, 50), 1001);
		});

		assertThat(closest).hasSize(1001).first().extracting(Place::id).isEqualTo("node/many/1");
	}

	@Test
	void importsWhatSuitsCyclists() throws Exception {
		String lodging = """
			{"geometry":{"type":"Point","coordinates":[8.1,49.1]},"properties":{"@type":"node","@id":%d,"tourism":"%s","%s":"%s"}}""";
		extract("north", lodging.formatted(1, "hotel", "bettundbike", "yes"), lodging.formatted(2, "camp_site", "tents", "yes"),
			lodging.formatted(3, "camp_site", "tents", "no"));
		request("north");

		List<Place> along = places.findNear(LINE, Set.of(PoiType.Category.LODGING), 5000);
		assertThat(along).extracting(Place::id, Place::bikeFriendly, Place::tents)
			.containsExactly(tuple("node/1", true, false), tuple("node/2", false, true), tuple("node/3", false, false));
		assertThat(places.findIn(new Area(8, 49, 8.2, 49.2), Set.of(PoiType.HOTEL, PoiType.CAMP_SITE), LINE.getFirst(), 10))
			.containsExactlyInAnyOrderElementsOf(along);
	}

	@Test
	void placesThatSuitCyclistsAreNotCutOffInAnArea() throws Exception {
		String lodging = """
			{"geometry":{"type":"Point","coordinates":[%s,49.1]},"properties":{"@type":"node","@id":%d,"tourism":"hotel","bettundbike":"%s"}}""";
		extract("north", lodging.formatted("8.11", 1, "no"), lodging.formatted("8.12", 2, "no"), lodging.formatted("8.19", 3, "yes"));
		request("north");

		assertThat(places.findIn(new Area(8, 49, 8.2, 49.2), Set.of(PoiType.HOTEL), new Coordinate(8.1, 49.1), 2))
			.extracting(Place::id).containsExactly("node/3", "node/1");
	}

	@Test
	void importsTrails() throws Exception {
		String trail = """
			{"geometry":{"type":"LineString","coordinates":[[8.1,49.15],[8.1000001,49.1512345]]},"properties":{"@type":"way","@id":7,"highway":"path","mtb:scale":"%s","name":"Flow"}}""";
		extract("north", trail.formatted("2"));
		extract("south", trail.formatted("2"));
		request("north", "south");

		Coordinate center = new Coordinate(8.1, 49.15);
		assertThat(trails.findAround(center, 1000, 2)).singleElement().satisfies(run -> {
			assertThat(run.ways()).extracting(TrailWay::name).containsExactly("Flow");
			assertThat(run.line()).containsExactly(center, new Coordinate(8.1000001, 49.1512345));
		});
		assertThat(trails.findAround(center, 1000, 1)).isEmpty();
		assertThat(trails.findAround(center, 100, 2)).isEmpty();

		service.remove("south");
		extract("north", bakery(1, "Backstube", 8.1));
		request("north");
		assertThat(trails.findAround(center, 1000, 2)).isEmpty();
	}

	@Test
	void knowsWhereTrailsAreMissing() throws Exception {
		Coordinate inside = LINE.getFirst();
		assertThat(trailCoverage.at(inside)).isEqualTo(TrailCoverage.State.MISSING);

		// even if there are none
		request("north");
		assertThat(trailCoverage.at(inside)).isEqualTo(TrailCoverage.State.KNOWN);
		assertThat(trailCoverage.at(new Coordinate(20, 20))).isEqualTo(TrailCoverage.State.MISSING);

		// imported before there were trails
		jdbc.sql("update region set trail_count = null, state = 'WAITING'").update();
		assertThat(trailCoverage.at(inside)).isEqualTo(TrailCoverage.State.IMPORTING);
		assertThat(trailCoverage.at(new Coordinate(20, 20))).isEqualTo(TrailCoverage.State.MISSING);
		jdbc.sql("update region set state = 'FAILED'").update();
		assertThat(trailCoverage.at(inside)).isEqualTo(TrailCoverage.State.MISSING);
	}

	@Test
	void replacesThePlacesOfARegion() throws Exception {
		request("north");
		extract("north", bakery(1, "Neue Backstube", 8.1));
		request("north");
		assertThat(found()).containsExactly("Neue Backstube");

		service.remove("north");
		assertThat(found()).isEmpty();
		assertThat(coverage.covers(LINE.getFirst())).isFalse();
	}

	@Test
	void continuesAfterAnInterruption() throws Exception {
		interruptedAfter = 10;
		request("north");
		assertThat(found()).containsExactly("Am Rand", "Backstube");
	}

	@Test
	void continuesIfTheServerStopsSending() throws Exception {
		stalls = true;
		request("north");
		assertThat(found()).containsExactly("Am Rand", "Backstube");
	}

	@Test
	void removingARegionEndsItsDownload() throws Exception {
		stalls = true;
		service.request("north");
		while (stalls) {
			Thread.sleep(20);
		}
		service.remove("north");
		request("south");
		assertThat(service.findAll()).singleElement().satisfies(region -> assertThat(region.state()).isEqualTo(State.DONE));
	}

	@Test
	void importsAgainAfterItsStateCouldNotBeStored() throws Exception {
		jdbc.sql("insert into region (id, name, state) values ('north', 'north', 'RUNNING')").update();
		request("north");
		assertThat(found()).hasSize(2);
	}

	@Test
	void keepsThePlacesIfAnUpdateFails() throws Exception {
		request("north");
		FILES.put("/north.pbf.md5", "0123  north.pbf".getBytes(StandardCharsets.UTF_8));
		request("north");

		assertThat(service.findAll()).singleElement().satisfies(region -> {
			assertThat(region.state()).isEqualTo(State.FAILED);
			assertThat(region.error()).contains("Prüfsumme");
			assertThat(region.placeCount()).isEqualTo(2);
		});
		assertThat(found()).hasSize(2);

		extract("north", "broken");
		request("north", "south");
		assertThat(service.findAll()).extracting(Region::state).containsExactly(State.FAILED, State.DONE);
		assertThat(service.findAll().getFirst().error()).contains("POIs heraussuchen");
	}

	@Test
	void beginsAgainAfterARestart() throws Exception {
		jdbc.sql("insert into region (id, name, state) values ('north', 'north', 'RUNNING')").update();
		service.start();
		request();
		assertThat(found()).hasSize(2);
	}
}
