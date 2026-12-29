package de.wegelust.web;

import de.wegelust.gpx.GpxException;
import de.wegelust.poi.PoiException;
import de.wegelust.routing.RoutingException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** The detail of the response is shown to the user. */
@RestControllerAdvice(assignableTypes = ApiController.class)
class ApiExceptionHandler {

	@ExceptionHandler
	ProblemDetail handle(RoutingException e) {
		return ProblemDetail.forStatusAndDetail(
			e.isServiceUnavailable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
	}

	@ExceptionHandler
	ProblemDetail handle(PoiException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "Es können keine Orte angezeigt werden. "
			+ e.problem() + " Deine Route bleibt unverändert. " + e.advice());
	}

	@ExceptionHandler
	ProblemDetail handle(GpxException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT,
			"Das ist keine lesbare GPX-Datei, oder sie enthält keine Strecke.");
	}

	@ExceptionHandler
	ProblemDetail handle(IllegalArgumentException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Die Anfrage enthält ungültige Werte.");
	}
}
