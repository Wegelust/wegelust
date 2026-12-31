import { token } from "./colors.js";

/** Further out the tiles of the default map contain hardly any small ways. */
const WAYS_MINZOOM = 12;
/**
 * Roads for cars step back behind the ways for bikes, but motorways still help to find one's way. By the end of the names of
 * their layers in the default map.
 */
const ROADS = [
	{ layers: /_motorway(_link)?$/, color: "#f7cfa0" },
	{ layers: /_motorway(_link)?_casing$/, color: "#d9a679" },
	{ layers: /_(trunk_primary|link)$/, color: "#faeec4" },
	{ layers: /_(trunk_primary|link)_casing$/, color: "#d6bd95" },
	{ layers: /_secondary_tertiary$/, color: "#fbf8f0" },
	{ layers: /_secondary_tertiary_casing$/, color: "#c6bfb4" },
];

const BICYCLE = ["coalesce", ["get", "bicycle"], ""];
const IS_BRIDGE = ["==", ["get", "brunnel"], "bridge"];
const ON_GROUND = ["!", ["in", ["coalesce", ["get", "brunnel"], ""], ["literal", ["bridge", "tunnel"]]]];
const IS_LINE = ["in", ["geometry-type"], ["literal", ["LineString", "MultiLineString"]]];
const IS_ALLOWED = ["all", ["!", ["in", BICYCLE, ["literal", ["no", "dismount", "use_sidepath"]]]],
	["any", ["!", ["in", ["coalesce", ["get", "access"], ""], ["literal", ["no", "private"]]]],
		["in", BICYCLE, ["literal", ["yes", "designated", "permissive"]]]]];
/** Also roads for bikes, but not larger roads that only have a lane for them. */
const IS_CYCLEWAY = ["all", IS_ALLOWED, ["any",
	["==", ["get", "subclass"], "cycleway"],
	["all", ["==", BICYCLE, "designated"], ["in", ["get", "class"], ["literal", ["path", "track", "service", "minor"]]]],
]];
const IS_PATH = ["all", ["==", ["get", "class"], "path"], ["in", ["get", "subclass"], ["literal", ["path", "bridleway"]]]];
const IS_TRACK = ["all", IS_ALLOWED, ["!", IS_CYCLEWAY], ["any", ["==", ["get", "class"], "track"], IS_PATH]];
/** Without a known surface, cycleways are most likely paved and tracks are not. */
const KINDS = [
	{ name: "tracks", color: "--color-map-track", filter: IS_TRACK, isPaved: ["==", ["get", "surface"], "paved"], far: 0.9, near: 2.75 },
	{ name: "cycleways", color: "--color-map-cycleway", filter: IS_CYCLEWAY, isPaved: ["!=", ["get", "surface"], "unpaved"], far: 1.4, near: 4 },
];

/** Paths are narrower than the other ways. */
const width = (far, near, outline = 0) => ["interpolate", ["exponential", 1.4], ["zoom"],
	WAYS_MINZOOM, ["case", IS_PATH, far * 0.75, far], 16, ["case", ["all", IS_PATH, ["!", IS_CYCLEWAY]], near * 0.6 + outline, near + outline],
	20, ["case", ["all", IS_PATH, ["!", IS_CYCLEWAY]], near * 1.5 + outline, near * 2.5 + outline]];

/**
 * Adds hidden layers that turn the default map into one for bikes: cycleways and tracks stand out, dashed where they are
 * unpaved. They use the tiles of the default map, so there is nothing to keep up to date.
 * `layers` are those of the default map, `names` is the first one with names. Returns a function that shows or hides them.
 */
export function addCyclingMap(map, layers, names) {
	const source = layers.find((layer) => layer["source-layer"] === "transportation")?.source;
	const added = [];
	const firstOf = (start) => layers.find(({ id }) => id.startsWith(start))?.id ?? names;

	// bridges lead over the ways on the ground
	for (const { suffix, place, before } of source ? [
		{ suffix: "", place: ON_GROUND, before: firstOf("bridge_") },
		{ suffix: "-bridge", place: IS_BRIDGE, before: firstOf("building") },
	] : []) {
		const add = (id, filter, paint, cap) => {
			map.addLayer({
				id: `cycling-${id}${suffix}`, type: "line", source, "source-layer": "transportation", minzoom: WAYS_MINZOOM,
				filter: ["all", IS_LINE, place, ...filter], layout: { visibility: "none", "line-cap": cap, "line-join": "round" }, paint,
			}, before);
			added.push(`cycling-${id}${suffix}`);
		};
		for (const { name, filter, far, near } of KINDS) {
			add(`${name}-outline`, [filter], { "line-color": "#ffffff", "line-opacity": 0.85, "line-width": width(far, near, 2) }, "round");
		}
		for (const { name, color, filter, isPaved, far, near } of KINDS) {
			const paint = { "line-color": token(color), "line-width": width(far, near) };
			add(`${name}-paved`, [filter, isPaved], paint, "round");
			add(`${name}-unpaved`, [filter, ["!", isPaved]], { ...paint, "line-dasharray": [3, 1.25] }, "butt");
		}
	}

	const roads = layers.filter((layer) => layer.type === "line" && layer["source-layer"] === "transportation")
		.map(({ id, paint }) => ({ id, standard: paint?.["line-color"], cycling: ROADS.find((road) => road.layers.test(id))?.color }))
		.filter(({ cycling }) => cycling);

	return (visible) => {
		added.forEach((id) => map.setLayoutProperty(id, "visibility", visible ? "visible" : "none"));
		roads.forEach(({ id, standard, cycling }) => map.setPaintProperty(id, "line-color", visible ? cycling : standard));
	};
}
