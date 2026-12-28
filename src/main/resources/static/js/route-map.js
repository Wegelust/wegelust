import mlcontour from "maplibre-contour";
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
const OSM = '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>';
const WAYMARKED_TRAILS = `<a href="https://cycling.waymarkedtrails.org">Waymarked Trails</a> (CC BY-SA 3.0 DE) ${OSM}`;
const MAPTERHORN = '<a href="https://mapterhorn.com/attribution">© Mapterhorn</a>';
/** More detailed elevation data would show every ditch instead of the hills. */
const TERRAIN_MAXZOOM = 14;
/** Meters between contour lines, by zoom. Few enough to label each of them. Further out they are too dense. */
const CONTOUR_INTERVALS = { 11: [200], 12: [100], 14: [50] };
export const CONTOUR_MINZOOM = 11;
/** Borders on the satellite image, by the admin level of OpenStreetMap: 4 are the federal states, 2 the countries. */
const BORDERS = [
	{ id: "state-borders", level: 4, width: lineWidth(1, 1.75), outlineWidth: lineWidth(2.5, 3.75), dashes: [3, 2] },
	{ id: "country-borders", level: 2, width: lineWidth(1.75, 3), outlineWidth: lineWidth(3.75, 5.5) },
];
const line = (coordinates) => ({ type: "Feature", properties: {}, geometry: { type: "LineString", coordinates } });

/** Dark names with a light halo would be hard to read on a satellite image. */
const SATELLITE_NAMES = {
	"text-color": "#ffffff", "text-halo-color": "rgba(0, 0, 0, 0.75)", "text-halo-width": 1.5, "text-halo-blur": 0.5,
};

/** White slopes suit the pale default map, but would turn a satellite image gray. There they are weaker and in the color of sunlight. */
const RELIEF = {
	standard: { "hillshade-exaggeration": 0.6, "hillshade-highlight-color": "#ffffff", "hillshade-shadow-color": "#000000" },
	satellite: {
		"hillshade-exaggeration": 0.6, "hillshade-highlight-color": "rgba(255, 244, 214, 0.45)", "hillshade-shadow-color": "#000000",
	},
};

/** Further out the roads cannot be recognized on a satellite image, and their numbers would belong to nothing. */
const SATELLITE_ROAD_NUMBERS_MINZOOM = 11;

/** The default map prefers English names. Places without a German one keep their local name. */
function inGerman(textField) {
	const replace = (part) => Array.isArray(part) ? part.map(replace) : part === "name_en" ? "name:de" : part;
	return ["coalesce", ["get", "name:de"], replace(textField)];
}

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
 * Creates the map with hidden layers for other base maps and empty ones for the heatmap, tours, suggestions, the route and gaps in the supply.
 * `insets` tells how many pixels are covered by the controls on each side.
 */
export function createMap(container, insets, { styleUrl, satelliteUrl, cycleRoutesUrl, terrainUrl, longitude, latitude, zoom }) {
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

	/** The layers of the default map. */
	let standardLayers;
	/** Names of places and roads, part of the default map and also shown on the satellite image. */
	let sharedNames;
	/** The satellite image and what is only drawn on top of it. */
	const satelliteLayers = ["satellite"];
	const show = (layer, visible) => map.setLayoutProperty(layer, "visibility", visible ? "visible" : "none");

	const ready = new Promise((resolve) => map.once("style.load", resolve)).then(() => {
		const { layers } = map.getStyle();
		// Names are at the end of the style and stay readable on top of the shaded hills.
		const names = layers[layers.findLastIndex(({ type }) => type !== "symbol") + 1]?.id;
		for (const { id, layout } of layers) {
			if (JSON.stringify(layout?.["text-field"])?.includes('"name_en"')) {
				map.setLayoutProperty(id, "text-field", inGerman(layout["text-field"]));
			}
		}
		standardLayers = layers.filter(({ layout }) => layout?.visibility !== "none").map(({ id }) => id);
		sharedNames = layers.filter((layer) => layer.type === "symbol" && standardLayers.includes(layer.id)
			&& ["place", "transportation_name"].includes(layer["source-layer"]));
		// Tiles are only requested while their layer is visible.
		const addTiles = (id, url, maxzoom, attribution, before) => {
			map.addSource(id, { type: "raster", tiles: [url], tileSize: 256, maxzoom, attribution });
			map.addLayer({ id, type: "raster", source: id, layout: { visibility: "none" } }, before);
		};
		addTiles("satellite", satelliteUrl, 18, "Esri, Maxar, Earthstar Geographics, and the GIS User Community", names);
		map.addSource("terrain", {
			type: "raster-dem", tiles: [terrainUrl], encoding: "terrarium", tileSize: 512, maxzoom: TERRAIN_MAXZOOM,
			attribution: MAPTERHORN,
		});
		map.addLayer({
			id: "hillshading", type: "hillshade", source: "terrain", layout: { visibility: "none" }, paint: RELIEF.standard,
		}, names);
		// The borders of the default map are too dark for a satellite image and include those of districts.
		const borderSource = layers.find((layer) => layer["source-layer"] === "boundary")?.source;
		for (const { id, level, width, outlineWidth, dashes } of borderSource ? BORDERS : []) {
			const border = {
				type: "line", source: borderSource, "source-layer": "boundary",
				// Disputed ones are included, the whole border of the Netherlands is marked as such.
				filter: ["all", ["==", ["get", "admin_level"], level], ["!=", ["get", "maritime"], 1]],
				layout: { visibility: "none", "line-join": "round" },
			};
			map.addLayer({
				...border, id: `${id}-outline`,
				paint: { "line-color": "#000000", "line-opacity": 0.45, "line-width": outlineWidth },
			}, names);
			map.addLayer({
				...border, id,
				paint: { "line-color": token("--color-border-satellite"), "line-width": width, ...(dashes && { "line-dasharray": dashes }) },
			}, names);
			satelliteLayers.push(`${id}-outline`, id);
		}
		// The lines are calculated in the browser, with less detail (overzoom) to make them smoother. Outside of some countries there is only less detailed data.
		const elevation = new mlcontour.DemSource({
			url: terrainUrl, encoding: "terrarium", maxzoom: TERRAIN_MAXZOOM, sparse: true, worker: true,
		});
		elevation.setupMaplibre(maplibregl);
		map.addSource("contours", {
			type: "vector", tiles: [elevation.contourProtocolUrl({ thresholds: CONTOUR_INTERVALS, overzoom: 1 })],
			minzoom: CONTOUR_MINZOOM, maxzoom: 15, attribution: MAPTERHORN,
		});
		map.addLayer({
			id: "contours", type: "line", source: "contours", "source-layer": "contours", minzoom: CONTOUR_MINZOOM,
			layout: { visibility: "none" },
			paint: { "line-opacity": 0.7, "line-width": 1.2 },
		}, names);
		map.addLayer({
			id: "contour-labels", type: "symbol", source: "contours", "source-layer": "contours", minzoom: CONTOUR_MINZOOM,
			layout: {
				visibility: "none", "symbol-placement": "line",
				// the lines are so winding that hardly any label would fit with the default values when zoomed out
				"symbol-spacing": ["step", ["zoom"], 80, 13, 160, 14, 250],
				"text-max-angle": ["step", ["zoom"], 110, 14, 70],
				"text-padding": 10,
				"text-field": ["concat", ["get", "ele"], " m"], "text-font": ["Noto Sans Regular"], "text-size": 11,
			},
			paint: { "text-halo-width": 1.5 },
		}, names);
		addTiles("cycle-routes", cycleRoutesUrl, 18, WAYMARKED_TRAILS);
		for (const source of ["heatmap", "tours", "suggestions", "route", "sections", "highlight", "gaps"]) {
			map.addSource(source, { type: "geojson", data: collection([]) });
		}
		const layout = { "line-cap": "round", "line-join": "round" };
		// Blue lines would get lost on a satellite image and between the cycle routes.
		map.addLayer({
			id: "heatmap-outline", type: "line", source: "heatmap", layout: { ...layout, visibility: "none" },
			paint: {
				"line-color": "#ffffff",
				"line-width": ["interpolate", ["linear"], ["zoom"], 6, 2.5, 14, ["+", 6, ["get", "level"]]],
			},
		});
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
			id: "sections-outline", type: "line", source: "sections", layout,
			paint: { "line-color": "#ffffff", "line-width": lineWidth(5.5, 10) },
		});
		map.addLayer({
			id: "sections", type: "line", source: "sections", layout,
			paint: { "line-color": token("--color-text"), "line-width": lineWidth(3.5, 6) },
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
		/** Shows "standard" or "satellite" below all lines, with the chosen layers on top of it. */
		setBaseMap: (name, { cycleRoutes, hillshading, contours }) => ready.then(() => {
			const satellite = name === "satellite";
			standardLayers.forEach((layer) => show(layer, !satellite));
			satelliteLayers.forEach((layer) => show(layer, satellite));
			for (const { id, paint, minzoom = 0, maxzoom = 24 } of sharedNames) {
				show(id, true);
				// Road numbers have no color of their own, they are on a sign that is readable everywhere.
				if (paint?.["text-color"]) {
					const colors = satellite ? SATELLITE_NAMES : paint;
					Object.keys(SATELLITE_NAMES).forEach((property) => map.setPaintProperty(id, property, colors[property]));
				} else {
					map.setLayerZoomRange(id, satellite ? Math.max(minzoom, SATELLITE_ROAD_NUMBERS_MINZOOM) : minzoom, maxzoom);
				}
			}
			show("hillshading", hillshading);
			Object.entries(satellite ? RELIEF.satellite : RELIEF.standard)
				.forEach(([property, value]) => map.setPaintProperty("hillshading", property, value));
			const contourColor = token(satellite ? "--color-contour-satellite" : "--color-contour");
			show("contours", contours);
			show("contour-labels", contours);
			map.setPaintProperty("contours", "line-color", contourColor);
			map.setPaintProperty("contour-labels", "text-color", contourColor);
			map.setPaintProperty("contour-labels", "text-halo-color", satellite ? "#000000" : "#ffffff");
			show("cycle-routes", cycleRoutes);
			show("heatmap-outline", satellite || cycleRoutes);
		}),
		setRoute: (coordinates) => setData("route", collection(coordinates.length > 1 ? [line(coordinates)] : [])),
		setTours: (data) => setData("tours", data ?? collection([])),
		/** The selected tour is drawn as the route, the others and the heatmap step back behind it. */
		setSelectedTour: (id, dimmed) => ready.then(() => {
			for (const layer of ["tours-outline", "tours"]) {
				map.setFilter(layer, id === null ? null : ["!=", ["id"], id]);
				map.setPaintProperty(layer, "line-opacity", dimmed ? 0.35 : 1);
			}
			map.setPaintProperty("heatmap", "line-opacity", dimmed ? 0.35 : 1);
		}),
		setRouteColor: (color) => ready.then(() => map.setPaintProperty("route", "line-color", color)),
		setHighlight: (coordinates, color) => setData("highlight",
			collection(coordinates ? [{ ...line(coordinates), properties: { color } }] : [])),
		/** Emphasizes parts of the route, independent of a highlighted tour. */
		setSections: (lines) => setData("sections", collection(lines.map(line))),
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
		fit(coordinates, { animate = false, maxZoom = 15 } = {}) {
			const bounds = new maplibregl.LngLatBounds();
			coordinates.forEach(([lon, lat]) => bounds.extend([lon, lat]));
			const { top, right, bottom, left } = insets();
			const padding = { top: top + 40, right: right + 40, bottom: bottom + 40, left: left + 40 };
			map.fitBounds(bounds, { padding, maxZoom, animate, duration: 600 });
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
		/** A button below those for zooming. The result shows or hides it. */
		addButton(title, icon, onClick) {
			const container = document.createElement("div");
			container.className = "maplibregl-ctrl maplibregl-ctrl-group";
			container.hidden = true;
			const button = document.createElement("button");
			button.type = "button";
			button.className = "map-button";
			button.title = title;
			button.setAttribute("aria-label", title);
			button.innerHTML = icon;
			button.addEventListener("click", onClick);
			container.append(button);
			map.addControl({ onAdd: () => container, onRemove: () => container.remove() }, "top-right");
			return (visible) => {
				container.hidden = !visible;
			};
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
