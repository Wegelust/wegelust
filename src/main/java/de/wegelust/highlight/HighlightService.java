package de.wegelust.highlight;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.highlight.OwnHighlight.LinkedPoi;
import de.wegelust.highlight.OwnHighlight.Problem;
import de.wegelust.poi.PlaceRepository;
import de.wegelust.poi.PoiCoverage;
import de.wegelust.poi.PoiProvider;
import de.wegelust.poi.PoiProvider.Place;
import de.wegelust.poi.PoiType;
import de.wegelust.region.RegionsChanged;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Lets users create highlights and keep them up to date. Those that are places of OpenStreetMap follow small changes there.
 * OpenStreetMap does not reliably tell why something has changed, so the user decides about everything else.
 */
@Service
public class HighlightService {

	private static final Logger LOG = LoggerFactory.getLogger(HighlightService.class);

	/** Up to here a place has only been drawn more precisely. */
	private static final double SAME_PLACE_METERS = 50;
	/** How far a place may be that could have replaced a missing one. */
	private static final int REPLACEMENT_METERS = 500;
	private static final int MAX_REPLACEMENTS = 3;

	private final HighlightRepository highlights;
	private final PlaceRepository places;
	private final PoiProvider provider;
	private final PoiCoverage coverage;

	HighlightService(HighlightRepository highlights, PlaceRepository places, PoiProvider provider, PoiCoverage coverage) {
		this.highlights = highlights;
		this.places = places;
		this.provider = provider;
		this.coverage = coverage;
	}

	public enum Decision {
		/** It is still there and stays where it is. */
		KEEP,
		/** It is somewhere else now. */
		MOVED,
		/** It gets the name the place has at OpenStreetMap. */
		RENAMED,
		/** It does not exist any longer. */
		GONE,
		/** It exists although it was thought to be gone. */
		RESTORE
	}

	public List<OwnHighlight> findAll(long userId) {
		return highlights.findAll(userId);
	}

	public Optional<OwnHighlight> find(long userId, long id) {
		return highlights.find(userId, id);
	}

	/** What others have shared. */
	public List<SharedHighlight> findShared(long userId) {
		return highlights.findShared(userId);
	}

	/** One that somebody else has shared. */
	public Optional<OwnHighlight> findShared(long userId, long id) {
		return highlights.findShared(userId, id);
	}

	/** Those of others an admin should check. */
	public List<ReportedHighlight> findReported(long adminId) {
		return highlights.findReported(adminId);
	}

	/** Only for the creator. Null for shared leaves that as it is. */
	@Transactional
	public void edit(OwnHighlight highlight, String name, @Nullable String description, @Nullable Boolean shared) {
		highlights.edit(highlight.id(), name, description);
		if (shared != null && shared && !highlight.shared()) {
			highlights.share(highlight.id());
		} else if (shared != null && !shared && highlight.shared()) {
			highlights.unshare(highlight.id());
		} else {
			highlights.answerReports(highlight.id());
		}
	}

	public void report(long userId, OwnHighlight highlight, String text) {
		highlights.report(userId, highlight.id(), text);
	}

	/**
	 * @param shared whether all users see it
	 * @param type  what it is besides a highlight, only used if the place is not known
	 * @param poiId the place it is, null if it is only a point. Then the position is that of the place.
	 */
	@Transactional
	public long create(long userId, String name, @Nullable String description, double lon, double lat, @Nullable PoiType type,
					   @Nullable String poiId, boolean shared) {
		long id = create(userId, name, description, lon, lat, type, poiId);
		if (shared) {
			highlights.share(id);
		}
		return id;
	}

	private long create(long userId, String name, @Nullable String description, double lon, double lat, @Nullable PoiType type,
						@Nullable String poiId) {
		Place place = poiId == null ? null : places.findById(poiId).orElse(null);
		if (place == null) {
			return highlights.create(userId, name, description, type, lon, lat, null);
		}
		if (highlights.findAll(userId).stream().anyMatch(other -> !other.archived() && isLinkedTo(other, place))) {
			throw new HighlightException("Dieser POI ist schon ein Highlight von dir.");
		}
		return highlights.create(userId, name, description, place.type(), place.position().lon(), place.position().lat(), linked(place));
	}

	private static boolean isLinkedTo(OwnHighlight highlight, Place place) {
		return highlight.poi() != null && highlight.poi().id().equals(place.id());
	}

	/** Where the place of the highlight may be now. Only if that has to be checked. */
	public List<Place> replacements(OwnHighlight highlight) {
		LinkedPoi poi = highlight.poi();
		if (poi == null || highlight.problem() == null || highlight.archived()) {
			return List.of();
		}
		return switch (highlight.problem()) {
			case MOVED -> places.findById(poi.id()).stream().toList();
			case RENAMED -> List.of();
			case MISSING, CLOSED -> {
				Coordinate position = new Coordinate(poi.lon(), poi.lat());
				yield highlight.poiType() == null ? List.of()
					: provider.findNear(List.of(position, position), Set.of(highlight.poiType().category()), REPLACEMENT_METERS).stream()
					.filter(place -> place.type() == highlight.poiType() && Geo.distance(position, place.position()) <= REPLACEMENT_METERS)
					.sorted(Comparator.comparingDouble(place -> Geo.distance(position, place.position())))
					.limit(MAX_REPLACEMENTS)
					.toList();
			}
		};
	}

	/** The name the place has at OpenStreetMap now, null if that did not change. */
	public @Nullable String newName(OwnHighlight highlight) {
		return highlight.problem() == Problem.RENAMED && highlight.poi() != null
			? places.findById(highlight.poi().id()).map(Place::name).orElse(null) : null;
	}

	/**
	 * What the creator or an admin has found out about a highlight.
	 *
	 * @param admin    whether it is the highlight of somebody else. Reports are only done after that.
	 * @param position where it is now, only for {@link Decision#MOVED}
	 * @param poiId    the place it is now, instead of a position
	 */
	@Transactional
	public void decide(OwnHighlight highlight, boolean admin, Decision decision, @Nullable Coordinate position, @Nullable String poiId) {
		if (admin || decision == Decision.GONE) {
			highlights.deleteReports(highlight.id());
		} else {
			highlights.answerReports(highlight.id());
		}
		switch (decision) {
			case GONE -> highlights.setArchived(highlight.id(), true);
			case RESTORE -> highlights.setArchived(highlight.id(), false);
			case KEEP -> move(highlight, new Coordinate(highlight.lon(), highlight.lat()));
			case RENAMED -> {
				String name = newName(highlight);
				if (name != null) {
					highlights.edit(highlight.id(), name, highlight.description());
				}
				move(highlight, new Coordinate(highlight.lon(), highlight.lat()));
			}
			case MOVED -> {
				if (poiId != null) {
					Place place = places.findById(poiId)
						.orElseThrow(() -> new HighlightException("Diesen POI gibt es nicht mehr. Lade die Seite neu."));
					highlights.move(highlight.id(), place.position(), place.type(), linked(place));
				} else if (position != null) {
					move(highlight, position);
				} else {
					throw new IllegalArgumentException("A new position is missing");
				}
			}
		}
	}

	/** The link stays with the current state of the place, unless that is known to be gone. Otherwise the same question would come again. */
	private void move(OwnHighlight highlight, Coordinate position) {
		LinkedPoi poi = highlight.poi();
		if (poi != null) {
			Optional<Place> place = places.findById(poi.id());
			boolean gone = place.isEmpty() && (highlight.problem() == Problem.MISSING || highlight.problem() == Problem.CLOSED);
			poi = gone ? null : place.map(HighlightService::linked).orElse(poi);
		}
		highlights.move(highlight.id(), position, highlight.poiType(), poi);
	}

	private static LinkedPoi linked(Place place) {
		return new LinkedPoi(place.id(), place.name(), place.position().lon(), place.position().lat());
	}

	/** An error here must not make the import of the region fail, the next one checks again. */
	@EventListener
	void on(RegionsChanged event) {
		try {
			highlights.findLinked().forEach(this::check);
		} catch (RuntimeException e) {
			LOG.warn("Could not check the highlights", e);
		}
	}

	private void check(OwnHighlight highlight) {
		LinkedPoi poi = Objects.requireNonNull(highlight.poi());
		Coordinate before = new Coordinate(poi.lon(), poi.lat());
		Place place = places.findById(poi.id()).orElse(null);
		if (place == null) {
			if (places.isClosed(poi.id())) {
				highlights.setProblem(highlight, Problem.CLOSED);
			} else if (coverage.covers(before)) {
				// elsewhere the region has been removed, which tells nothing about the place
				highlights.setProblem(highlight, Problem.MISSING);
			}
		} else if (Geo.distance(before, place.position()) > SAME_PLACE_METERS) {
			highlights.setProblem(highlight, Problem.MOVED);
		} else if (!Objects.equals(poi.name(), place.name())) {
			highlights.setProblem(highlight, Problem.RENAMED);
		} else {
			// one that the user has put somewhere else stays there
			boolean follows = highlight.lon() == poi.lon() && highlight.lat() == poi.lat();
			highlights.follow(highlight, linked(place), follows);
		}
	}
}
