/** Enough for the name and the link at the beginning, before the places and the track. */
const HEAD_BYTES = 16_384;
const COMPLETED = " (Completed)";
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

/**
 * The tours in a folder with their pictures, which are in a folder with the same name as the file.
 *
 * `files` have their `path` in the folder. `others` is the number of GPX files that do not come from Komoot.
 */
export async function readKomootFolder(files) {
	const pictures = Map.groupBy(files.filter(({ path }) => /\.(jpe?g|png)$/i.test(path)), ({ path }) => path.replace(/\/[^/]*$/, ""));
	const tours = new Map();
	let others = 0;
	for (const { file, path } of files.filter(({ path }) => /\.gpx$/i.test(path))) {
		const tour = readKomootTour(await file.slice(0, HEAD_BYTES).text());
		if (tour) {
			// the same tour may have been exported with several names
			const previous = tours.get(tour.id);
			const own = (pictures.get(`${path.replace(/\.gpx$/i, "")}_images`) ?? []).map((picture) => picture.file);
			const latest = previous && previous.file.lastModified > file.lastModified ? previous.file : file;
			tours.set(tour.id, { ...tour, file: latest, pictures: [...(previous?.pictures ?? []), ...own] });
		} else {
			others++;
		}
	}
	return { tours: [...tours.values()].sort((a, b) => a.name.localeCompare(b.name, "de")), others };
}
