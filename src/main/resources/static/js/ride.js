import { loadRideAdvice, loadWeatherArea, updateWeatherSettings } from "./api.js";
import { setupDeparture } from "./departure.js";
import { indexAt } from "./line.js";
import { createPatience } from "./patience.js";
import { panelMessage } from "./reachability.js";
import { describeMissing, describePlace, setupRideAdvice, showSource, SLOW_TEXT } from "./ride-advice.js";
import { createWeatherMap } from "./weather-map.js";
import { createWeatherProfile } from "./weather-profile.js";

/** So that not every key and every step causes a request, in milliseconds. */
const DELAY = 300;
/** How long it takes to play a day, whatever its length is, in milliseconds. */
const PLAY_DURATION = 24_000;
const PLAY_ICON = `<svg viewBox="0 0 12 12" aria-hidden="true"><path d="M1 0l10.5 6L1 12z"/></svg><span>Abspielen</span>`;
const PAUSE_ICON = `<svg viewBox="0 0 12 12" aria-hidden="true"><path d="M1 0h3.5v12H1zM7.5 0H11v12H7.5z"/></svg><span>Anhalten</span>`;

/**
 * When the ride begins, what matters on the way, and the weather on the map and instead of the elevation profile. It is the same
 * while planning and for a saved tour, so the elements move between both.
 *
 * `describe` returns the ride that is shown or null: its `route`, the `speed`, the `days` of a trip, the `stops` in the order
 * of the route with `meters`, `symbol` and maybe a `place`, the remembered `places`, and the number of the `selectedDay`.
 * `isHeld` tells that the route is just being changed, `onAdvice` receives what the server has answered or null, and `onView`
 * is called when the view of the weather begins or ends.
 */
export function setupRide(routeMap, { describe, isHeld, onAdvice, onView }) {
	const views = document.querySelector("#profile-views");
	const choice = document.querySelector("#profile-view");
	const play = document.querySelector("#weather-play");
	const container = document.querySelector("#weather-profile");
	const box = document.querySelector("#profile");
	const note = document.querySelector("#weather-note");
	const source = document.querySelector("#weather-source");
	const retry = document.querySelector("#weather-retry");
	const mapLoading = document.querySelector("#weather-loading");
	let ride = null;
	let advice = null;
	/** The ride that the advice belongs to, the current one may already be another one. */
	let advised = null;
	let timer = null;
	let request = null;
	let areaRequest = null;
	/** What is waited for, the advice or after it the rain on the map. */
	let isLoading = false;
	let isAreaLoading = false;
	let isAreaMissing = false;
	let isOpen = false;
	let isSuspended = false;
	/** The day of a hint that was clicked. */
	let hintDay = null;
	let meters = 0;
	let playing = null;

	const isWanted = () => document.body.dataset.weather === "true";
	const isChosen = () => choice.querySelector("input:checked").value === "weather";
	const shownDay = () => advice.days.find(({ number }) => number === (hintDay ?? advised.selectedDay)) ?? advice.days[0];
	const typeOf = (id) => [...advised.stops.map(({ place }) => place), ...advised.places].find((place) => place?.id === id)?.type;

	const departure = setupDeparture(changed);
	const hints = setupRideAdvice({ onShow: showHint, onRetry: changed, typeOf });
	const profile = createWeatherProfile((newMeters) => {
		stopPlaying();
		move(newMeters);
	});
	const weatherMap = createWeatherMap(routeMap);
	const patience = createPatience(showWaiting);

	const body = ({ route, speed, days }) => ({
		// the elevation does not matter
		coordinates: route.coordinates.map(([lon, lat]) => [lon, lat]), departure: departure.entered(), speed, days,
	});

	/** Has to be called after every change of the ride. What is visible stays until the answer arrives. */
	function changed() {
		clearTimeout(timer);
		request?.abort();
		ride = describe();
		if (!ride) {
			isLoading = false;
			use(null);
			loadingChanged();
			return;
		}
		// not as long as a waypoint is held
		if (!isHeld()) {
			isLoading = true;
			loadingChanged();
		}
		timer = setTimeout(load, DELAY);
	}

	async function load() {
		if (isHeld()) {
			timer = setTimeout(load, DELAY);
			return;
		}
		isLoading = true;
		loadingChanged();
		const current = new AbortController();
		request = current;
		const asked = ride;
		const { stops, places } = asked;
		try {
			const answer = await loadRideAdvice({
				ride: body(asked), stops: stops.map(({ meters: at, place }) => ({ meters: at, place: place ?? null })), places,
			}, current.signal);
			if (!current.signal.aborted) {
				isLoading = false;
				advised = { ...asked, selectedDay: describe()?.selectedDay ?? null };
				use(answer);
				departure.show(answer.departure, answer.suggested, answer.departureDays);
			}
		} catch (error) {
			if (!current.signal.aborted) {
				isLoading = false;
				use(null);
				hints.showError(panelMessage(error, "Ankunftszeiten und Hinweise fehlen."));
			}
		} finally {
			// otherwise the next one is already waited for
			if (!current.signal.aborted) {
				loadingChanged();
			}
		}
	}

	function loadingChanged() {
		if (isLoading || isAreaLoading) {
			patience.start();
		} else {
			patience.stop();
		}
		showWaiting();
	}

	/** Gray areas where there is nothing yet, otherwise what is there becomes paler until the new answer arrives. */
	function showWaiting() {
		const level = patience.level();
		hints.setWaiting(isLoading ? level : null);
		refresh();
		const isVisible = Boolean(level) && !container.hidden;
		const isMapEmpty = !weatherMap.hasArea();
		mapLoading.hidden = !isVisible || !isMapEmpty;
		mapLoading.textContent = level === "SLOW" ? SLOW_TEXT : "Regen wird geladen …";
		container.classList.toggle("is-waiting", isVisible && isOpen && (isLoading || !isMapEmpty));
		container.classList.toggle("is-outdated", isVisible && isOpen && isLoading);
		if (isOpen) {
			weatherMap.setFaded(isVisible);
		}
		showNote();
	}

	function endArea() {
		areaRequest?.abort();
		areaRequest = null;
		isAreaLoading = false;
		isAreaMissing = false;
	}

	function use(answer) {
		advice = answer;
		endArea();
		hints.show(advice);
		onAdvice(advice);
		refresh(true);
	}

	/** Opens or closes the view of the weather, depending on what is there and what is wanted. */
	function refresh(isNew = false) {
		const available = Boolean(advice) && isWanted() && !isSuspended;
		views.hidden = !available && !(isWanted() && ride && !isSuspended);
		const open = available && isChosen();
		const isFirst = !advice && isLoading && patience.level() !== null && isWanted() && !isSuspended && isChosen();
		if (isFirst) {
			profile.showPlaceholders();
			source.hidden = true;
		}
		box.classList.toggle("profile--weather", open || isFirst);
		container.hidden = !open && !isFirst;
		if (open !== isOpen) {
			isOpen = open;
			play.hidden = !open;
			if (!open) {
				stopPlaying();
				endArea();
				weatherMap.hide();
			}
			routeMap.setDirection(open);
			onView(open);
		} else if (!isNew) {
			return;
		}
		if (open) {
			show();
		}
	}

	function show() {
		const day = shownDay();
		meters = Math.min(Math.max(meters, day.from), day.to);
		source.hidden = !advice.fetched;
		if (advice.fetched) {
			showSource(source, advice.fetched);
		}
		if (!areaRequest) {
			loadArea();
		}
		weatherMap.setWind({
			parts: advice.course.filter((part) => part.day === day.number), stretches: advice.wind.filter((stretch) => stretch.day === day.number),
			route: advised.route, strongGusts: advice.levels.gusts,
		});
		showNote();
		profile.show({ advice, day: day.number, stops: advised.stops }, meters);
		move(meters);
	}

	/** Below the chart, either what is waited for or what is missing. */
	function showNote() {
		const isWaiting = container.classList.contains("is-waiting");
		retry.hidden = isWaiting || !isOpen || !(isAreaMissing || advice.weather === "UNAVAILABLE");
		if (isWaiting) {
			note.textContent = patience.level() === "SLOW" ? SLOW_TEXT : isLoading ? "Wetter wird geladen …" : "Regen auf der Karte wird geladen …";
			return;
		}
		if (!isOpen) {
			note.textContent = "";
			return;
		}
		const problem = isAreaMissing ? "Auf der Karte fehlt das Wetter gerade." : "";
		note.textContent = [advice.days.length > 1 ? `Tag ${shownDay().number}.` : "", describeMissing(advice) || problem].filter(Boolean).join(" ");
	}

	async function loadArea() {
		const current = new AbortController();
		areaRequest = current;
		isAreaMissing = false;
		if (!["KNOWN", "INCOMPLETE"].includes(advice.weather)) {
			weatherMap.setArea(null);
			return;
		}
		weatherMap.outdateArea();
		isAreaLoading = true;
		patience.start();
		let area = null;
		try {
			area = await loadWeatherArea({ ...body(advised), departure: advice.departure }, current.signal);
		} catch {
			// the rest is there
		}
		if (current.signal.aborted) {
			return;
		}
		isAreaLoading = false;
		isAreaMissing = !area?.grid;
		weatherMap.setArea(area);
		move(meters);
		loadingChanged();
	}

	/** In milliseconds, to find the hour in the weather of the area. */
	function instantAt(distance) {
		const parts = advice.course.filter(({ day }) => day === shownDay().number);
		const part = parts.find(({ to }) => distance <= to) ?? parts.at(-1);
		return Date.parse(part.instant) + ((distance - part.from) / (advised.speed / 3.6)) * 1000;
	}

	function move(newMeters) {
		meters = newMeters;
		profile.move(meters);
		const { coordinates, distances } = advised.route;
		weatherMap.show(instantAt(meters), coordinates[indexAt(distances, meters)].slice(0, 2));
	}

	function stopPlaying() {
		cancelAnimationFrame(playing);
		playing = null;
		play.innerHTML = PLAY_ICON;
		play.setAttribute("aria-label", "Fahrt abspielen");
	}

	function startPlaying() {
		const { from, to } = shownDay();
		if (meters >= to - 1) {
			meters = from;
		}
		const begin = meters;
		let start = null;
		const step = (now) => {
			start ??= now;
			const next = Math.min(begin + ((now - start) / PLAY_DURATION) * (to - from), to);
			playing = requestAnimationFrame(step);
			move(next);
			if (next >= to) {
				stopPlaying();
			}
		};
		play.innerHTML = PAUSE_ICON;
		play.setAttribute("aria-label", "Anhalten");
		playing = requestAnimationFrame(step);
	}

	function choose(view) {
		choice.querySelector(`[value="${view}"]`).checked = true;
		refresh();
	}

	function showHint(hint, isWeather) {
		const { coordinates, distances } = advised.route;
		if (isWeather && isWanted()) {
			stopPlaying();
			meters = hint.meters;
			hintDay = hint.day;
			choose("weather");
			if (isOpen) {
				show();
			}
		}
		routeMap.focus(coordinates[indexAt(distances, hint.meters)].slice(0, 2));
	}

	choice.addEventListener("change", () => refresh());
	retry.addEventListener("click", () => {
		if (isAreaMissing) {
			loadArea();
			showWaiting();
		} else {
			changed();
		}
	});
	play.addEventListener("click", () => (playing === null ? startPlaying() : stopPlaying()));
	stopPlaying();
	setupSwitch();

	/** In the settings. It applies and is saved at once. */
	function setupSwitch() {
		const input = document.querySelector("#weather-switch");
		const error = document.querySelector("#weather-error");
		// nobody gets any weather
		if (!input) {
			return;
		}
		let saving = Promise.resolve();
		input.addEventListener("change", () => {
			const enabled = input.checked;
			error.hidden = true;
			saving = saving.then(() => updateWeatherSettings(enabled)).then(() => {
				document.body.dataset.weather = enabled;
				document.querySelector("#weather-value").textContent = enabled ? "An" : "Aus";
				refresh();
				changed();
			}, (problem) => {
				input.checked = !enabled;
				error.textContent = panelMessage(problem, "Nicht gespeichert.");
				error.hidden = false;
			});
		});
	}

	const home = { departure: document.querySelector("#planner-departure"), advice: document.querySelector("#planner-advice") };

	return {
		changed,
		/** Whether the map shows the weather, so that the route has a single color. */
		isWeather: () => isOpen,
		/** Another day has been selected. */
		dayChanged() {
			hintDay = null;
			ride = describe();
			if (advised && ride) {
				advised = { ...advised, selectedDay: ride.selectedDay };
			}
			if (isOpen) {
				stopPlaying();
				meters = shownDay().from;
				show();
			}
		},
		/** While something else is shown instead of the route. */
		setSuspended(suspended) {
			isSuspended = suspended;
			refresh();
		},
		/** Another tour is opened, so the departure of the previous one does not matter any longer. */
		reset() {
			departure.forget();
			hints.collapse();
			hintDay = null;
			meters = 0;
		},
		/** Moves the departure and the hints to an element of a saved tour, or back to the planner without one. */
		place(target = null) {
			(target ?? home.departure).append(departure.element);
			(target ?? home.advice).append(hints.element);
		},
		/** What is known about the place with this id at the arrival, or null. */
		describePlace(id) {
			const place = advice?.places.find((other) => other.id === id);
			return place ? describePlace(place) : null;
		},
		/** What the server has answered for this route, null if it was another one. */
		adviceFor: (route) => (route && advised?.route.coordinates === route.coordinates ? advice : null),
	};
}
