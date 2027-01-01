package de.wegelust.web;

import de.wegelust.recording.Recording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.tour.Tour;
import de.wegelust.tour.TourRepository;
import de.wegelust.user.SignedInUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** The tours and rides of the user. Those of others are answered like those that do not exist. */
@Component
class OwnLines {

	private final TourRepository tours;
	private final RecordingRepository recordings;

	OwnLines(TourRepository tours, RecordingRepository recordings) {
		this.tours = tours;
		this.recordings = recordings;
	}

	Tour tour(SignedInUser user, long id) {
		return tours.findById(user.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	/** To rename or delete it. */
	Tour changeableTour(SignedInUser user, long id) {
		Tour tour = tour(user, id);
		if (tours.isPrepared(user.id(), id)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN);
		}
		return tour;
	}

	/** To rename or delete it. Nobody can add rides to the demo account, so all of them are part of the application. */
	Recording changeableRecording(SignedInUser user, long id) {
		if (user.isDemo()) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN);
		}
		return recording(user, id);
	}

	Recording recording(SignedInUser user, long id) {
		return recordings.findById(user.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}
}
