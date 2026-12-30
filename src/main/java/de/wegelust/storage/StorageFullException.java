package de.wegelust.storage;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/** The user has to delete something before anything else can be stored. */
@ResponseStatus(HttpStatus.UNPROCESSABLE_CONTENT)
public class StorageFullException extends RuntimeException {

	public StorageFullException() {
		super("No space left for this user");
	}
}
