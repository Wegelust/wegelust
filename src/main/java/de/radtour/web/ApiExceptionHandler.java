package de.radtour.web;

import de.radtour.poi.PoiException;
import de.radtour.routing.RoutingException;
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
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
	}

	@ExceptionHandler
	ProblemDetail handle(IllegalArgumentException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Die Anfrage enthält ungültige Werte.");
	}
}
