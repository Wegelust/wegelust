import * as maplibregl from "maplibre-gl";

const VIEW_KEY = "radtour.map-view";
const token = (name) => getComputedStyle(document.documentElement).getPropertyValue(name).trim();
export const ROUTE_COLOR = token("--color-route");
export const TOUR_COLORS = [0, 1, 2, 3].map((index) => token(`--color-tour-${index}`));
/** Thinner when zoomed out, so that tours close to each other do not become a blot. */
const lineWidth = (country, region) => ["interpolate", ["linear"], ["zoom"], 5, country, 10, region];
const collection = (features) => ({ type: "FeatureCollection", features });
/** How far from a line the pointer may be, in pixels. */
const REACH = 8;
/** Lines closer to each other than this are on the same road, in pixels. */
const SAME_ROAD = 2;
const line = (coordinates) => ({ type: "Feature", properties: {}, geometry: { type: "LineString", coordinates } });

function storedView() {
	try {
		return JSON.parse(localStorage.getItem(VIEW_KEY));
	} catch {
		return null;
	}
}

/** Distance in pixels between a point and a rendered line. */
function distanceTo(point, { type, coordinates }, project) {
	let nearest = Infinity;
	for (const part of type === "LineString" ? [coordinates] : coordinates) {
		const points = part.map(project);
		for (let i = 1; i < points.length; i++) {
			const [a, b] = [points[i - 1], points[i]];
			const [dx, dy] = [b.x - a.x, b.y - a.y];
			const along = ((point.x - a.x) * dx + (point.y - a.y) * dy) / (dx * dx + dy * dy || 1);
			const t = Math.min(Math.max(along, 0), 1);
			nearest = Math.min(nearest, Math.hypot(a.x + t * dx - point.x, a.y + t * dy - point.y));
		}
	}
	return nearest;
}

/**
 * Creates the map with empty layers for the heatmap, tours, suggestions, the route and gaps in the supply.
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
		for (const source of ["heatmap", "tours", "suggestions", "route", "highlight", "gaps"]) {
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
		const toursLayout = { ...layout, "line-sort-key": ["get", "order"] };
		map.addLayer({
			id: "tours-outline", type: "line", source: "tours", layout: toursLayout,
			paint: { "line-color": "#ffffff", "line-width": lineWidth(2.5, 7) },
		});
		map.addLayer({
			id: "tours", type: "line", source: "tours", layout: toursLayout,
			paint: {
				"line-color": ["match", ["get", "color"], ...TOUR_COLORS.flatMap((color, index) => [index, color]), token("--color-route")],
				"line-width": lineWidth(1.5, 3.5),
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
			paint: { "line-color": "#ffffff", "line-width": lineWidth(4.5, 8) },
		});
		map.addLayer({
			id: "route", type: "line", source: "route", layout,
			paint: { "line-color": token("--color-route"), "line-width": lineWidth(2.5, 4) },
		});
		map.addLayer({
			id: "highlight-outline", type: "line", source: "highlight", layout,
			paint: { "line-color": "#ffffff", "line-width": lineWidth(5.5, 10) },
		});
		map.addLayer({
			id: "highlight", type: "line", source: "highlight", layout,
			paint: { "line-color": ["get", "color"], "line-width": lineWidth(3.5, 6) },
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
		setTours: (data) => setData("tours", data ?? collection([])),
		/** The selected tour is drawn as the route, the others step back behind it. */
		setSelectedTour: (id, dimmed) => ready.then(() => {
			for (const layer of ["tours-outline", "tours"]) {
				map.setFilter(layer, id === null ? null : ["!=", ["id"], id]);
				map.setPaintProperty(layer, "line-opacity", dimmed ? 0.35 : 1);
			}
		}),
		setRouteColor: (color) => ready.then(() => map.setPaintProperty("route", "line-color", color)),
		setHighlight: (coordinates, color) => setData("highlight",
			collection(coordinates ? [{ ...line(coordinates), properties: { color } }] : [])),
		/** The line next to the point: the id of a tour, "route" or null. On a shared road it is the one on top. */
		lineAt(point) {
			if (!map.getLayer("gaps")) {
				return null;
			}
			const box = [[point.x - REACH, point.y - REACH], [point.x + REACH, point.y + REACH]];
			const lines = map.queryRenderedFeatures(box, { layers: ["tours", "route"] }).map((feature) => ({
				id: feature.layer.id === "route" ? "route" : feature.id,
				order: feature.layer.id === "route" ? Infinity : feature.properties.order,
				distance: distanceTo(point, feature.geometry, (coordinate) => map.project(coordinate)),
			}));
			const nearest = Math.min(REACH, ...lines.map(({ distance }) => distance));
			return lines
				.filter(({ distance }) => distance < REACH && distance <= nearest + SAME_ROAD)
				.reduce((top, current) => (top && top.order >= current.order ? top : current), null)?.id ?? null;
		},
		setSuggestions: (lines, highlighted) => setData("suggestions", collection(lines.map((coordinates, index) =>
			({ ...line(coordinates), properties: { highlighted: index === highlighted } })))),
		setGaps: (lines) => setData("gaps", collection(lines.map(line))),
		setHeatmap: (data) => setData("heatmap", data ?? collection([])),
		fit(coordinates, { animate = false } = {}) {
			const bounds = new maplibregl.LngLatBounds();
			coordinates.forEach(([lon, lat]) => bounds.extend([lon, lat]));
			const { top, right, bottom, left } = insets();
			const padding = { top: top + 40, right: right + 40, bottom: bottom + 40, left: left + 40 };
			map.fitBounds(bounds, { padding, maxZoom: 15, animate, duration: 600 });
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
		/** A name next to the pointer. */
		createLabel() {
			return new maplibregl.Popup({ className: "line-name", closeButton: false, closeOnClick: false, offset: 12 });
		},
		createPopup(content) {
			return new maplibregl.Popup({ offset: 18 }).setDOMContent(content);
		},
	};
}
