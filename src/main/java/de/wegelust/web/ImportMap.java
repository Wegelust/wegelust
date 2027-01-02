package de.wegelust.web;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.resource.ResourceUrlProvider;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Tells the browser where the scripts are. The address of a file contains a hash of its content, but the scripts import
 * each other by their plain names. Without the map the browser would load and keep them without noticing changes.
 */
@Component
class ImportMap {

	private static final Map<String, String> LIBRARIES = Map.of(
		"maplibre-gl", "/webjars/maplibre-gl/dist/maplibre-gl.mjs",
		"maplibre-contour", "/vendor/maplibre-contour-0.2.0/index.mjs");

	private final ResourceUrlProvider urls;
	private final List<String> scripts;

	ImportMap(ResourceUrlProvider urls, ResourcePatternResolver resources) throws IOException {
		this.urls = urls;
		this.scripts = Arrays.stream(resources.getResources("classpath:/static/js/*.js"))
			.map(Resource::getFilename).map(name -> "/js/" + name).toList();
	}

	Map<String, String> imports() {
		Map<String, String> imports = new TreeMap<>();
		LIBRARIES.forEach((name, path) -> imports.put(name, url(path)));
		scripts.forEach(path -> imports.put(path, url(path)));
		return imports;
	}

	/** Only for some scripts, for a page that needs no others. */
	Map<String, String> imports(List<String> paths) {
		Map<String, String> imports = new TreeMap<>();
		paths.forEach(path -> imports.put(path, url(path)));
		return imports;
	}

	private String url(String path) {
		return Objects.requireNonNullElse(urls.getForLookupPath(path), path);
	}
}
