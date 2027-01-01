package de.wegelust.poi;

import de.wegelust.geo.*;
import org.junit.jupiter.api.*;
import java.util.*;

class AlongMeasure {
	@Test
	void plain() {
		List<Coordinate> line = line(20_000, 1000);
		double[] d = Geo.cumulativeDistances(line);
		long t = System.nanoTime();
		Random random = new Random(1);
		double sum = 0;
		for (int i = 0; i < 11_400; i++) sum += Geo.project(new Coordinate(6 + 10 * random.nextDouble(), 46 + random.nextDouble()), line, d).distance();
		System.out.printf("MEASURE plain 20000 points x 11400 places in %d ms %f%n", (System.nanoTime() - t) / 1_000_000, sum);
	}

	@Test
	void nights() throws Exception {
		Random random = new Random(1);
		List<Coordinate> wide = line(200_000, 10000);
		List<PoiProvider.Place> places = new ArrayList<>();
		for (Tile tile : Tile.near(wide, 10_000)) for (int i = 0; i < 15; i++) add(places, (tile.x() + random.nextDouble()) * 0.15, (tile.y() + random.nextDouble()) * 0.1);
		nights("wide", wide, places);
		// back and forth within a city
		List<Coordinate> city = new ArrayList<>();
		for (int i = 0; i < 200_000; i++) city.add(new Coordinate(8.4 + i % 2 * 0.0005 + 1e-9 * i, 49 + i % 2 * 0.0003));
		List<PoiProvider.Place> dense = new ArrayList<>();
		for (int i = 0; i < 2000; i++) add(dense, 8.4 + 0.1 * random.nextGaussian(), 49 + 0.07 * random.nextGaussian());
		nights("city", city, dense);
	}

	private static void add(List<PoiProvider.Place> places, double lon, double lat) {
		places.add(new PoiProvider.Place("n" + places.size(), PoiType.HOTEL, null, null, null, false, false, new Coordinate(lon, lat), 0));
	}

	private static void nights(String name, List<Coordinate> line, List<PoiProvider.Place> places) throws Exception {
		PoiService pois = new PoiService(new PoiProvider() {
			public List<Place> findNear(List<Coordinate> l, Set<PoiType.Category> x, int m) { return places; }
			public List<Place> findIn(Area a, Set<PoiType> t, Coordinate x, int l) { return List.of(); }
		}, _ -> true);
		var c = Class.forName("de.wegelust.trip.NightService").getDeclaredConstructor(PoiService.class);
		c.setAccessible(true);
		var service = (de.wegelust.trip.NightService) c.newInstance(pois);
		double length = Geo.length(line);
		List<de.wegelust.trip.NightService.Night> nights = new ArrayList<>();
		for (int i = 0; i < 300; i++) nights.add(new de.wegelust.trip.NightService.Night(length * (i + 1) / 301, line.get(i * 600), null, null));
		long t = System.nanoTime();
		var moves = service.findMoves(line, new de.wegelust.trip.TripCriteria.Lodging(Set.of(PoiType.HOTEL), 5000), nights);
		long m = System.nanoTime();
		var along = service.findAlong(line, Set.of(PoiType.HOTEL));
		System.out.printf("MEASURE nights %s %d places: moves %d in %d ms, along %d in %d ms%n", name, places.size(), moves.lodgings().size(), (m - t) / 1_000_000, along.pois().size(), (System.nanoTime() - m) / 1_000_000);
	}

	@Test
	void along() {
		for (int[] c : new int[][]{{5_000, 1000}, {20_000, 1000}, {200_000, 5000}, {200_000, 10000}}) {
			if (c[0] > Integer.getInteger("points", 20_000)) continue;
			List<Coordinate> line = line(c[0], c[1]);
			Random random = new Random(1);
			Set<Tile> tiles = Tile.near(line, 500);
			List<PoiProvider.Place> places = new ArrayList<>();
			for (Tile tile : tiles) for (int i = 0; i < 75; i++)
				places.add(new PoiProvider.Place("n" + places.size(), PoiType.BAKERY, null, null, null, false, false,
					new Coordinate((tile.x() + random.nextDouble()) * 0.15, (tile.y() + random.nextDouble()) * 0.1), 0));
			PoiService service = new PoiService(new PoiProvider() {
				public List<Place> findNear(List<Coordinate> l, Set<PoiType.Category> x, int m) { return places; }
				public List<Place> findIn(Area a, Set<PoiType> t, Coordinate x, int l) { return List.of(); }
			}, _ -> true);
			long t = System.nanoTime();
			int found = service.findSupplies(line, Set.of(PoiType.BAKERY)).pois().size();
			System.out.printf("MEASURE along %d points %.0f km, %d places -> %d in %d ms%n", line.size(), Geo.length(line) / 1000, places.size(), found, (System.nanoTime() - t) / 1_000_000);
		}
	}

	/** Winds from west to east and back, further north each time. */
	static List<Coordinate> line(int points, double km) {
		List<Coordinate> line = new ArrayList<>();
		double step = km / points / 73, lon = 6, lat = 46, dir = 1;
		for (int i = 0; i < points; i++) {
			line.add(new Coordinate(lon, lat + 0.02 * Math.sin(i * step * 30)));
			lon += dir * step * 0.9;
			if (lon > 16 || lon < 6) { dir = -dir; lat += 0.12; }
		}
		return line;
	}
}
