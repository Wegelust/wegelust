package de.wegelust.web;

import org.springframework.web.multipart.MultipartFile;

/** What the browser has sent with a form. */
final class Uploads {

	private Uploads() {
	}

	/** Browsers always send one. */
	static String fileName(MultipartFile file) {
		return file.getOriginalFilename() == null ? "GPX" : file.getOriginalFilename();
	}
}
