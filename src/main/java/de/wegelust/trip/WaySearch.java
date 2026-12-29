package de.wegelust.trip;

import de.wegelust.geo.Coordinate;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.RoutingProvider.Leg;
import de.wegelust.trip.WayGraph.Edge;
import de.wegelust.trip.WayGraph.Node;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.random.RandomGenerator;

/** Looks for short, flat, hilly and otherwise different ways between two places. */
class WaySearch {

	/** From the shortest to the flattest way. */
	private static final double[] ASCENT_WEIGHTS = {0, 8, 50, 3, 20};
	/** For ways that differ from the best ones. */
	private static final double[] VIA_WEIGHTS = {8, 0, 30};
	/** For ways that look for climbs: how many meters longer they may be for each one of ascent. */
	private static final double[] CLIMB_WEIGHTS = {-4, -8, -15, -30, -45, -60, -90, -130};
	private static final double CLIMB_VIA_WEIGHT = -45;
	/** Of those that are led over higher places, only a few because of the time. */
	private static final double[] HEIGHT_WEIGHTS = {-45, -90};
	/** Longer legs take too long to calculate. */
	private static final double MAX_SHORTCUT = 130_000;
	/** Part of the time for the legs between neighbours, the rest is for better ones. */
	private static final double FIRST_PART = 0.6;

	private final RouteService routes;
	private final BikeProfile profile;
	private final WayGraph graph;
	private final int parallelism;
	/** Points that are connected with other ways. */
	private final Set<Node> reachable = new HashSet<>();
	/** Points that are being checked, or turned out to be on an isolated way, for example on a closed area. */
	private final Set<Node> checked = new HashSet<>();
	private final BooleanSupplier cancelled;
	private final DoubleConsumer progress;

	private volatile @Nullable RoutingException failure;

	/**
	 * @param longest  longest acceptable way in meters
	 * @param progress receives the finished part from 0 to 1
	 * @param random   for other ways each time
	 */
	WaySearch(RouteService routes, BikeProfile profile, Coordinate start, Coordinate destination, double longest, int parallelism,
			  BooleanSupplier cancelled, DoubleConsumer progress, RandomGenerator random) {
		this.routes = routes;
		this.profile = profile;
		this.graph = new WayGraph(start, destination, longest, random);
		this.parallelism = parallelism;
		this.cancelled = cancelled;
		this.progress = progress;
	}

	/** The best ways come first. It ends when the time is up, or earlier if they can not be improved. */
	List<Way> run(Duration timeBudget) {
		long startedAt = System.nanoTime();
		long deadline = startedAt + timeBudget.toNanos();
		long firstDeadline = startedAt + (long) (timeBudget.toNanos() * FIRST_PART);
		checkDestination();
		List<Edge> neighbours = graph.neighbours();
		List<Edge> left = calculate(neighbours, firstDeadline, done -> progress.accept(FIRST_PART * done));
		if (ways().isEmpty()) {
			// a slow server needs all of the time to find any way at all
			calculate(left, deadline, _ -> {
			});
		}
		DoubleConsumer onDone = _ -> progress.accept(Math.max(FIRST_PART,
			Math.min(1, (double) (System.nanoTime() - startedAt) / timeBudget.toNanos())));
		calculate(graph.valleys(ways()), deadline, onDone);
		// a long trip may not have the time for more, and arbitrary points are worse than missing a climb
		calculate(graph.shortcuts(ways(), MAX_SHORTCUT), deadline, onDone);
		calculate(graph.heights(Arrays.stream(HEIGHT_WEIGHTS).mapToObj(weight -> graph.best(weight, null)).toList()), deadline, onDone);
		while (!isOver(deadline)) {
			// the points between the legs are arbitrary, without them a way becomes shorter and more natural
			List<Edge> shortcuts = graph.shortcuts(ways(), MAX_SHORTCUT);
			if (shortcuts.isEmpty()) {
				break;
			}
			calculate(shortcuts, deadline, onDone);
		}
		if (cancelled.getAsBoolean()) {
			throw new CancellationException();
		}
		List<Way> result = ways().stream().map(way -> Way.of(graph.legs(way))).filter(way -> way.line().size() > 1).toList();
		if (result.isEmpty()) {
			RoutingException reason = failure;
			throw reason != null ? reason : RoutingException.noRoute(
				"In der verfügbaren Zeit wurde kein Weg zum Ziel fertig. Versuche es mit einer kürzeren Strecke.");
		}
		return result;
	}

	/** Without duplicates. */
	private Set<List<Node>> ways() {
		Set<List<Node>> ways = new LinkedHashSet<>();
		for (double weight : ASCENT_WEIGHTS) {
			ways.add(graph.best(weight, null));
		}
		for (double weight : VIA_WEIGHTS) {
			graph.column(0.5).forEach(node -> ways.add(graph.best(weight, node)));
		}
		for (double share : new double[]{0.3, 0.7}) {
			graph.column(share).forEach(node -> ways.add(graph.best(VIA_WEIGHTS[0], node)));
		}
		for (double weight : CLIMB_WEIGHTS) {
			ways.add(graph.best(weight, null));
		}
		graph.column(0.5).forEach(node -> ways.add(graph.best(CLIMB_VIA_WEIGHT, node)));
		ways.remove(List.<Node>of());
		return ways;
	}

	/**
	 * A route to an isolated way keeps BRouter busy until it gives up after a minute, but one that starts there fails at
	 * once. So each point is used as a start before any leg leads to it.
	 */
	private void checkDestination() {
		RoutingException reason = null;
		for (Node node : graph.beforeDestination()) {
			try {
				route(graph.destination(), node, () -> cancelled.getAsBoolean());
				reachable.add(graph.destination());
				return;
			} catch (RoutingException e) {
				if (e.isServiceUnavailable()) {
					throw e;
				}
				reason = e;
			}
		}
		throw reason == null ? new CancellationException() : reason;
	}

	private Leg route(Node from, Node to, BooleanSupplier stopped) {
		return routes.calculateLegs(List.of(from.place(), to.place()), profile, stopped).getFirst();
	}

	/** Returns when all legs are known or the time is up, with those that are left. */
	private List<Edge> calculate(List<Edge> edges, long deadline, DoubleConsumer onDone) {
		List<Edge> waiting = new LinkedList<>(edges);
		int[] running = {0};
		List<Thread> workers = new ArrayList<>();
		for (int i = 0; i < parallelism; i++) {
			workers.add(Thread.ofVirtual().name("way-search-", i).start(() -> {
				Edge edge;
				while ((edge = next(waiting, running, deadline)) != null) {
					Result result = calculate(edge, deadline);
					synchronized (this) {
						running[0]--;
						if (result == Result.FOUND) {
							reachable.add(edge.from());
						} else if (result == Result.STOPPED) {
							checked.remove(edge.from());
							waiting.add(edge);
						}
						notifyAll();
					}
					onDone.accept(1 - (double) waiting.size() / edges.size());
				}
			}));
		}
		try {
			for (Thread worker : workers) {
				long left = deadline - System.nanoTime();
				if (left <= 0 || !worker.join(Duration.ofNanos(left))) {
					break;
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		RoutingException reason = failure;
		if (reason != null && reason.isServiceUnavailable()) {
			throw reason;
		}
		synchronized (this) {
			return List.copyOf(waiting);
		}
	}

	/** Legs that check another point come first. Null if there is nothing left to do. */
	private synchronized @Nullable Edge next(List<Edge> waiting, int[] running, long deadline) {
		while (!isOver(deadline)) {
			Edge found = null;
			for (Edge edge : waiting) {
				boolean known = reachable.contains(edge.from());
				if (reachable.contains(edge.to()) && (known || !checked.contains(edge.from()))) {
					if (!known) {
						found = edge;
						break;
					}
					found = found == null ? edge : found;
				}
			}
			if (found != null) {
				waiting.remove(found);
				checked.add(found.from());
				running[0]++;
				return found;
			}
			if (running[0] == 0) {
				return null;
			}
			try {
				wait(200);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return null;
			}
		}
		return null;
	}

	private Result calculate(Edge edge, long deadline) {
		try {
			graph.add(edge, route(edge.from(), edge.to(), () -> isOver(deadline)));
			return Result.FOUND;
		} catch (CancellationException e) {
			return Result.STOPPED;
		} catch (RoutingException e) {
			// some points are in a lake or on the other side of a border without data
			failure = e;
			return Result.NO_WAY;
		}
	}

	private boolean isOver(long deadline) {
		RoutingException reason = failure;
		return cancelled.getAsBoolean() || System.nanoTime() >= deadline || reason != null && reason.isServiceUnavailable();
	}

	private enum Result {
		FOUND, NO_WAY, STOPPED
	}
}
