package de.wegelust.trail;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/**
 * Puts the ways of a trail together. In OpenStreetMap it is divided at each junction and wherever anything changes. Where
 * several ones meet, those with the same name belong together, or else those that go straight on.
 */
final class TrailJoiner {

	/** A sharper bend at a junction is another trail. */
	private static final double MAX_TURN_DEGREES = 60;
	/** Long ones could hardly be combined with others. */
	private static final double MAX_LENGTH_METERS = 4000;

	private TrailJoiner() {
	}

	static List<TrailRun> join(List<TrailWay> ways) {
		Map<Coordinate, List<Part>> ends = new HashMap<>();
		List<Part> parts = ways.stream().filter(way -> !way.first().equals(way.last())).map(Part::new).toList();
		List<TrailRun> runs = new ArrayList<>(ways.stream().filter(way -> way.first().equals(way.last()))
			.map(way -> TrailRun.of(List.of(way))).toList());
		for (Part part : parts) {
			ends.computeIfAbsent(part.first(), _ -> new ArrayList<>()).add(part);
			ends.computeIfAbsent(part.last(), _ -> new ArrayList<>()).add(part);
		}
		List<Joint> joints = new ArrayList<>();
		ends.forEach((place, meeting) -> {
			for (int i = 0; i < meeting.size(); i++) {
				for (int j = i + 1; j < meeting.size(); j++) {
					TrailWay a = meeting.get(i).ways.getFirst();
					TrailWay b = meeting.get(j).ways.getFirst();
					boolean sameName = a.name() != null && a.name().equals(b.name());
					double turn = turn(a, b, place);
					if (sameName || turn <= MAX_TURN_DEGREES) {
						joints.add(new Joint(place, meeting.get(i), meeting.get(j), sameName, turn));
					}
				}
			}
		});
		joints.sort(Comparator.comparing(Joint::sameName).reversed().thenComparingDouble(Joint::turn));
		for (Joint joint : joints) {
			Part a = joint.a.whole();
			Part b = joint.b.whole();
			if (a != b && a.length + b.length <= MAX_LENGTH_METERS) {
				a.append(b, joint.place);
			}
		}
		parts.stream().filter(part -> part.joinedTo == null).map(part -> TrailRun.of(part.ways)).forEach(runs::add);
		return runs;
	}

	/** By how much the direction changes from one way to the other, from 0 to 180 degrees. */
	private static double turn(TrailWay a, TrailWay b, Coordinate place) {
		double difference = Math.abs(bearing(a, place) - bearing(b, place)) % 360;
		return Math.abs(180 - (difference > 180 ? 360 - difference : difference));
	}

	/** In which direction the way leaves the place. */
	private static double bearing(TrailWay way, Coordinate place) {
		List<Coordinate> line = way.first().equals(place) ? way.line() : way.line().reversed();
		Coordinate next = line.get(1);
		return Math.toDegrees(Math.atan2((next.lon() - place.lon()) * Math.cos(Math.toRadians(place.lat())), next.lat() - place.lat()));
	}

	private static TrailWay reverse(TrailWay way) {
		return new TrailWay(way.id(), way.name(), way.level(), way.oneway(), way.forBikes(), way.line().reversed());
	}

	private record Joint(Coordinate place, Part a, Part b, boolean sameName, double turn) {
	}

	/** Some ways that are already joined. */
	private static final class Part {

		private final LinkedList<TrailWay> ways = new LinkedList<>();
		private double length;
		private Part joinedTo;

		private Part(TrailWay way) {
			ways.add(way);
			length = Geo.length(way.line());
		}

		private Coordinate first() {
			return ways.getFirst().first();
		}

		private Coordinate last() {
			return ways.getLast().last();
		}

		private boolean isOneway() {
			return ways.stream().anyMatch(TrailWay::oneway);
		}

		private Part whole() {
			Part part = this;
			while (part.joinedTo != null) {
				part = part.joinedTo;
			}
			return part;
		}

		/** Only if both end at the place, so that nothing is joined in its middle, and if their directions match. */
		private void append(Part other, Coordinate place) {
			boolean fromEnd = last().equals(place);
			boolean toStart = other.first().equals(place);
			if (!fromEnd && !first().equals(place) || !toStart && !other.last().equals(place)) {
				return;
			}
			if (fromEnd == toStart) {
				(fromEnd ? other.ways : other.ways.reversed()).forEach(way -> {
					if (fromEnd) {
						ways.addLast(way);
					} else {
						ways.addFirst(way);
					}
				});
			} else if (!other.isOneway()) {
				(fromEnd ? other.ways.reversed() : other.ways).forEach(way -> {
					if (fromEnd) {
						ways.addLast(reverse(way));
					} else {
						ways.addFirst(reverse(way));
					}
				});
			} else if (!isOneway()) {
				List<TrailWay> own = ways.reversed().stream().map(TrailJoiner::reverse).toList();
				ways.clear();
				ways.addAll(own);
				append(other, place);
				return;
			} else {
				return;
			}
			length += other.length;
			other.joinedTo = this;
		}
	}
}
