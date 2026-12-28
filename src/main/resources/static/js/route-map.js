import * as maplibregl from "maplibre-gl";

const VIEW_KEY = "radtour.map-view";
const token = (name) => getComputedStyle(document.documentElement).getPropertyValue(name).trim();
const collection = (features) => ({ type: "FeatureCollection", features });
const line = (coordinates) => ({ type: "Feature", properties: {}, geometry: { type: "LineString", coordinates } });

function storedView() {
	try {
		return JSON.parse(localStorage.getItem(VIEW_KEY));
	} catch {
		return null;
	}
}

/**
 * Creates the map with empty layers for the heatmap, suggestions, the route and gaps in the supply.
 * `insets` tells how many pixels are covered by the controls on each side.
 */
export function createMap(container, insets, { styleUrl, longitude, latitude, zoom }) {
	const map = new maplibregl.Map({
		container,
		style: styleUrl,
		...(storedView() ?? { center: [Number(longitude), Number(latitude)], zoom: Number(zoom) }),
		attributionControl: { customAttribution: "Routing: BRouter" },
	});
	map.addControl(new maplibregl.NavigationControl(), "top-right");
	map.addControl(new maplibregl.ScaleControl());
	map.on("moveend", () => {
		localStorage.setItem(VIEW_KEY, JSON.stringify({ center: map.getCenter().toArray(), zoom: map.getZoom() }));
	});

	const ready = new Promise((resolve) => map.once("style.load", resolve)).then(() => {
		for (const source of ["heatmap", "suggestions", "route", "gaps"]) {
			map.addSource(source, { type: "geojson", data: collection([]) });
		}
		const layout = { "line-cap": "round", "line-join": "round" };
		map.addLayer({
			id: "heatmap",
			type: "line",
			source: "heatmap",
			layout: { ...layout, "line-sort-key": ["get", "level"] },
			paint: {
				"line-color": [
					"match", ["get", "level"],
					1, token("--color-heat-1"),
					2, token("--color-heat-2"),
					3, token("--color-heat-3"),
					token("--color-heat-4"),
				],
				"line-width": ["interpolate", ["linear"], ["zoom"], 6, 1.5, 14, ["+", 3, ["get", "level"]]],
			},
		});
		const highlighted = ["get", "highlighted"];
		map.addLayer({
			id: "suggestions-outline", type: "line", source: "suggestions",
			layout: { ...layout, "line-sort-key": ["to-number", highlighted] },
			paint: { "line-color": "#ffffff", "line-width": ["case", highlighted, 8, 5] },
		});
		map.addLayer({
			id: "suggestions", type: "line", source: "suggestions",
			layout: { ...layout, "line-sort-key": ["to-number", highlighted] },
			paint: {
				"line-color": ["case", highlighted, token("--color-route"), token("--color-suggestion")],
				"line-width": ["case", highlighted, 4, 3],
			},
		});
		map.addLayer({
			id: "route-outline", type: "line", source: "route", layout,
			paint: { "line-color": "#ffffff", "line-width": 8 },
		});
		map.addLayer({
			id: "route", type: "line", source: "route", layout,
			paint: { "line-color": token("--color-route"), "line-width": 4 },
		});
		map.addLayer({
			id: "gaps", type: "line", source: "gaps",
			paint: { "line-color": "#ffffff", "line-width": 2, "line-dasharray": [2, 2] },
		});
	});

	const setData = (source, data) => ready.then(() => map.getSource(source).setData(data));

	return {
		map,
		setRoute: (coordinates) => setData("route", collection(coordinates.length > 1 ? [line(coordinates)] : [])),
		setSuggestions: (lines, highlighted) => setData("suggestions", collection(lines.map((coordinates, index) =>
			({ ...line(coordinates), properties: { highlighted: index === highlighted } })))),
		setGaps: (lines) => setData("gaps", collection(lines.map(line))),
		setHeatmap: (data) => setData("heatmap", data ?? collection([])),
		fit(coordinates) {
			const bounds = new maplibregl.LngLatBounds();
			coordinates.forEach(([lon, lat]) => bounds.extend([lon, lat]));
			const { top, right, bottom, left } = insets();
			const padding = { top: top + 40, right: right + 40, bottom: bottom + 40, left: left + 40 };
			map.fitBounds(bounds, { padding, maxZoom: 15, animate: false });
		},
		/** Moves the place to the middle of the part of the map that is not covered. */
		focus(lngLat, zoom = map.getZoom()) {
			const { top, right, bottom, left } = insets();
			map.easeTo({ center: lngLat, zoom, offset: [(left - right) / 2, (top - bottom) / 2] });
		},
		isVisible(lngLat) {
			const { x, y } = map.project(lngLat);
			const { top, right, bottom, left } = insets();
			const { clientWidth, clientHeight } = map.getContainer();
			return x > left && x < clientWidth - right && y > top && y < clientHeight - bottom;
		},
		addMarker(element, lngLat, options = {}) {
			return new maplibregl.Marker({ element, ...options }).setLngLat(lngLat).addTo(map);
		},
		createPopup(content) {
			return new maplibregl.Popup({ offset: 18 }).setDOMContent(content);
		},
	};
}
