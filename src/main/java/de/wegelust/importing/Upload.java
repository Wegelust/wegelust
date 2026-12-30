package de.wegelust.importing;

import de.wegelust.importing.ImportService.ImportType;
import de.wegelust.routing.Bike;
import org.springframework.core.io.InputStreamSource;

import java.io.IOException;
import java.io.InputStream;

/**
 * A file to import, and what the user has chosen for it. It is only read when it is its turn, because many large ones can
 * be uploaded together.
 */
public record Upload(String fileName, long size, InputStreamSource content, ImportType type, Bike bike) {

	byte[] read() throws IOException {
		try (InputStream input = content.getInputStream()) {
			return input.readAllBytes();
		}
	}
}
