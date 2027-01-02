import mlcontour from "maplibre-contour";
import * as maplibregl from "maplibre-gl";
import { SEARCH_COLORS, SLOPE_COLORS, SLOPE_START, TOUR_COLORS, TRAIL_COLORS, token } from "./colors.js";
import { addCyclingMap } from "./cycling-map.js";

const VIEW_KEY = "radtour.map-view";
/** The route is wider while it is planned, to recognize the colors of its slopes. */
const PLANNED_WIDTH = { outline: [5.5, 10], line: [3.5, 6] };
/** Of the selected day of a trip, in the color of the day. */
const SELECTED_DAY_OUTLINE = [8, 13];
/** Thinner when zoomed out, so that tours close to each other do not become a blot. */
const lineWidth = (country, region) => ["interpolate", ["linear"], ["zoom"], 5, country, 10, region];
/** Many tours together would cover the map when zoomed out. There they are thin and let it shine through, those on top of each other less. */
const toursByZoom = (country, near) => ["interpolate", ["linear"], ["zoom"], 6, country, 12, near];
const toursOpacity = (dimmed) => (dimmed ? DIMMED_OPACITY : toursByZoom(0.75, 1));
/** Flat and downhill parts have the color of the route. */
const slopeColor = (color) => ["interpolate", ["linear"], ["coalesce", ["get", "slope"], 0],
	0, color, 0.5, SLOPE_START, ...SLOPE_COLORS.flatMap((slope, index) => [index + 1, slope])];
/** The days of a trip have their own colors. */
const routeColor = (color) => ["coalesce", ["get", "color"], slopeColor(color)];
const collection = (features) => ({ type: "FeatureCollection", features });
/** How far from a line the pointer may be, in pixels. */
const REACH = 8;
/** Lines closer to each other than this are on the same road, in pixels. */
const SAME_ROAD = 2;
/** A dragged marker closer than this to the edge of the visible map moves the map, in pixels. */
const EDGE = 60;
/** Distance of a dragged marker to that edge when the pointer is beyond it, in pixels. */
const EDGE_MARGIN = 14;
/** How fast the map moves at first when the marker is at the very edge, in pixels per second. */
const EDGE_SPEED = 150;
/** How fast it becomes after a while. Faster when zoomed in, where the same distance is more pixels. In between it is interpolated. */
const EDGE_FULL_SPEED = { far: { zoom: 8, speed: 500 }, near: { zoom: 14, speed: 1600 } };
/** Up to this distance the map only slides to a place, in widths of the map. */
const NEAR = 1.5;
/** How long that takes, in milliseconds and for each width. */
const SLIDE = { base: 700, distance: 400 };
/** How long it flies to all others: for each level of the zoom and each doubling of the distance a bit longer. */
const FLIGHT = { max: 2000, base: 600, zoom: 130, distance: 200 };

/** Starts and ends gently, without becoming too fast in between. */
const easeInOut = (t) => (1 - Math.cos(Math.PI * t)) / 2;

/** The map becomes faster after this delay, and reaches the full speed after the duration that follows, in milliseconds. */
const EDGE_ACCELERATION = { delay: 500, duration: 1700 };
/** A mouse wheel or trackpad may still turn for a moment. A longer pause than this ends that, in milliseconds. */
const SCROLL_PAUSE = 150;
/** Length of the equator in meters, and its width on the map with zoom 0 in pixels. */
const EQUATOR = 40_075_017;
const WORLD_SIZE = 512;
/** Height of a line for browsers that scroll by lines, in pixels. */
const SCROLL_LINE = 40;
/** Of the part of the route that is about to be replaced, and of the preview that replaces it or leads to a remembered place. */
const FADED_OPACITY = 0.3;
const PREVIEW_OPACITY = 0.6;
/** Of a line while something is calculated for it, and how long it takes to get there, in milliseconds. */
const PULSE_OPACITY = 0.35;
const PULSE_DURATION = 800;
/** Of the other lines behind a selected tour. */
const DIMMED_OPACITY = 0.35;
/** How long the ridden ways take to appear and to disappear, in milliseconds. */
const HEATMAP_FADE_IN = 400;
const HEATMAP_FADE_OUT = 150;
/** Lets the map shine through the ridden ways. */
const HEATMAP_OPACITY = 0.7;
/** How strong the ways glow, by how often they were ridden. */
const HEAT_WEIGHTS = [0.3, 0.5, 0.75, 1];
/** Meters between the points that make up a glowing way. The server sends one every 25 meters. */
const HEAT_STEP = 12.5;
/** Between the middle of a pin and the label next to it, and between that and a line, in pixels. */
const PIN_RADIUS = 20;
const LINE_MARGIN = 5;
const OSM = '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>';
const WAYMARKED_TRAILS = `<a href="https://cycling.waymarkedtrails.org">Waymarked Trails</a> (CC BY-SA 3.0 DE) ${OSM}`;
const MAPTERHORN = '<a href="https://mapterhorn.com/attribution">© Mapterhorn</a>';
/** More detailed elevation data would show every ditch instead of the hills. */
const TERRAIN_MAXZOOM = 14;
/** Mountains in 3D are a bit higher than in reality, otherwise low ones could hardly be seen. */
const TERRAIN_EXAGGERATION = 1.3;
/** Angle of the map in degrees when they are switched on. It is also the largest one, so the horizon is never visible. */
const TERRAIN_PITCH = 60;
/** Meters between contour lines, by zoom. Few enough to label each of them. Further out they are too dense. */
const CONTOUR_INTERVALS = { 11: [200], 12: [100], 14: [50] };
export const CONTOUR_MINZOOM = 11;
/** Further out the tiles of the default map contain hardly any trails. */
export const TRAILS_MINZOOM = 12;
/** The values are "0" to "6", some with a plus or minus. */
const TRAIL_LEVEL = ["slice", ["get", "mtb_scale"], 0, 1];
const TRAIL_LEVELS = ["0", "1", "2", "3", "4", "5", "6"];
/** Ways where cycling is known to be forbidden are not offered. */
const TRAIL_ALLOWED = ["all", ["!=", ["get", "bicycle"], "no"],
	["any", ["!=", ["get", "access"], "no"], ["in", ["coalesce", ["get", "bicycle"], ""], ["literal", ["yes", "designated", "permissive"]]]]];
const HAS_LEVEL = ["in", ["slice", ["coalesce", ["get", "mtb_scale"], ""], 0, 1], ["literal", TRAIL_LEVELS]];
const IS_TRAIL = ["all", TRAIL_ALLOWED, HAS_LEVEL];
/** Nobody has entered yet how difficult these paths are. */
const IS_UNKNOWN_TRAIL = ["all", TRAIL_ALLOWED, ["!", HAS_LEVEL], ["==", ["get", "class"], "path"],
	["==", ["get", "subclass"], "path"], ["!=", ["get", "surface"], "paved"]];
const TRAIL_LAYERS = ["mtb-trails-unknown", "mtb-trails-outline", "mtb-trails", "mtb-trails-labels"];
/** Borders on the satellite image, by the admin level of OpenStreetMap: 4 are the federal states, 2 the countries. */
const BORDERS = [
	{ id: "state-borders", level: 4, width: lineWidth(1, 1.75), outlineWidth: lineWidth(2.5, 3.75), dashes: [3, 2] },
	{ id: "country-borders", level: 2, width: lineWidth(1.75, 3), outlineWidth: lineWidth(3.75, 5.5) },
];
/** Zooms at which the glow is calculated, in between it is interpolated. */
const HEAT_ZOOMS = Array.from({ length: 19 }, (_, index) => index + 4);
const byZoom = (value) => ["interpolate", ["exponential", 2], ["zoom"], ...HEAT_ZOOMS.flatMap((zoom) => [zoom, value(zoom)])];
/** In pixels. When zoomed in it grows with the map, otherwise the points would become visible. */
const heatRadius = (zoom) => zoom < 15 ? zoom + 1 : 16 * 2 ** (zoom - 15);
/** The closer the points are on the screen the weaker is each of them, so that a way glows the same at every zoom. */
function heatIntensity(zoom) {
	const metersPerPixel = EQUATOR * Math.cos(50 * Math.PI / 180) / (WORLD_SIZE * 2 ** zoom);
	// MapLibre draws a bell curve with a standard deviation of a third of the radius
	return 3 * HEAT_STEP / metersPerPixel / heatRadius(zoom);
}
/** From transparent to the color of the ways that were ridden most. */
const heatColor = (name) => ["interpolate", ["linear"], ["heatmap-density"], 0, `${token(`${name}-1`)}00`,
	...HEAT_WEIGHTS.flatMap((weight, index) => [weight, token(`${name}-${index + 1}`)])];

/** The glow consists of points. Those where two sections meet must not count twice. */
function heatPoints({ features }) {
	const seen = new Set();
	return collection(features.map(({ properties, geometry }) => {
		const points = geometry.coordinates.flatMap(([lon, lat], index, all) => index === 0 ? [[lon, lat]]
			: [[(all[index - 1][0] + lon) / 2, (all[index - 1][1] + lat) / 2], [lon, lat]]);
		const coordinates = points.filter((point) => {
			const key = point.join();
			return !seen.has(key) && seen.add(key);
		});
		return { type: "Feature", properties, geometry: { type: "MultiPoint", coordinates } };
	}));
}
/** The size of the icons for the supplies of suggested round trips, in pixels. */
const SUPPLY_ICON = 26;

/** White on the route, it points to where the route leads. */
function directionImage() {
	const size = 20;
	const canvas = document.createElement("canvas");
	canvas.width = size;
	canvas.height = size;
	const context = canvas.getContext("2d");
	context.strokeStyle = "#ffffff";
	context.lineWidth = 4;
	context.lineCap = "round";
	context.lineJoin = "round";
	context.beginPath();
	context.moveTo(7, 4.5);
	context.lineTo(13, 10);
	context.lineTo(7, 15.5);
	context.stroke();
	return context.getImageData(0, 0, size, size);
}

/** An icon in a circle with a colored edge, which looks like the marker of a place. */
function supplyImage(icon, color) {
	const scale = 2;
	const canvas = document.createElement("canvas");
	canvas.width = SUPPLY_ICON * scale;
	canvas.height = SUPPLY_ICON * scale;
	const context = canvas.getContext("2d");
	context.scale(scale, scale);
	const middle = SUPPLY_ICON / 2;
	context.beginPath();
	context.arc(middle, middle, middle - 1.5, 0, 2 * Math.PI);
	context.fillStyle = "#ffffff";
	context.fill();
	context.lineWidth = 2.5;
	context.strokeStyle = color;
	context.stroke();
	context.font = "13px sans-serif";
	context.textAlign = "center";
	context.textBaseline = "middle";
	context.fillStyle = "#000000";
	context.fillText(icon, middle, middle + 1);
	return context.getImageData(0, 0, canvas.width, canvas.height);
}

const line = (coordinates) => ({ type: "Feature", properties: {}, geometry: { type: "LineString", coordinates } });

/** Esri wants to be named together with the sources of its images. */
const ESRI = '<a href="https://www.esri.com" target="_blank" rel="noopener">Powered by Esri</a>: Maxar, Earthstar Geographics, and the GIS User Community';
/** Dark names with a light halo would be hard to read on a satellite image. */
const SATELLITE_NAMES = {
	"text-color": "#ffffff", "text-halo-color": "rgba(0, 0, 0, 0.75)", "text-halo-width": 1.5, "text-halo-blur": 0.5,
};

/** White slopes suit the pale default map, but would turn a satellite image gray. There they are weaker and in the color of sunlight. */
const RELIEF = {
	standard: { "hillshade-highlight-color": "#ffffff", "hillshade-shadow-color": "#000000" },
	satellite: { "hillshade-highlight-color": "rgba(255, 244, 214, 0.45)", "hillshade-shadow-color": "#000000" },
};
/** What makes each layer more or less opaque, with the values for a fully opaque one. MapLibre has no opacity for shaded hills. */
const OPACITIES = {
	cycleRoutes: { "cycle-routes": { "raster-opacity": 1 } },
	mtbTrails: {
		"mtb-trails-unknown": { "line-opacity": 0.8 }, "mtb-trails-outline": { "line-opacity": 0.8 },
		"mtb-trails": { "line-opacity": 1 }, "mtb-trails-labels": { "text-opacity": 1 },
	},
	hillshading: { hillshading: { "hillshade-exaggeration": 0.6 } },
	contours: { contours: { "line-opacity": 0.7 }, "contour-labels": { "text-opacity": 1 } },
};

/** Further out the roads cannot be recognized on a satellite image, and their numbers would belong to nothing. */
const SATELLITE_ROAD_NUMBERS_MINZOOM = 11;

/** The default map prefers English names. Places without a German one keep their local name. */
function inGerman(textField) {
	const replace = (part) => Array.isArray(part) ? part.map(replace) : part === "name_en" ? "name:de" : part;
	return ["coalesce", ["get", "name:de"], replace(textField)];
}

export function useGermanNames(map) {
	for (const { id, layout } of map.getStyle().layers) {
		if (JSON.stringify(layout?.["text-field"])?.includes('"name_en"')) {
			map.setLayoutProperty(id, "text-field", inGerman(layout["text-field"]));
		}
	}
}

function storedView() {
	try {
		return JSON.parse(localStorage.getItem(VIEW_KEY));
	} catch {
		return null;
	}
}

/** How many pixels of the line between two points are in the box. */
function lengthInBox(a, b, { left, right, top, bottom }) {
	if (Math.max(a.x, b.x) < left || Math.min(a.x, b.x) > right || Math.max(a.y, b.y) < top || Math.min(a.y, b.y) > bottom) {
		return 0;
	}
	// the shares of the line where it enters and leaves the box
	let [start, end] = [0, 1];
	for (const [from, to, low, high] of [[a.x, b.x, left, right], [a.y, b.y, top, bottom]]) {
		if (from !== to) {
			const [t1, t2] = [(low - from) / (to - from), (high - from) / (to - from)];
			start = Math.max(start, Math.min(t1, t2));
			end = Math.min(end, Math.max(t1, t2));
		}
	}
	return Math.max(end - start, 0) * Math.hypot(b.x - a.x, b.y - a.y);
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

/** Half a cosine wave from 0 to 1, which starts and ends gently. */
const ease = (progress) => (1 - Math.cos(Math.PI * Math.min(Math.max(progress, 0), 1))) / 2;

/** From -1 at the lower to 1 at the upper edge, and 0 in between. */
const towardsEdge = (value, lower, upper) => ease((value - upper + EDGE) / EDGE) - ease((lower + EDGE - value) / EDGE);

/** Pixels per second at the very edge, after the marker has been held there for some milliseconds. */
function edgeSpeed(heldFor, zoom) {
	const { far, near } = EDGE_FULL_SPEED;
	const closeness = Math.min(Math.max((zoom - far.zoom) / (near.zoom - far.zoom), 0), 1);
	const fullSpeed = far.speed + (near.speed - far.speed) * closeness;
	return EDGE_SPEED + (fullSpeed - EDGE_SPEED) * ease((heldFor - EDGE_ACCELERATION.delay) / EDGE_ACCELERATION.duration);
}

/**
 * Scrolling zooms, which is left to MapLibre, or moves the map if `mode.scrolling` is "MOVE". Then it still zooms with ctrl
 * or cmd, and moves sideways with shift.
 * It is the same for mouse and trackpad, because browsers do not tell them apart.
 * While a marker is held this also works when the pointer is not on the map.
 */
function moveMapByScrolling(map, hold, mode) {
	let lastZoom = -Infinity;
	window.addEventListener("wheel", (event) => {
		if (mode.scrolling !== "MOVE" || (!hold.active && !map.getContainer().contains(event.target))) {
			return;
		}
		// the momentum after cmd has been released still zooms
		if (event.metaKey || (!event.ctrlKey && event.timeStamp - lastZoom < SCROLL_PAUSE)) {
			lastZoom = event.timeStamp;
			return;
		}
		// browsers also report pinching as scrolling with this key
		if (event.ctrlKey) {
			return;
		}
		event.preventDefault();
		event.stopPropagation();
		const unit = event.deltaMode === WheelEvent.DOM_DELTA_PIXEL ? 1 : SCROLL_LINE;
		const [x, y] = [event.deltaX * unit, event.deltaY * unit];
		// some browsers already swap the directions
		map.panBy(event.shiftKey && x === 0 ? [y, 0] : [x, y], { animate: false });
	}, { capture: true, passive: false });
}

/** Safari has its own events for pinching on a trackpad, which MapLibre does not know. */
function zoomByPinchingInSafari(map) {
	// touchscreens also send them, but there MapLibre recognizes the fingers
	if (!("GestureEvent" in window) || navigator.maxTouchPoints > 0) {
		return;
	}
	const container = map.getCanvasContainer();
	let zoom = 0;
	container.addEventListener("gesturestart", (event) => {
		event.preventDefault();
		zoom = map.getZoom();
	});
	container.addEventListener("gesturechange", (event) => {
		event.preventDefault();
		const { left, top } = container.getBoundingClientRect();
		const around = map.unproject([event.clientX - left, event.clientY - top]);
		map.easeTo({ zoom: zoom + Math.log2(event.scale), around, animate: false });
	});
}

/**
 * Keeps the marker below the pointer while it is held, no matter how the map moves.
 * At the edge of the visible part it moves the map. The closer to the edge and the longer it is held there, the faster.
 * The marker stays visible when the pointer leaves the map.
 * It fires "move" whenever it gets to another place while it is held, also when only the map moves.
 */
function makeHoldable(map, marker, insets, hold) {
	const pin = marker.getElement();
	let pointer = null;
	let dragged = false;
	let mapMoved = false;
	let frame = null;
	let position = null;
	let direction = null;

	function stop() {
		cancelAnimationFrame(frame);
		frame = null;
	}

	/** The part of the map that is not covered, or all of it if the point is in a gap next to the controls or outside of the map. */
	function visibleArea({ x, y }) {
		const box = map.getContainer().getBoundingClientRect();
		const { right, bottom, left } = insets();
		const area = { left, right: box.width - right, top: 0, bottom: box.height - bottom };
		const onMap = map.getContainer().contains(document.elementFromPoint(box.left + x, box.top + y));
		const inGap = onMap && (x < area.left || x > area.right || y > area.bottom);
		const outside = x < 0 || x >= box.width || y < 0 || y >= box.height;
		return { onMap, area: inGap || outside ? { left: 0, right: box.width, top: 0, bottom: box.height } : area };
	}

	function follow() {
		mapMoved = true;
		marker.setLngLat(map.unproject(position));
		marker.fire("move");
	}

	function move(start, previous = start) {
		frame = requestAnimationFrame((now) => {
			if (!pin.isConnected) {
				stop();
				return;
			}
			// a delayed frame must not make the map jump
			const distance = edgeSpeed(now - start, map.getZoom()) * Math.min(now - previous, 50) / 1000;
			map.panBy([direction.x * distance, direction.y * distance], { animate: false });
			move(start, now);
		});
	}

	function release(event) {
		if (event.pointerId !== pointer) {
			return;
		}
		window.removeEventListener("pointerup", release);
		window.removeEventListener("pointercancel", release);
		map.off("move", follow);
		hold.active = false;
		stop();
		if (!dragged && !mapMoved) {
			return;
		}
		// the end of a move is not a click, which would add a waypoint
		const suppress = (click) => click.stopPropagation();
		window.addEventListener("click", suppress, { capture: true, once: true });
		setTimeout(() => window.removeEventListener("click", suppress, { capture: true }));
		// for MapLibre the marker has not been moved if only the map has
		if (!dragged && pin.isConnected) {
			marker.fire("dragend");
		}
	}

	// also receives the events of the mouse outside of the map
	pin.addEventListener("pointerdown", (event) => {
		if (event.button === 0 && event.isPrimary) {
			hold.active = true;
			pointer = event.pointerId;
			dragged = false;
			mapMoved = false;
			position = map.project(marker.getLngLat());
			map.on("move", follow);
			// not on the marker, which may be replaced while it is held
			window.addEventListener("pointerup", release);
			window.addEventListener("pointercancel", release);
			pin.setPointerCapture(event.pointerId);
		}
	});
	marker.on("dragstart", () => {
		dragged = true;
	});
	marker.on("dragend", stop);
	marker.on("drag", () => {
		// a marker can also be moved with the keyboard
		if (!hold.active) {
			return;
		}
		position = map.project(marker.getLngLat());
		const { onMap, area } = visibleArea(position);
		direction = {
			x: towardsEdge(position.x, area.left, area.right),
			y: towardsEdge(position.y, area.top, area.bottom),
		};
		if (!onMap) {
			position.x = Math.min(Math.max(position.x, area.left + EDGE_MARGIN), area.right - EDGE_MARGIN);
			position.y = Math.min(Math.max(position.y, area.top + EDGE_MARGIN), area.bottom - EDGE_MARGIN);
			marker.setLngLat(map.unproject(position));
		}
		marker.fire("move");
		if (!direction.x && !direction.y) {
			stop();
		} else if (frame === null) {
			move(performance.now());
		}
	});
}

/** As far as the map goes to the north and south. */
const WORLD = [[-180, -85.06], [180, -85.06], [180, 85.06], [-180, 85.06], [-180, -85.06]];

/**
 * Creates the map with hidden layers for other base maps and empty ones for the heatmap, tours, suggestions with their supplies, detours and the route.
 * `insets` tells how many pixels are covered by the controls on each side.
 */
export function createMap(container, insets, { styleUrl, satelliteUrl, cycleRoutesUrl, terrainUrl, longitude, latitude, zoom, scrolling, mapStyle }) {
	const map = new maplibregl.Map({
		container,
		style: styleUrl,
		...(storedView() ?? { center: [Number(longitude), Number(latitude)], zoom: Number(zoom) }),
		attributionControl: { customAttribution: "Routing: BRouter" },
	});
	map.addControl(new maplibregl.NavigationControl(), "top-right");
	map.addControl(new maplibregl.ScaleControl());
	/** Whether a marker is held with the pointer. */
	const hold = { active: false };
	/** What scrolling does, "ZOOM" or "MOVE", and the look of the map, "CYCLING" or "CLASSIC". */
	const mode = { scrolling, mapStyle };
	moveMapByScrolling(map, hold, mode);
	zoomByPinchingInSafari(map);
	map.on("moveend", () => {
		localStorage.setItem(VIEW_KEY, JSON.stringify({
			center: map.getCenter().toArray(), zoom: map.getZoom(), bearing: map.getBearing(), pitch: map.getPitch(),
		}));
	});

	/** The layers of the default map. */
	let standardLayers;
	/** Names of places and roads, part of the default map and also shown on the satellite image. */
	let sharedNames;
	/** The satellite image and what is only drawn on top of it. */
	const satelliteLayers = ["satellite"];
	let satelliteShown = false;
	/** Turns the default map into the one for bikes, or back. */
	let showCyclingMap;
	const applyMapStyle = () => showCyclingMap(!satelliteShown && mode.mapStyle === "CYCLING");
	const show = (layer, visible) => map.setLayoutProperty(layer, "visibility", visible ? "visible" : "none");

	const ready = new Promise((resolve) => map.once("style.load", resolve)).then(() => {
		const { layers } = map.getStyle();
		// Names are at the end of the style and stay readable on top of the shaded hills.
		const names = layers[layers.findLastIndex(({ type }) => type !== "symbol") + 1]?.id;
		useGermanNames(map);
		standardLayers = layers.filter(({ layout }) => layout?.visibility !== "none").map(({ id }) => id);
		sharedNames = layers.filter((layer) => layer.type === "symbol" && standardLayers.includes(layer.id)
			&& ["place", "transportation_name"].includes(layer["source-layer"]));
		showCyclingMap = addCyclingMap(map, layers, names);
		// Tiles are only requested while their layer is visible.
		const addTiles = (id, url, maxzoom, attribution, before) => {
			map.addSource(id, { type: "raster", tiles: [url], tileSize: 256, maxzoom, attribution });
			map.addLayer({ id, type: "raster", source: id, layout: { visibility: "none" } }, before);
		};
		if (satelliteUrl) {
			addTiles("satellite", satelliteUrl, 18, ESRI, names);
		} else {
			satelliteLayers.length = 0;
		}
		// The shaded hills would be less detailed if they shared a source with the mountains in 3D.
		for (const id of ["terrain", "terrain-3d"]) {
			map.addSource(id, {
				type: "raster-dem", tiles: [terrainUrl], encoding: "terrarium", tileSize: 512, maxzoom: TERRAIN_MAXZOOM,
				attribution: MAPTERHORN,
			});
		}
		map.addLayer({
			id: "hillshading", type: "hillshade", source: "terrain", layout: { visibility: "none" }, paint: { ...RELIEF.standard, ...OPACITIES.hillshading.hillshading },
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
			paint: { ...OPACITIES.contours.contours, "line-width": 1.2 },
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
		// The tiles of the default map tell how difficult the trails are. Another style may have none.
		const roadSource = layers.find((layer) => layer["source-layer"] === "transportation")?.source;
		if (roadSource) {
			const trail = {
				type: "line", source: roadSource, "source-layer": "transportation", minzoom: TRAILS_MINZOOM, filter: IS_TRAIL,
				layout: { visibility: "none", "line-cap": "round", "line-join": "round" },
			};
			const width = (far, near) => ["interpolate", ["linear"], ["zoom"], TRAILS_MINZOOM, far, 16, near];
			map.addLayer({
				...trail, id: "mtb-trails-unknown", filter: IS_UNKNOWN_TRAIL, layout: { ...trail.layout, "line-cap": "butt" },
				paint: { ...OPACITIES.mtbTrails["mtb-trails-unknown"], "line-width": width(1, 2), "line-dasharray": [3, 2] },
			}, names);
			map.addLayer({
				...trail, id: "mtb-trails-outline",
				paint: { ...OPACITIES.mtbTrails["mtb-trails-outline"], "line-color": "#ffffff", "line-width": width(3, 6.5) },
			}, names);
			map.addLayer({
				...trail, id: "mtb-trails",
				paint: {
					"line-color": ["match", TRAIL_LEVEL, ...TRAIL_COLORS.slice(0, -1).flatMap((color, level) => [String(level), color]), TRAIL_COLORS.at(-1)],
					"line-width": width(1.75, 4),
				},
			}, names);
			// not everybody can tell the colors apart
			map.addLayer({
				id: "mtb-trails-labels", type: "symbol", source: roadSource, "source-layer": "transportation", minzoom: 14, filter: IS_TRAIL,
				layout: {
					visibility: "none", "symbol-placement": "line", "symbol-spacing": 200,
					"text-field": ["concat", "S", ["get", "mtb_scale"]], "text-font": ["Noto Sans Regular"], "text-size": 11,
				},
				paint: { "text-color": "#1d1a1f", "text-halo-color": "#ffffff", "text-halo-width": 1.75 },
			}, names);
		}
		if (cycleRoutesUrl) {
			addTiles("cycle-routes", cycleRoutesUrl, 18, WAYMARKED_TRAILS);
		}
		for (const source of ["heatmap", "tours", "suggestions", "supplies", "original", "detours", "route", "preview", "insertion", "sections", "highlight", "uncovered", "covered"]) {
			map.addSource(source, { type: "geojson", data: collection([]) });
		}
		const layout = { "line-cap": "round", "line-join": "round" };
		// A soft glow below all lines and names, to not be mistaken for a route.
		map.addLayer({
			id: "heatmap",
			type: "heatmap",
			source: "heatmap",
			paint: {
				"heatmap-weight": ["match", ["get", "level"], ...HEAT_WEIGHTS.slice(0, -1).flatMap((weight, index) => [index + 1, weight]), HEAT_WEIGHTS.at(-1)],
				"heatmap-radius": byZoom(heatRadius),
				"heatmap-intensity": byZoom(heatIntensity),
				"heatmap-color": heatColor("--color-heat"),
				"heatmap-opacity": 0,
			},
		}, names);
		const toursLayout = { ...layout, "line-sort-key": ["get", "order"] };
		map.addLayer({
			id: "tours-outline", type: "line", source: "tours", layout: toursLayout,
			paint: { "line-color": "#ffffff", "line-width": toursByZoom(2.25, 7), "line-opacity": toursOpacity(false) },
		});
		map.addLayer({
			id: "tours", type: "line", source: "tours", layout: toursLayout,
			paint: {
				"line-color": ["match", ["get", "color"], ...TOUR_COLORS.flatMap((color, index) => [index, color]), token("--color-route")],
				"line-width": toursByZoom(1.25, 3.5),
				"line-opacity": toursOpacity(false),
			},
		});
		const highlighted = ["get", "highlighted"];
		// dots, to tell it apart from what can be chosen
		const suggestionsLayout = { ...layout, "line-sort-key": ["get", "order"] };
		const suggestionsOpacity = ["case", ["get", "dimmed"], DIMMED_OPACITY, 1];
		const suggestionsPaint = { "line-color": ["get", "color"], "line-width": ["case", highlighted, 5, 3], "line-opacity": suggestionsOpacity };
		const dashed = ["to-boolean", ["get", "dashed"]];
		map.addLayer({
			id: "suggestions-outline", type: "line", source: "suggestions", layout: suggestionsLayout,
			paint: { "line-color": "#ffffff", "line-width": ["case", highlighted, 9, 5], "line-opacity": suggestionsOpacity },
		});
		map.addLayer({
			id: "suggestions", type: "line", source: "suggestions", layout: suggestionsLayout, filter: ["!", dashed],
			paint: suggestionsPaint,
		});
		// dashes cannot depend on the line, so they need their own layer
		map.addLayer({
			id: "suggestions-dashed", type: "line", source: "suggestions", layout: { ...suggestionsLayout, "line-cap": "butt" }, filter: dashed,
			paint: { ...suggestionsPaint, "line-dasharray": [2.5, 1.5] },
		});
		// where the icons are too close to each other only the dots remain
		map.addLayer({
			id: "supplies-dots", type: "circle", source: "supplies", layout: { "circle-sort-key": ["get", "order"] },
			paint: {
				"circle-radius": 4, "circle-color": ["get", "color"], "circle-opacity": suggestionsOpacity,
				"circle-stroke-width": 1.5, "circle-stroke-color": "#ffffff", "circle-stroke-opacity": suggestionsOpacity,
			},
		});
		map.addLayer({
			id: "supplies", type: "symbol", source: "supplies",
			// those of the emphasized round trip are placed first
			layout: { "icon-image": ["get", "image"], "icon-padding": 0, "symbol-sort-key": ["-", 0, ["get", "order"]] },
			paint: { "icon-opacity": suggestionsOpacity },
		});
		// each line has its own source, because its gradient is the same for all lines of a layer
		SEARCH_COLORS.forEach((_, index) => {
			const id = `search-${index}`;
			map.addSource(id, { type: "geojson", data: collection([]), lineMetrics: true });
			const invisible = ["interpolate", ["linear"], ["line-progress"], 0, "#ffffff00", 1, "#ffffff00"];
			map.addLayer({
				id: `${id}-glow`, type: "line", source: id, layout,
				paint: { "line-gradient": invisible, "line-width": 14, "line-blur": 12, "line-opacity": 0.6 },
			});
			map.addLayer({ id, type: "line", source: id, layout, paint: { "line-gradient": invisible, "line-width": 3 } });
		});
		// below the route, so that only what differs from it is visible
		map.addLayer({
			id: "original-outline", type: "line", source: "original", layout,
			paint: { "line-color": "#ffffff", "line-width": lineWidth(...PLANNED_WIDTH.outline) },
		});
		map.addLayer({
			id: "original", type: "line", source: "original", layout,
			paint: { "line-color": token("--color-text-muted"), "line-width": lineWidth(...PLANNED_WIDTH.line) },
		});
		const detoursLayout = { "line-join": "round", "line-sort-key": ["to-number", highlighted] };
		const detourOpacity = ["case", highlighted, 1, PREVIEW_OPACITY];
		map.addLayer({
			id: "detours-outline", type: "line", source: "detours", layout: detoursLayout,
			paint: { "line-color": "#ffffff", "line-width": lineWidth(4.5, 8), "line-opacity": detourOpacity },
		});
		map.addLayer({
			id: "detours", type: "line", source: "detours", layout: detoursLayout,
			paint: { "line-color": token("--color-route"), "line-width": lineWidth(2.5, 4), "line-opacity": detourOpacity, "line-dasharray": [2, 1.5] },
		});
		const routeOpacity = ["case", ["to-boolean", ["get", "faded"]], FADED_OPACITY, 1];
		// only the planned route has slopes, the uphill ones stay visible where it uses a road in both directions
		const routeLayout = { ...layout, "line-sort-key": ["coalesce", ["get", "slope"], 0] };
		const routeWidth = (planned, other) => lineWidth(...planned.map((width, index) => ["case", ["any", ["has", "slope"], ["has", "color"]], width, other[index]]));
		map.addLayer({
			id: "route-outline", type: "line", source: "route", layout: routeLayout,
			paint: {
				"line-color": ["coalesce", ["get", "outline"], "#ffffff"],
				"line-width": lineWidth(...[0, 1].map((index) => ["case", ["has", "outline"], SELECTED_DAY_OUTLINE[index],
					["any", ["has", "slope"], ["has", "color"]], PLANNED_WIDTH.outline[index], [4.5, 8][index]])),
				"line-opacity": routeOpacity,
			},
		});
		map.addLayer({
			id: "route", type: "line", source: "route", layout: routeLayout,
			paint: { "line-color": routeColor(token("--color-route")), "line-width": routeWidth(PLANNED_WIDTH.line, [2.5, 4]), "line-opacity": routeOpacity },
		});
		map.addImage("direction", directionImage(), { pixelRatio: 2 });
		map.addLayer({
			id: "route-direction", type: "symbol", source: "route",
			layout: {
				visibility: "none", "symbol-placement": "line", "symbol-spacing": 46, "icon-image": "direction", "icon-padding": 0,
				"icon-allow-overlap": true, "icon-ignore-placement": true,
			},
			paint: { "icon-opacity": routeOpacity },
		});
		map.addLayer({
			id: "preview-outline", type: "line", source: "preview", layout,
			paint: { "line-color": "#ffffff", "line-width": lineWidth(...PLANNED_WIDTH.outline), "line-opacity": PREVIEW_OPACITY },
		});
		map.addLayer({
			id: "preview", type: "line", source: "preview", layout,
			paint: { "line-color": token("--color-route"), "line-width": lineWidth(...PLANNED_WIDTH.line), "line-opacity": PREVIEW_OPACITY },
		});
		map.addLayer({
			id: "insertion-outline", type: "line", source: "insertion", layout: { "line-join": "round" },
			paint: { "line-color": "#ffffff", "line-width": lineWidth(4.5, 8), "line-opacity": PREVIEW_OPACITY },
		});
		map.addLayer({
			id: "insertion", type: "line", source: "insertion", layout: { "line-join": "round" },
			paint: { "line-color": token("--color-route"), "line-width": lineWidth(2.5, 4), "line-opacity": PREVIEW_OPACITY, "line-dasharray": [2, 1.5] },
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
		// above everything else, also the names are darker there
		map.addLayer({
			id: "uncovered", type: "fill", source: "uncovered",
			// otherwise the borders of the tiles would be visible
			paint: { "fill-color": token("--color-text"), "fill-opacity": 0.5, "fill-antialias": false },
		});
		map.addLayer({
			id: "covered", type: "line", source: "covered", layout: { "line-join": "round" },
			paint: { "line-color": token("--color-sign"), "line-width": 2 },
		});
	});

	/** Which tours are not drawn, although they are part of the data. */
	const tourFilter = { selected: null, visible: null };
	function filterTours() {
		const { selected, visible } = tourFilter;
		const conditions = [
			...(selected === null ? [] : [["!=", ["id"], selected]]),
			...(visible === null ? [] : [["in", ["id"], ["literal", visible]]]),
		];
		for (const layer of ["tours-outline", "tours"]) {
			map.setFilter(layer, conditions.length > 0 ? ["all", ...conditions] : null);
		}
	}

	/** The markers of places, also those that have been removed since they were last asked for. */
	const pins = new Set();
	/** Of the lines of the route, as long as they are wider. */
	const usualWidths = {};
	const setData = (source, data) => ready.then(() => map.getSource(source).setData(data));

	/** The rendered lines next to the point. On a shared road there are several, the one with the highest order comes first. */
	function linesAt(point, layers, orderOf) {
		if (!map.getLayer("highlight")) {
			return [];
		}
		const box = [[point.x - REACH, point.y - REACH], [point.x + REACH, point.y + REACH]];
		const lines = map.queryRenderedFeatures(box, { layers }).map((feature) => ({
			feature,
			order: orderOf(feature),
			distance: distanceTo(point, feature.geometry, (coordinate) => map.project(coordinate)),
		}));
		const nearest = Math.min(REACH, ...lines.map(({ distance }) => distance));
		return lines
			.filter(({ distance }) => distance < REACH && distance <= nearest + SAME_ROAD)
			.sort((a, b) => b.order - a.order)
			.map(({ feature }) => feature);
	}
	const topLineAt = (...args) => linesAt(...args)[0] ?? null;

	const heatmap = { visible: false, dimmed: false, hiddenAt: 0, changes: 0 };

	function fadeHeatmap(duration) {
		const opacity = heatmap.dimmed ? DIMMED_OPACITY : 1;
		map.setPaintProperty("heatmap", "heatmap-opacity-transition", { duration, delay: 0 });
		map.setPaintProperty("heatmap", "heatmap-opacity", heatmap.visible ? HEATMAP_OPACITY * opacity : 0);
	}

	/** What is shown so far disappears before the new lines appear. A later change replaces one that is not finished. */
	async function setHeatmap(data, fade) {
		const change = ++heatmap.changes;
		await ready;
		const animate = fade && !matchMedia("(prefers-reduced-motion: reduce)").matches;
		if (animate && heatmap.visible) {
			heatmap.visible = false;
			heatmap.hiddenAt = performance.now() + HEATMAP_FADE_OUT;
			fadeHeatmap(HEATMAP_FADE_OUT);
		}
		if (animate) {
			// also if an earlier change has just started to hide the lines
			await new Promise((resolve) => setTimeout(resolve, Math.max(0, heatmap.hiddenAt - performance.now())));
		}
		if (change !== heatmap.changes) {
			return;
		}
		await map.getSource("heatmap").setData(heatPoints(data ?? collection([])));
		if (change === heatmap.changes) {
			heatmap.visible = data !== null;
			fadeHeatmap(animate ? HEATMAP_FADE_IN : 0);
		}
	}

	/** When the data of the default map was exported, as year, month and day. Null if its address does not tell. */
	let pulse = null;

	function pulseOriginal(pulsing) {
		clearInterval(pulse);
		pulse = null;
		const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
		let faint = false;
		const fade = (opacity) => ready.then(() => ["original-outline", "original"].forEach((layer) => {
			map.setPaintProperty(layer, "line-opacity-transition", { duration: PULSE_DURATION, delay: 0 });
			map.setPaintProperty(layer, "line-opacity", opacity);
		}));
		const next = () => {
			faint = !faint;
			fade(faint ? PULSE_OPACITY : 1);
		};
		if (!pulsing) {
			fade(1);
		} else if (calm) {
			fade(PREVIEW_OPACITY);
		} else {
			next();
			pulse = setInterval(next, PULSE_DURATION);
		}
	}

	async function dataDate() {
		await ready;
		const tiles = () => map.getSource("openmaptiles")?.tiles;
		if (map.getSource("openmaptiles") && !tiles()) {
			// the style only refers to a file with the address of the tiles
			await new Promise((resolve) => {
				map.on("sourcedata", function check() {
					if (tiles()) {
						map.off("sourcedata", check);
						resolve();
					}
				});
			});
		}
		// for example /planet/20261227_080001_pt/{z}/{x}/{y}.pbf
		return tiles()?.[0].match(/\/(\d{4})(\d{2})(\d{2})_\d+_pt\//)?.slice(1) ?? null;
	}

	/** The zoom at the end of a flight, null while the map does not fly. */
	let flightZoom = null;
	map.on("moveend", () => {
		flightZoom = null;
	});

	/** How far away a place is, in widths of the map. */
	const widthsTo = (lngLat) => map.project(lngLat).dist(map.project(map.getCenter())) / map.getContainer().clientWidth;

	function fly(center, zoom, offset) {
		const levels = Math.abs(zoom - map.getZoom());
		const widths = widthsTo(center);
		if (levels < 0.01 && widths <= NEAR) {
			map.easeTo({ center, offset, duration: SLIDE.base + SLIDE.distance * widths, easing: easeInOut });
		} else {
			map.flyTo({
				center, zoom, offset, easing: easeInOut,
				duration: Math.min(FLIGHT.max, FLIGHT.base + FLIGHT.zoom * levels + FLIGHT.distance * Math.log2(1 + widths)),
			});
		}
		// not if the user wants less motion, then it already is there
		flightZoom = map.isMoving() ? zoom : null;
	}

	return {
		map,
		dataDate,
		/** Whether scrolling is to "ZOOM" or to "MOVE" the map. */
		setScrolling(value) {
			mode.scrolling = value;
		},
		/** Lets the ways for bikes stand out with "CYCLING", or not with "CLASSIC". */
		setMapStyle(value) {
			mode.mapStyle = value;
			ready.then(applyMapStyle);
		},
		/** Shows "standard" or "satellite" below all lines, with the chosen layers on top of it. */
		setBaseMap: (name, { cycleRoutes, mtbTrails, hillshading, contours, terrain }) => ready.then(() => {
			const satellite = name === "satellite";
			standardLayers.forEach((layer) => show(layer, !satellite));
			satelliteLayers.forEach((layer) => show(layer, satellite));
			satelliteShown = satellite;
			applyMapStyle();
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
			if (cycleRoutesUrl) {
				show("cycle-routes", cycleRoutes);
			}
			for (const id of TRAIL_LAYERS.filter((layer) => map.getLayer(layer))) {
				show(id, mtbTrails);
			}
			if (map.getLayer("mtb-trails-unknown")) {
				map.setPaintProperty("mtb-trails-unknown", "line-color", satellite ? "#ffffff" : token("--color-trail-unknown"));
			}
			if (terrain !== Boolean(map.getTerrain())) {
				map.setTerrain(terrain ? { source: "terrain-3d", exaggeration: TERRAIN_EXAGGERATION } : null);
			}
			map.setPaintProperty("heatmap", "heatmap-color", heatColor(satellite ? "--color-heat-satellite" : "--color-heat"));
		}),
		/** Tilts the map to look at the mountains from the side, or back to look from above. */
		tilt: (tilted) => ready.then(() => map.easeTo({ pitch: tilted ? TERRAIN_PITCH : 0, duration: 1000 })),
		/** How opaque one of the layers on top of the map is, from 0 to 1. */
		setLayerOpacity: (name, opacity) => ready.then(() => {
			for (const [layer, paint] of Object.entries(OPACITIES[name]).filter(([id]) => map.getLayer(id))) {
				Object.entries(paint).forEach(([property, value]) => map.setPaintProperty(layer, property, value * opacity));
			}
		}),
		setRoute: (coordinates) => setData("route", collection(coordinates.length > 1 ? [line(coordinates)] : [])),
		/** Whether the route shows where it leads to. It is wider then, to have enough room for that. */
		setDirection: (visible) => ready.then(() => {
			map.setLayoutProperty("route-direction", "visibility", visible ? "visible" : "none");
			for (const [layer, width] of [["route-outline", 13], ["route", 9]]) {
				usualWidths[layer] ??= map.getPaintProperty(layer, "line-width");
				map.setPaintProperty(layer, "line-width", visible ? width : usualWidths[layer]);
			}
		}),
		/**
		 * Shows the route in parts, each with its coordinates, whether it is faded and the level of its slope, which may be in
		 * between two. A part may have a color of its own instead of a slope, and an outline in another color than white.
		 */
		setRouteParts: (parts) => setData("route", collection(parts
			.filter(({ coordinates }) => coordinates.length > 1)
			.map(({ coordinates, faded, slope, color, outline }) => ({
				...line(coordinates),
				properties: {
					faded: Boolean(faded), ...(slope !== undefined && { slope }), ...(color && { color }), ...(outline && { outline }),
				},
			})))),
		metersPerPixel: () => EQUATOR * Math.cos((map.getCenter().lat * Math.PI) / 180) / (WORLD_SIZE * 2 ** map.getZoom()),
		/** The way through a waypoint that is still held. */
		/** The line that a new route is made from. It pulses as long as that is calculated. */
		setOriginal(coordinates, pulsing) {
			setData("original", collection(coordinates.length > 1 ? [line(coordinates)] : []));
			pulseOriginal(pulsing && coordinates.length > 1);
		},
		/** A picture of the rain between these four corners, clockwise from the northwest, below all lines and names. Null removes it. */
		setRain: (canvas, corners) => ready.then(() => {
			const source = map.getSource("rain");
			if (!canvas) {
				if (source) {
					map.removeLayer("rain");
					map.removeSource("rain");
				}
				return;
			}
			if (!source) {
				// not a canvas as source: with the 3D terrain the map would keep showing the old picture until it is moved
				map.addSource("rain", { type: "image", coordinates: corners });
				// with the 3D terrain only the beginning of a transition would be visible
				map.addLayer({
					id: "rain", type: "raster", source: "rain", paint: { "raster-fade-duration": 0, "raster-opacity-transition": { duration: 0 } },
				}, "heatmap");
			}
			map.getSource("rain").updateImage({ image: canvas, coordinates: corners });
		}),
		/** From 0 to 1, as long as there is a picture of the rain. */
		setRainOpacity: (opacity) => ready.then(() => {
			if (map.getLayer("rain")) {
				map.setPaintProperty("rain", "raster-opacity", opacity);
			}
		}),
		setPreview: (coordinates) => setData("preview", collection(coordinates.length > 1 ? [line(coordinates)] : [])),
		/** The straight lines from a new waypoint to those before and after it, or only to the one before. */
		setInsertion: (coordinates) => setData("insertion", collection(coordinates.length > 1 ? [line(coordinates)] : [])),
		/** The ways through remembered places in parts, each with its coordinates and whether it is highlighted. */
		setDetours: (detours) => setData("detours", collection(detours
			.filter(({ coordinates }) => coordinates.length > 1)
			.map(({ coordinates, highlighted }) => ({ ...line(coordinates), properties: { highlighted } })))),
		setTours: (data) => setData("tours", data ?? collection([])),
		/** Shows only the tours with these ids, or all with null. */
		setVisibleTours: (ids) => ready.then(() => {
			tourFilter.visible = ids;
			filterTours();
		}),
		/** The selected tour is drawn as the route, the others and the heatmap step back behind it. */
		setSelectedTour: (id, dimmed) => ready.then(() => {
			tourFilter.selected = id;
			filterTours();
			for (const layer of ["tours-outline", "tours"]) {
				map.setPaintProperty(layer, "line-opacity", toursOpacity(dimmed));
			}
			heatmap.dimmed = dimmed;
			fadeHeatmap(HEATMAP_FADE_IN);
		}),
		/** The detours belong to the route, so they have the same color. */
		setRouteColor: (color) => ready.then(() => {
			map.setPaintProperty("route", "line-color", routeColor(color));
			map.setPaintProperty("detours", "line-color", color);
		}),
		setHighlight: (coordinates, color) => setData("highlight",
			collection(coordinates ? [{ ...line(coordinates), properties: { color } }] : [])),
		/** Emphasizes parts of the route, independent of a highlighted tour. */
		setSections: (lines) => setData("sections", collection(lines.map(line))),
		/** The lines next to the point: ids of tours and "route". On a shared road there are several, the one on top comes first. */
		linesAt(point) {
			const isRoute = ({ layer }) => layer.id === "route";
			// a line that crosses the border of a tile is found twice
			return [...new Set(linesAt(point, ["tours", "route"], (feature) => (isRoute(feature) ? Infinity : feature.properties.order))
				.map((feature) => (isRoute(feature) ? "route" : feature.id)))];
		},
		/** Shows round trips or other ways, each with its coordinates, color, whether it is highlighted or dimmed, and its order. The highest one is on top. One with null as `index` can not be selected. */
		setSuggestions: (suggestions) => setData("suggestions", collection(suggestions
			.map(({ coordinates, ...properties }, index) => ({ ...line(coordinates), properties: { index, ...properties } })))),
		/** Shows the supplies of round trips, each with its id, place, icon, title, the color and index of the round trip, whether that is dimmed, and its order. */
		setSupplies: (supplies) => ready.then(() => {
			const features = supplies.map(({ lon, lat, icon, ...properties }) => {
				const image = `supply-${icon}-${properties.color}`;
				if (!map.hasImage(image)) {
					map.addImage(image, supplyImage(icon, properties.color), { pixelRatio: 2 });
				}
				return { type: "Feature", properties: { ...properties, image }, geometry: { type: "Point", coordinates: [lon, lat] } };
			});
			return map.getSource("supplies").setData(collection(features));
		}),
		/** The id, title and place of the supply at the point, with the index of its round trip, or null. */
		supplyAt(point) {
			const feature = map.getLayer("highlight") && map.queryRenderedFeatures(point, { layers: ["supplies", "supplies-dots"] })[0];
			return feature ? { ...feature.properties, lngLat: feature.geometry.coordinates } : null;
		},
		/** The index of the round trip next to the point, or null. */
		suggestionAt: (point) => topLineAt(point, ["suggestions", "suggestions-dashed"], ({ properties }) => properties.order)?.properties.index ?? null,
		/** A line that is drawn while round trips are calculated. It is only visible with a gradient. */
		setSearchLine: (index, coordinates) => setData(`search-${index}`, collection(coordinates.length > 1 ? [line(coordinates)] : [])),
		setSearchGradient: (index, gradient) => ready.then(() => {
			for (const layer of [`search-${index}-glow`, `search-${index}`]) {
				map.setPaintProperty(layer, "line-gradient", gradient, { validate: false });
			}
		}),
		/** Darkens everything outside of the area, a MultiPolygon. With null nothing is darkened. */
		setCoveredArea(area) {
			const polygons = area?.coordinates ?? [];
			const holes = polygons.flatMap(([, ...inner]) => inner);
			const outside = [[WORLD, ...polygons.map(([outer]) => outer)], ...holes.map((hole) => [hole])];
			const feature = (coordinates) => ({ type: "Feature", properties: {}, geometry: { type: "MultiPolygon", coordinates } });
			setData("uncovered", collection(area ? [feature(outside)] : []));
			setData("covered", collection(area ? [feature(polygons)] : []));
		},
		/** Shows the ridden ways, or hides them with null. */
		setHeatmap: (data, { fade = true } = {}) => setHeatmap(data, fade),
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
		/**
		 * Like `focus`, but calmly and for any distance. To a place nearby the map slides without another zoom, unless it shows
		 * more than `minZoom`. Otherwise it flies and shows more on the way, so that one can follow where it goes.
		 */
		visit(lngLat, { zoom, minZoom }) {
			// on the way to another place the zoom is only a temporary one
			const current = flightZoom ?? map.getZoom();
			const near = widthsTo(lngLat) * 2 ** (current - map.getZoom()) <= NEAR;
			const { top, right, bottom, left } = insets();
			fly(lngLat, near && current >= minZoom ? current : Math.max(current, zoom), [(left - right) / 2, (top - bottom) / 2]);
		},
		/** Back to a `center` and `zoom` that the map had before. */
		returnTo: ({ center, zoom }) => fly(center, zoom, [0, 0]),
		isVisible(lngLat) {
			const { x, y } = map.project(lngLat);
			const { top, right, bottom, left } = insets();
			const { clientWidth, clientHeight } = map.getContainer();
			return x > left && x < clientWidth - right && y > top && y < clientHeight - bottom;
		},
		/** The part of the map that is not covered. */
		visibleArea() {
			const { top, right, bottom, left } = insets();
			const { clientWidth, clientHeight } = map.getContainer();
			const bounds = new maplibregl.LngLatBounds();
			for (const x of [left, clientWidth - right]) {
				for (const y of [top, clientHeight - bottom]) {
					bounds.extend(map.unproject([x, y]));
				}
			}
			const limit = (value, max) => Math.min(Math.max(value, -max), max);
			return {
				west: limit(bounds.getWest(), 180), south: limit(bounds.getSouth(), 90),
				east: limit(bounds.getEast(), 180), north: limit(bounds.getNorth(), 90),
			};
		},
		/** Moves each label to the side of its pin where it covers no other pin or label, and as little of the lines as possible. */
		placeBesidePins(labels, pins, lines) {
			const sections = lines.map((coordinates) => coordinates.map(([lon, lat]) => map.project([lon, lat])));
			const boxAround = ({ x, y }, width, height) =>
				({ left: x - width / 2, right: x + width / 2, top: y - height / 2, bottom: y + height / 2 });
			const overlap = (a, b) => a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom;
			const occupied = pins.map((pin) => boxAround(map.project(pin), 2 * PIN_RADIUS - 2, 2 * PIN_RADIUS - 2));
			for (const label of labels) {
				const { offsetWidth: width, offsetHeight: height } = label.getElement();
				const pin = map.project(label.getLngLat());
				const [besides, above] = [PIN_RADIUS + width / 2, PIN_RADIUS + height / 2];
				const best = [[besides, 0], [-besides, 0], [0, above], [0, -above]].map((offset) => {
					const middle = { x: pin.x + offset[0], y: pin.y + offset[1] };
					const box = boxAround(middle, width, height);
					const nearby = boxAround(middle, width + 2 * LINE_MARGIN, height + 2 * LINE_MARGIN);
					let covered = 0;
					for (const points of sections) {
						for (let i = 1; i < points.length; i++) {
							covered += lengthInBox(points[i - 1], points[i], nearby);
						}
					}
					return { offset, box, cost: covered + 1000 * occupied.filter((other) => overlap(box, other)).length };
				}).reduce((a, b) => (b.cost < a.cost ? b : a));
				label.setOffset(best.offset);
				occupied.push(best.box);
			}
		},
		/** Whether a marker is held with the pointer. */
		isMarkerHeld: () => hold.active,
		/** Where waypoints and places are marked, without what only follows the pointer or the rider. */
		pins() {
			for (const marker of pins) {
				if (!marker.getElement().isConnected) {
					pins.delete(marker);
				}
			}
			return [...pins].filter((marker) => !marker.getElement().matches(".marker--handle, .marker--position")).map((marker) => marker.getLngLat());
		},
		addMarker(element, lngLat, options = {}) {
			const marker = new maplibregl.Marker({ element, ...options }).setLngLat(lngLat).addTo(map);
			if (element.classList.contains("marker")) {
				pins.add(marker);
			}
			if (options.draggable) {
				makeHoldable(map, marker, insets, hold);
			}
			return marker;
		},
		/** A button below those for zooming, hidden at first. */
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
			return {
				button,
				setVisible(visible) {
					container.hidden = !visible;
				},
			};
		},
		/** A name next to the pointer. */
		createLabel() {
			return new maplibregl.Popup({ className: "line-name", closeButton: false, closeOnClick: false, offset: 12 });
		},
		/** Opens a popup next to a highlighted marker. A click on the map does not close it. */
		openPopup(content, lngLat) {
			const popup = new maplibregl.Popup({ closeOnClick: false, offset: 22, focusAfterOpen: false })
				.setDOMContent(content).setLngLat(lngLat).addTo(map);
			// not its first link or button, but the next one that is reached with the keyboard
			content.tabIndex = -1;
			content.focus({ preventScroll: true });
			return popup;
		},
	};
}
