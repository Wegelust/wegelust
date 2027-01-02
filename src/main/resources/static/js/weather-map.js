import { token } from "./colors.js";
import { element } from "./dom.js";
import { part as partOfLine } from "./line.js";
import { WIND_ARROW_WIDTH, WIND_ICON_SIZE, windIcon } from "./wind-icon.js";
import { drawArrow, firstPhase, laneEnd, lookOf, nextPhase, smooth, stillTip, streamAt } from "./wind-stream.js";

/** Width of the picture with the rain. It is stretched on the map, so more would not be visible. */
/** Opacity of rain that is not the current one. */
const FADED = 0.4;
const RAIN_WIDTH = 480;
/** The picture stays the same until the time has changed by this much, in milliseconds. */
const RAIN_STEP = 5 * 60_000;
/** Opacity that is reached where it begins to rain, at twice as much as needs a jacket, and with heavy rain, one above the other. */
const RAIN_OPACITY = [0.1, 0.36, 0.24];
/** Where it begins to fade out, as a part of the way from the middle to a side. Beyond the picture nothing is known. */
const FADE = 0.5;
/** The part of the picture at each side that is not visible together with the whole route. */
const ASIDE = 0.25;
/** At least this much is between two places with arrows along the route, in pixels. Zooming moves them apart up to twice of that. */
const SPACING = 96;
/** How long the arrows of a place take to appear or disappear as a whole, in seconds. */
const PLACE_FADE = 0.4;
/** Between the middle of the route and a well visible arrow, in pixels. */
const CLEAR = 9;
/** Without any other place this close, arrows may cross the route or a waypoint after all. */
const LONELY = 190;
/** Places this far outside of the map still count, because their arrows reach into it. */
const OUTSIDE = 130;
/** Between the middle of the route and an arrow, in pixels. */
const ROUTE_GAP = 13;
/** The same for the signs on the other side, and between two of them along the same stretch. */
const SIGN_GAP = 10;
const SIGN_SPACING = 420;
const SIGN_HEIGHT = 24;
const SIGN_PADDING = 9;
/** Half the width of a waypoint with some space around it. */
const PIN_RADIUS = 20;
/** How far a sign is moved along the route if it would be covered, one after the other, and then away from it. In pixels. */
const SIGN_MOVES = [0, 24, -24, 48, -48, 72, -72, 96, -96, 130, -130, 170, -170];
const SIGN_FARTHER = [0, 28];
/** In front of the gusts, and until they begin. */
const ICON = { size: 18, gap: 5 };
/** To both sides of an arrow, to find the direction of the route there, in pixels. */
const AROUND = 18;
/** The same for the signs, which are for more than a single curve. */
const SIGN_AROUND = 90;
const radians = (degrees) => (degrees * Math.PI) / 180;
const mercator = (lat) => Math.log(Math.tan(Math.PI / 4 + radians(lat) / 2));
/** A position on the whole world with a width of 1. */
const onWorld = ([lon, lat]) => [lon / 360, -mercator(lat) / (2 * Math.PI)];
const fromMercator = (y) => ((2 * Math.atan(Math.exp(y)) - Math.PI / 2) * 180) / Math.PI;
const clamp = (value, low, high) => Math.min(Math.max(value, low), high);
const toRgb = (color) => [1, 3, 5].map((index) => parseInt(color.slice(index, index + 2), 16));

/** Two hours with the share of the second one. Before the first and after the last one nothing changes. */
function hoursAt(hours, time) {
	const position = clamp((time - hours[0]) / 3_600_000, 0, hours.length - 1);
	const index = Math.min(Math.floor(position), Math.max(hours.length - 2, 0));
	return [index, Math.min(index + 1, hours.length - 1), position - index];
}

/**
 * Shows the rain of an area at a time as translucent areas, and the wind along the route when the rider is there, as arrows that
 * blow against it, with signs for how that feels. Arrows are only drawn while they are visible.
 */
export function createWeatherMap(routeMap) {
	const { map } = routeMap;
	const canvas = element("canvas", "weather-arrows");
	canvas.setAttribute("aria-hidden", "true");
	const context = canvas.getContext("2d");
	const picture = document.createElement("canvas");
	const label = element("div", "weather-label");
	label.innerHTML = '<svg viewBox="0 0 10 15"><path d="M5 0.5C8 5 10 7.3 10 10A5 5 0 0 1 0 10C0 7.3 2 5 5 0.5Z"/></svg>Regenjacke nötig';
	label.setAttribute("aria-hidden", "true");
	const rider = element("div", "ride-position");
	rider.append(element("span", "ride-position__dot"));
	const lessMotion = matchMedia("(prefers-reduced-motion: reduce)");

	let grid = null;
	let levels = null;
	let time = 0;
	let drawnTime = null;
	/** The rain belongs to another ride, and stays as it is until that of the current one arrives. */
	let isOutdated = false;
	let labelMarker = null;
	let riderMarker = null;
	/** The sections of the route with their wind, and where the arrows can be. */
	let wind = null;
	let places = { level: null, step: null, list: [], signs: [] };
	/** The places that have arrows, by their distance from the start, with how visible they are and where their stream is. */
	const lanes = new Map();
	let signs = [];
	let frame = null;
	let lastFrame = 0;

	/** For each cell the value between two hours, NaN where it is not known. */
	function blend(hours) {
		const [before, after, share] = hoursAt(hours, time);
		return grid.rain[before].map((amount, index) => {
			const next = grid.rain[after][index];
			return amount === null || next === null ? NaN : amount * (1 - share) + next * share;
		});
	}

	/**
	 * For each pixel of a side the four cells around it, with their shares. They change smoothly, otherwise one would see where the
	 * cells are. The positions are in steps of the grid.
	 */
	function sharesOf(positions, count) {
		return positions.map((position) => {
			const first = Math.floor(position);
			const t = position - first;
			return [(1 - t) ** 3, 3 * t ** 3 - 6 * t ** 2 + 4, -3 * t ** 3 + 3 * t ** 2 + 3 * t + 1, t ** 3]
				.map((share, index) => [clamp(first - 1 + index, 0, count - 1), share / 6]);
		});
	}

	/** The sum of the known values with their shares, NaN without any. */
	function mix(shares, valueOf) {
		let sum = 0;
		let all = 0;
		for (const [index, share] of shares) {
			const value = valueOf(index);
			if (!Number.isNaN(value)) {
				sum += value * share;
				all += share;
			}
		}
		return all > 0 ? sum / all : NaN;
	}

	const corners = () => {
		const east = grid.west + (grid.columns - 1) * grid.stepLon;
		const north = grid.south + (grid.rows - 1) * grid.stepLat;
		return [[grid.west, north], [east, north], [east, grid.south], [grid.west, grid.south]];
	};

	function drawRain() {
		// what falls during an hour is known for its middle
		const cells = blend(grid.hours.map((hour) => hour - 1_800_000));
		const [[west, north], , [east, south]] = corners();
		const [top, bottom] = [mercator(north), mercator(south)];
		const width = RAIN_WIDTH;
		const height = clamp(Math.round((width * (top - bottom)) / radians(east - west)), 60, 900);
		picture.width = width;
		picture.height = height;
		const image = new ImageData(width, height);
		const [soft, strong, heavy] = [1, 2, 3].map((level) => toRgb(token(`--color-rain-${level}`)));
		const columns = Array.from({ length: width }, (_, column) => ((column + 0.5) / width) * (grid.columns - 1));
		// rows are as far from each other as on the map, not as degrees
		const rows = Array.from({ length: height }, (_, row) => (fromMercator(top + ((bottom - top) * (row + 0.5)) / height) - grid.south) / grid.stepLat);
		const columnShares = sharesOf(columns, grid.columns);
		// almost an ellipse, otherwise one would see that it is a rectangle
		const outwards = (index, count) => Math.abs((2 * (index + 0.5)) / count - 1) ** 3;
		const columnsOutwards = columns.map((_, column) => outwards(column, width));
		const isAside = (index, count) => index < count * ASIDE || index >= count * (1 - ASIDE);
		let strongest = { value: 0 };
		sharesOf(rows, grid.rows).forEach((rowShares, row) => {
			const along = Array.from({ length: grid.columns }, (_, column) => mix(rowShares, (index) => cells[index * grid.columns + column]));
			const rowOutwards = outwards(row, height);
			for (let column = 0; column < width; column++) {
				const value = mix(columnShares[column], (index) => along[index]) || 0;
				if (value > strongest.value && !isAside(row, height) && !isAside(column, width)) {
					strongest = { value, lngLat: [grid.west + columns[column] * grid.stepLon, grid.south + rows[row] * grid.stepLat] };
				}
				// without steps, so that there is no edge anywhere
				const some = smooth(clamp((value - levels.light / 3) / (levels.light * 2.5), 0, 1));
				const more = smooth(clamp(value / (2 * levels.jacket), 0, 1));
				const most = smooth(clamp((value - 2 * levels.jacket) / (levels.heavy - 2 * levels.jacket), 0, 1));
				const fade = smooth(clamp((1 - Math.cbrt(rowOutwards + columnsOutwards[column])) / (1 - FADE), 0, 1));
				const index = (row * width + column) * 4;
				for (let channel = 0; channel < 3; channel++) {
					const color = soft[channel] + (strong[channel] - soft[channel]) * more;
					image.data[index + channel] = color + (heavy[channel] - color) * most;
				}
				image.data[index + 3] = 255 * some * (RAIN_OPACITY[0] + RAIN_OPACITY[1] * more + RAIN_OPACITY[2] * most) * fade;
			}
		});
		picture.getContext("2d").putImageData(image, 0, 0);
		routeMap.setRain(picture, corners());

		labelMarker?.remove();
		labelMarker = null;
		if (strongest.value >= levels.jacket) {
			labelMarker = routeMap.addMarker(label, strongest.lngLat);
		}
	}

	/** At a zoom level where the route begins. In the middle of the map it would change while that is moved. */
	const metersPerPixelAt = (zoom) => (40_075_017 * Math.cos(radians(wind.route.coordinates[0][1]))) / (512 * 2 ** zoom);

	/** Powers of two of the same length, otherwise all arrows would move when the map is zoomed. */
	const findStep = () => 1000 * 2 ** Math.ceil(Math.log2((SPACING * metersPerPixelAt(map.getZoom())) / 1000));

	/** Places along the route, those for signs for a whole zoom level. A smaller step has those of the larger one and others between them. */
	function findPlaces(level, step) {
		const { parts, route, from, to } = wind;
		const metersPerPixel = metersPerPixelAt(level);
		const list = [];
		for (let index = 1; from + index * step < to; index++) {
			list.push({ meters: from + index * step, index });
		}
		if (list.length === 0) {
			list.push({ meters: (from + to) / 2, index: 0 });
		}
		let next = 0;
		for (const place of list) {
			while (next < parts.length - 1 && parts[next].to < place.meters) {
				next++;
			}
			place.weather = parts[next].weather;
		}
		const named = wind.stretches.flatMap((stretch) => {
			const count = Math.max(1, Math.round((stretch.to - stretch.from) / (SIGN_SPACING * metersPerPixel)));
			return Array.from({ length: count }, (_, index) => ({ stretch, meters: stretch.from + ((stretch.to - stretch.from) * (index + 0.5)) / count }));
		});
		for (const place of named) {
			// the usual place is the first one
			place.spots = SIGN_MOVES.map((pixels) => place.meters + pixels * metersPerPixel)
				.filter((meters) => meters >= place.stretch.from && meters <= place.stretch.to)
				.map((meters) => ({ meters, stretch: place.stretch, weather: (parts.find(({ to: end }) => meters <= end) ?? parts.at(-1)).weather }));
		}
		// where the gusts are stronger it matters more, if there is not enough room for all
		named.sort((a, b) => b.stretch.gusts - a.stretch.gusts);
		for (const place of [...list, ...named.flatMap(({ spots }) => spots)]) {
			const around = ((place.stretch ? SIGN_AROUND : AROUND) * metersPerPixel) / 2;
			const line = partOfLine(route, Math.max(place.meters - around, from), Math.min(place.meters + around, to));
			place.before = line[0].slice(0, 2);
			place.after = line.at(-1).slice(0, 2);
			place.center = partOfLine(route, place.meters, place.meters)[0].slice(0, 2);
		}
		places = { level, step, list: list.filter(({ weather }) => weather), signs: named };
	}

	/** Where the wind meets the route on the screen, or null if that is not visible. */
	function meet({ weather, before, after, center }, { clientWidth: width, clientHeight: height }) {
		const { x, y } = map.project(center);
		if (x < -OUTSIDE || y < -OUTSIDE || x > width + OUTSIDE || y > height + OUTSIDE) {
			return null;
		}
		// it blows to the opposite of where it comes from
		const angle = radians(weather.windDirection + 90 - map.getBearing());
		const [dx, dy] = [Math.cos(angle), Math.sin(angle)];
		const [a, b] = [map.project(before), map.project(after)];
		const length = Math.hypot(b.x - a.x, b.y - a.y) || 1;
		const along = [(b.x - a.x) / length, (b.y - a.y) / length];
		// across the route, away from where the wind blows to
		const side = -along[1] * dx + along[0] * dy > 0 ? -1 : 1;
		return {
			x, y, dx, dy, angle, heading: Math.atan2(along[1], along[0]), gapX: -along[1] * side, gapY: along[0] * side,
			// 1 if it blows along the route, then the arrow is next to it instead of in front of it
			parallel: Math.abs(along[0] * dx + along[1] * dy),
		};
	}

	/** Where the arrows of a place are on the screen: from their `end`, seen from a point next to the route, back against the wind. */
	function laneOf(place, met) {
		const look = lookOf(place.weather.gusts);
		// next to the route, if the wind blows along it
		const gap = ROUTE_GAP + met.parallel * look.head * 0.75;
		return { ...met, look, gap, end: laneEnd(met.parallel, look, gap), left: met.x + met.gapX * gap, top: met.y + met.gapY * gap };
	}

	/** The rectangle that the arrows need, turned like the wind. */
	function roomOf({ look, end, left, top, dx, dy }) {
		const size = look.lane + look.length;
		return { x: left + dx * (end - size / 2), y: top + dy * (end - size / 2), wide: size, high: look.head * 1.2 + 6, dx, dy };
	}

	/** Whether something is in a room. Everything else is treated as if it were turned in the same way. */
	function isInside({ x, y, wide, high, dx, dy }, other) {
		const [right, down] = [other.x - x, other.y - y];
		return Math.abs(right * dx + down * dy) < (wide + other.wide) / 2 && Math.abs(down * dx - right * dy) < (high + other.high) / 2;
	}

	/** Whether well visible arrows cross the route. They would in narrow curves. Panning never changes that. */
	function crossesRoute(place, { look, end, x, y, left, top, dx, dy }) {
		const zoom = Math.round(map.getZoom() * 8) / 8;
		if (place.crossing?.zoom !== zoom) {
			const size = 512 * 2 ** zoom;
			const [cos, sin] = [Math.cos(radians(map.getBearing())), Math.sin(radians(map.getBearing()))];
			const center = onWorld(place.center);
			const samples = [];
			for (let far = end - look.lane + look.fade / 2 - look.length; far <= end - look.fade / 2; far += 5) {
				const [right, down] = [left - x + dx * far, top - y + dy * far];
				samples.push([right * cos - down * sin, right * sin + down * cos]);
			}
			const reach = look.lane + look.length + 2 * ROUTE_GAP;
			const points = wind.world;
			let crosses = false;
			for (let i = 1; i < points.length && !crosses; i++) {
				const [ax, ay, bx, by] = [(points[i - 1][0] - center[0]) * size, (points[i - 1][1] - center[1]) * size,
					(points[i][0] - center[0]) * size, (points[i][1] - center[1]) * size];
				if (Math.min(ax, bx) > reach || Math.max(ax, bx) < -reach || Math.min(ay, by) > reach || Math.max(ay, by) < -reach) {
					continue;
				}
				const square = (bx - ax) ** 2 + (by - ay) ** 2 || 1;
				crosses = samples.some(([right, down]) => {
					const share = clamp(((right - ax) * (bx - ax) + (down - ay) * (by - ay)) / square, 0, 1);
					return Math.hypot(right - ax - share * (bx - ax), down - ay - share * (by - ay)) < CLEAR;
				});
			}
			place.crossing = { zoom, crosses };
		}
		return place.crossing.crosses;
	}

	/** Chooses the places for arrows, where these cover neither each other nor a sign, and if possible not the route or a waypoint. */
	function placeLanes(covered) {
		const before = new Set([...lanes].filter(([, { isLeaving }]) => !isLeaving).map(([meters]) => meters));
		const isFirst = lanes.size === 0;
		const candidates = places.list.map((place) => ({ place, met: meet(place, map.getContainer()) })).filter(({ met }) => met)
			.map(({ place, met }) => ({ place, lane: laneOf(place, met) }));
		for (const candidate of candidates) {
			candidate.room = roomOf(candidate.lane);
			candidate.isAwkward = crossesRoute(candidate.place, candidate.lane) || covered.some((pin) => isInside(candidate.room, pin));
			// those that are there already stay, and then those come first that would also be there with a larger step
			candidate.rank = (candidate.isAwkward ? 4 : 0) + (before.has(candidate.place.meters) ? 0 : 2) + (candidate.place.index % 2);
		}
		candidates.sort((a, b) => a.rank - b.rank);
		const rooms = signs.map((sign) => ({ ...sign, high: SIGN_HEIGHT + 6 }));
		const chosen = new Map();
		for (const { place, lane, room, isAwkward } of candidates) {
			const isLonely = () => [...chosen.values()].every(({ x, y }) => Math.hypot(x - lane.x, y - lane.y) >= LONELY);
			if ((!isAwkward || isLonely()) && !rooms.some((other) => isInside(room, other))) {
				rooms.push(room);
				const { phase = firstPhase(place.index), opacity = isFirst ? 1 : 0 } = lanes.get(place.meters) ?? {};
				chosen.set(place.meters, { ...lane, place, phase, opacity, isLeaving: false });
			}
		}
		for (const [meters, { place, phase, opacity }] of lanes) {
			const met = !chosen.has(meters) && opacity > 0 && meet(place, map.getContainer());
			if (met) {
				chosen.set(meters, { ...laneOf(place, met), place, phase, opacity, isLeaving: true });
			}
		}
		lanes.clear();
		chosen.forEach((lane, meters) => lanes.set(meters, lane));
	}

	/** Puts the arrows next to the visible part of the route, on the side where the wind comes from, and the signs on the other one. */
	function placeArrows() {
		signs = [];
		if (!wind) {
			lanes.clear();
			return;
		}
		const { clientWidth: width, clientHeight: height } = map.getContainer();
		const scale = Math.min(devicePixelRatio, 2);
		if (canvas.width !== Math.round(width * scale) || canvas.height !== Math.round(height * scale)) {
			canvas.width = Math.round(width * scale);
			canvas.height = Math.round(height * scale);
		}
		const level = Math.floor(map.getZoom());
		const step = findStep();
		if (places.level !== level || places.step !== step) {
			findPlaces(level, step);
		}
		context.font = signFont();
		const covered = routeMap.pins().map((pin) => ({ ...map.project(pin), wide: 2 * PIN_RADIUS, high: 2 * PIN_RADIUS }));
		const isFree = (x, y, wide) => [...covered, ...signs].every((other) =>
			Math.abs(other.x - x) >= (other.wide + wide) / 2 + 2 || Math.abs(other.y - y) >= (other.high + SIGN_HEIGHT) / 2 + 2);
		for (const { stretch, spots } of places.signs) {
			const icon = windIcon(stretch.effect);
			const text = String(Math.round(stretch.gusts));
			const wide = context.measureText(text).width + 2 * SIGN_PADDING + (icon ? ICON.size + ICON.gap : 0);
			const visible = spots.map((spot) => spot.weather && meet(spot, map.getContainer())).filter(Boolean);
			// as close to the route as its direction permits
			const free = SIGN_FARTHER.flatMap((farther) => visible.map(({ x, y, gapX, gapY, heading }) =>
				({ x: x - gapX * (SIGN_GAP + farther + wide / 2), y: y - gapY * (SIGN_GAP + farther + SIGN_HEIGHT / 2), heading })))
				.find(({ x, y }) => isFree(x, y, wide));
			if (free) {
				signs.push({ ...free, wide, high: SIGN_HEIGHT, text, icon, isStrong: stretch.gusts >= wind.strongGusts });
			}
		}
		placeLanes(covered);
	}

	const signFont = () => `600 13px ${getComputedStyle(document.body).fontFamily}`;

	/** With the milliseconds since the last time, or null if they do not move. */
	function drawArrows(elapsed) {
		const scale = Math.min(devicePixelRatio, 2);
		context.setTransform(scale, 0, 0, scale, 0, 0);
		context.clearRect(0, 0, canvas.width, canvas.height);
		context.lineCap = "round";
		context.lineJoin = "round";
		const color = token("--color-text");
		const seconds = (elapsed ?? 0) / 1000;
		for (const [meters, lane] of lanes) {
			const { look, place, gap, end, left, top, angle, parallel } = lane;
			lane.phase = nextPhase(lane.phase, look, seconds);
			lane.opacity = elapsed === null ? Number(!lane.isLeaving) : clamp(lane.opacity + ((lane.isLeaving ? -1 : 1) * seconds) / PLACE_FADE, 0, 1);
			if (lane.isLeaving && lane.opacity === 0) {
				lanes.delete(meters);
				continue;
			}
			context.save();
			context.translate(left, top);
			context.rotate(angle);
			const { gusts } = place.weather;
			if (elapsed === null) {
				drawArrow(context, stillTip(parallel, look, gap), gusts, color, look.opacity);
			} else {
				for (const { way, opacity } of streamAt(lane.phase, look)) {
					drawArrow(context, end - look.lane + way, gusts, color, opacity * smooth(lane.opacity));
				}
			}
			context.restore();
		}
		drawSigns();
	}

	/** Across the route from the arrows, so that they never cover each other there. Strong gusts look like those in the chart. */
	function drawSigns() {
		context.globalAlpha = 1;
		context.font = signFont();
		context.textAlign = "left";
		context.textBaseline = "middle";
		for (const { x, y, wide, text, icon, heading, isStrong } of signs) {
			context.fillStyle = token(isStrong ? "--color-notice" : "--color-surface");
			context.beginPath();
			context.roundRect(x - wide / 2, y - SIGN_HEIGHT / 2, wide, SIGN_HEIGHT, SIGN_HEIGHT / 2);
			context.fill();
			context.lineWidth = 1;
			context.strokeStyle = token("--color-line");
			context.stroke();
			const color = token(isStrong ? "--color-notice-text" : "--color-text");
			context.fillStyle = color;
			let left = x - wide / 2 + SIGN_PADDING;
			if (icon) {
				context.save();
				context.translate(left + ICON.size / 2, y);
				// like the route on the map, so that its arrow points to where the wind blows
				context.rotate(heading + Math.PI / 2);
				context.scale(ICON.size / WIND_ICON_SIZE, ICON.size / WIND_ICON_SIZE);
				context.translate(-WIND_ICON_SIZE / 2, -WIND_ICON_SIZE / 2);
				context.fill(new Path2D(icon.rider));
				context.strokeStyle = color;
				context.lineWidth = WIND_ARROW_WIDTH;
				context.stroke(new Path2D(icon.arrow));
				context.restore();
				left += ICON.size + ICON.gap;
			}
			context.fillText(text, left, y + 0.5);
		}
	}

	/** Browsers do not ask for frames while the tab is not visible. */
	function animate(now) {
		frame = requestAnimationFrame(animate);
		// after a pause they go on where they were
		drawArrows(Math.min(now - lastFrame, 100));
		lastFrame = now;
	}

	function restart() {
		cancelAnimationFrame(frame);
		frame = null;
		if (!wind) {
			return;
		}
		if (lessMotion.matches) {
			drawArrows(null);
		} else {
			frame = requestAnimationFrame(animate);
		}
	}

	function moved() {
		if (wind) {
			placeArrows();
			// at once, otherwise they would lag behind the map
			drawArrows(lessMotion.matches ? null : 0);
		}
	}

	map.on("move", moved);
	map.on("resize", moved);
	// waypoints and places come and go without a move of the map, and the signs make room for them
	new MutationObserver(moved).observe(map.getCanvasContainer(), { childList: true });
	lessMotion.addEventListener("change", restart);

	return {
		/** The rain of the area as the server tells it, or null without any. */
		setArea(area) {
			grid = area?.grid && { ...area.grid, hours: area.grid.hours.map((hour) => Date.parse(hour)) };
			levels = area?.levels;
			drawnTime = null;
			isOutdated = false;
			if (!grid) {
				labelMarker?.remove();
				labelMarker = null;
				routeMap.setRain(null);
			}
		},
		hasArea: () => Boolean(grid),
		/** The ride has changed, and its rain will arrive later. */
		outdateArea() {
			isOutdated = true;
		},
		/** Makes the rain paler, as long as it is not the current one. */
		setFaded: (isFaded) => routeMap.setRainOpacity(isFaded ? FADED : 1),
		/**
		 * The wind at the `parts` of a day, each when the rider is there, and the `stretches` where it feels the same. The route has
		 * `coordinates` and `distances`, and gusts are strong from `strongGusts` on.
		 */
		setWind({ parts, stretches, route, strongGusts }) {
			wind = { parts, stretches, route, strongGusts, from: parts[0].from, to: parts.at(-1).to, world: route.coordinates.map(onWorld) };
			places.level = null;
			lanes.clear();
			map.getContainer().append(canvas);
			placeArrows();
			restart();
		},
		/** Shows the weather at a time in milliseconds, with the rider at a place. */
		show(newTime, lngLat) {
			time = newTime;
			if (grid && !isOutdated && (drawnTime === null || Math.abs(time - drawnTime) >= RAIN_STEP)) {
				drawnTime = time;
				drawRain();
			}
			if (riderMarker) {
				riderMarker.setLngLat(lngLat);
			} else {
				riderMarker = routeMap.addMarker(rider, lngLat);
			}
		},
		/** Removes everything from the map. */
		hide() {
			grid = null;
			isOutdated = false;
			wind = null;
			restart();
			canvas.remove();
			labelMarker?.remove();
			labelMarker = null;
			riderMarker?.remove();
			riderMarker = null;
			routeMap.setRain(null);
		},
	};
}
