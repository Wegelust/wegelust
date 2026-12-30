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

	Recording recording(SignedInUser user, long id) {
		return recordings.findById(user.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}
}
