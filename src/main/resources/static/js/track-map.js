import * as maplibregl from "maplibre-gl";
import { ROUTE_COLOR } from "./colors.js";
import { useGermanNames } from "./route-map.js";

const PADDING = 32;

/** A small map in `container` that shows nothing but one line. It always has the default style. */
export function createTrackMap(container) {
	const map = new maplibregl.Map({ container, style: document.body.dataset.styleUrl, attributionControl: { compact: true } });
	map.addControl(new maplibregl.NavigationControl({ showCompass: false }), "top-right");
	const ready = new Promise((resolve) => map.once("style.load", resolve)).then(() => {
		useGermanNames(map);
		map.addSource("track", { type: "geojson", data: { type: "FeatureCollection", features: [] } });
		for (const [id, color, width] of [["track-outline", "#ffffff", 8], ["track", ROUTE_COLOR, 4.5]]) {
			map.addLayer({
				id, type: "line", source: "track", layout: { "line-join": "round", "line-cap": "round" },
				paint: { "line-color": color, "line-width": width },
			});
		}
	});

	return {
		/** The container has to be visible. */
		show(coordinates) {
			map.resize();
			const bounds = coordinates.reduce((all, position) => all.extend(position), new maplibregl.LngLatBounds());
			map.fitBounds(bounds, { padding: PADDING, maxZoom: 15, animate: false });
			ready.then(() => map.getSource("track").setData({
				type: "Feature", properties: {}, geometry: { type: "LineString", coordinates },
			}));
		},
	};
}
