package de.wegelust.web;

import de.wegelust.gpx.GpxException;
import de.wegelust.gpx.StorageFullException;
import de.wegelust.highlight.HighlightException;
import de.wegelust.picture.PictureException;
import de.wegelust.poi.PoiException;
import de.wegelust.routing.RoutingException;
import de.wegelust.search.SearchQueueFullException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.concurrent.CancellationException;

/** The detail of the response is shown to the user. */
@RestControllerAdvice(assignableTypes = {ApiController.class, RidesController.class, KomootController.class, HighlightController.class})
class ApiExceptionHandler {

	@ExceptionHandler
	ProblemDetail handle(RoutingException e) {
		return ProblemDetail.forStatusAndDetail(
			e.isServiceUnavailable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
	}

	@ExceptionHandler
	ProblemDetail handle(PoiException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "Es können keine POIs angezeigt werden. "
			+ e.problem() + " Deine Route bleibt unverändert. " + e.advice());
	}

	@ExceptionHandler
	ProblemDetail handle(GpxException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT,
			"Das ist keine lesbare GPX- oder FIT-Datei, oder sie enthält keine Strecke.");
	}

	@ExceptionHandler
	ProblemDetail handle(StorageFullException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT,
			"Dein Speicherplatz ist voll. Lösche Touren oder Aufzeichnungen, die du nicht mehr brauchst.");
	}

	@ExceptionHandler
	ProblemDetail handle(SearchQueueFullException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
			"Gerade warten schon andere Suchen. Versuche es in ein paar Minuten noch einmal.");
	}

	@ExceptionHandler
	ProblemDetail handle(HighlightException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
	}

	@ExceptionHandler
	ProblemDetail handle(PictureException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, "Das ist kein lesbares Bild (JPEG oder PNG).");
	}

	/** Nobody waits for the answer, unless the same user searches in another tab. */
	@ExceptionHandler
	ProblemDetail handle(CancellationException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Diese Suche wurde beendet, weil du eine neue begonnen hast.");
	}

	@ExceptionHandler
	ProblemDetail handle(IllegalArgumentException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Die Anfrage enthält ungültige Werte.");
	}
}
