/** Enough for the name and the link at the beginning, before the places and the track. */
const HEAD_BYTES = 16_384;
const COMPLETED = " (Completed)";
/** A line of `komootgpx --list-tours`, for example "42 => Albtal (racebike; 62.3km; tour_recorded)". */
const LISTED_TOUR = /^(\d+) => .*\((\w+); [\d.]+km; \w+\)$/;
const COLORS = /\x1b\[[\d;]*m/g;
const TOUR_LINK = /<link href="https?:\/\/www\.komoot\.(?:de|com)\/(?:[a-z-]+\/)?tour\/(\d+)/;

function decode(text) {
	return new DOMParser().parseFromString(`<text>${text}</text>`, "text/xml").documentElement.textContent;
}

/**
 * What a file of komootgpx tells about its tour, or null if it does not come from there. Planned tours have times as well,
 * only the name tells whether a tour has been ridden.
 */
export function readKomootTour(gpx) {
	const id = gpx.match(TOUR_LINK)?.[1];
	if (!id) {
		return null;
	}
	const name = decode(gpx.match(/<name>([^<]*)<\/name>/)?.[1] ?? id);
	const kilometers = gpx.match(/<desc>Distance: ([\d.]+)km/)?.[1];
	const ascent = gpx.match(/<desc>Distance: [^<]*Elevation up: ([\d.]+)m/)?.[1];
	const ridden = name.endsWith(COMPLETED);
	return {
		id,
		name: ridden ? name.slice(0, -COMPLETED.length) : name,
		type: ridden ? "RIDDEN" : "PLANNED",
		distanceMeters: kilometers === undefined ? null : Number(kilometers) * 1000,
		ascentMeters: ascent === undefined ? null : Number(ascent),
	};
}

/** The bike for a sport of Komoot, null if it is something else like hiking. */
function bikeFor(sport) {
	if (sport.includes("racebike")) {
		return "ROAD";
	}
	// the name for gravel there
	if (sport.includes("mtb_easy")) {
		return "GRAVEL";
	}
	if (/mtb|downhill/.test(sport)) {
		return "MTB";
	}
	return /bike|bicycle|cycl/.test(sport) ? "TOURING" : null;
}

/** The bikes by the id of the tour, from the list of komootgpx. The GPX files do not contain the sport. */
async function readBikes(files) {
	const bikes = new Map();
	for (const { file } of files.filter(({ path }) => /\.txt$/i.test(path))) {
		const bytes = new Uint8Array(await file.arrayBuffer());
		// older versions of the PowerShell write UTF-16
		const text = new TextDecoder(bytes[0] === 0xFF && bytes[1] === 0xFE ? "utf-16le" : "utf-8").decode(bytes);
		for (const line of text.replace(COLORS, "").split(/\r?\n/)) {
			const [, id, sport] = line.match(LISTED_TOUR) ?? [];
			if (id) {
				bikes.set(id, bikeFor(sport));
			}
		}
	}
	return bikes;
}

/**
 * The tours in a folder with their pictures, which are in a folder with the same name as the file.
 *
 * `files` have their `path` in the folder. The `bike` of a tour is null if it was none, and undefined if that is unknown.
 * `others` is the number of GPX files that do not come from Komoot.
 */
export async function readKomootFolder(files) {
	const pictures = Map.groupBy(files.filter(({ path }) => /\.(jpe?g|png)$/i.test(path)), ({ path }) => path.replace(/\/[^/]*$/, ""));
	const bikes = await readBikes(files);
	const tours = new Map();
	let others = 0;
	for (const { file, path } of files.filter(({ path }) => /\.gpx$/i.test(path))) {
		const tour = readKomootTour(await file.slice(0, HEAD_BYTES).text());
		if (tour) {
			// the same tour may have been exported with several names
			const previous = tours.get(tour.id);
			const own = (pictures.get(`${path.replace(/\.gpx$/i, "")}_images`) ?? []).map((picture) => picture.file);
			const latest = previous && previous.file.lastModified > file.lastModified ? previous.file : file;
			tours.set(tour.id, { ...tour, bike: bikes.get(tour.id), file: latest, pictures: [...(previous?.pictures ?? []), ...own] });
		} else {
			others++;
		}
	}
	return { tours: [...tours.values()].sort((a, b) => a.name.localeCompare(b.name, "de")), others };
}
