/** Milliseconds that the cloud draws back before it blows, and how long it blows then. */
export const WIND_UP = 220;
export const BLOWING = 600;

/** The cloud of the rain icon. It looks to the right, the middle of its mouth is at 70, 35. */
const SHAPE = "M19.6 47.5a15 15 0 0 1-.9-29.9A20.2 20.2 0 0 1 56.4 22.2a12.9 12.9 0 0 1 2.3 25.3z";
const DRAWING = `<svg viewBox="0 0 80 52" aria-hidden="true">
	<defs>
		<linearGradient id="cloud-body" x1="0" y1="0" x2="0" y2="1"><stop class="cloud__top"/><stop class="cloud__bottom" offset="1"/></linearGradient>
		<radialGradient id="cloud-cheek">
			<stop class="cloud__blush" stop-opacity=".75"/><stop class="cloud__blush" offset=".45" stop-opacity=".45"/><stop class="cloud__blush" offset="1" stop-opacity="0"/>
		</radialGradient>
	</defs>
	<path class="cloud__back" d="${SHAPE}" transform="translate(-5 -5)"/>
	<path d="${SHAPE}" fill="url(#cloud-body)"/>
	<path class="cloud__eye" d="M49 27.5q3.5 3 7 0"/>
	<circle class="cloud__cheek" cx="53" cy="37" r="7.5" fill="url(#cloud-cheek)"/>
	<g class="cloud__mouth"><ellipse class="cloud__lips" cx="67" cy="35" rx="7" ry="8"/><ellipse class="cloud__opening" cx="69.5" cy="35" rx="3.6" ry="5"/></g>
</svg>`;
const WIND = `<svg class="cloud__wind" viewBox="0 0 80 52" aria-hidden="true">
	<path pathLength="1" d="M6 25H54C67 25 67 9 56 10 50 11 51 18 56 17"/>
	<path pathLength="1" d="M12 34H74"/>
	<path pathLength="1" d="M6 43H44C55 43 55 54 46 53"/>
</svg>`;

/** A cloud instead of the cursor. Its mouth is where the cursor would be. */
export function createCloud() {
	const cloud = document.createElement("div");
	cloud.className = "cloud";
	cloud.setAttribute("aria-hidden", "true");
	cloud.innerHTML = `<div class="cloud__side"><div class="cloud__breath"><div class="cloud__drawing">${DRAWING}</div></div>${WIND}</div>`;
	document.body.append(cloud);
	const drawing = cloud.querySelector(".cloud__drawing");
	const gusts = cloud.querySelectorAll(".cloud__wind path");

	return {
		/**
		 * @param direction 1 if it blows to the right, -1 to the left
		 * @param tilt how far it looks down, in degrees
		 * @param windTilt the same for its wind
		 * @param breath how much air it has taken, from 0 to 1
		 */
		show(x, y, { direction, tilt, windTilt, breath }) {
			cloud.style.transform = `translate(${x}px, ${y}px)`;
			cloud.style.setProperty("--direction", direction);
			cloud.style.setProperty("--tilt", `${tilt.toFixed(1)}deg`);
			cloud.style.setProperty("--wind-tilt", `${windTilt.toFixed(1)}deg`);
			cloud.style.setProperty("--breath", breath.toFixed(3));
			cloud.classList.add("is-visible");
			document.documentElement.classList.add("has-cloud-cursor");
		},
		hide() {
			cloud.classList.remove("is-visible");
			document.documentElement.classList.remove("has-cloud-cursor");
		},
		blow() {
			const duration = WIND_UP + BLOWING;
			const drawnBack = WIND_UP / duration;
			drawing.animate([
				{ transform: "none", easing: "ease-out" },
				{ transform: "translateX(-14px) scale(1.18)", offset: drawnBack, easing: "cubic-bezier(.3, 0, .2, 1)" },
				{ transform: "translateX(5px) scale(1.08, .86)", offset: drawnBack + 0.15 },
				{ transform: "translateX(3px) scale(1, .9)", offset: 0.85, easing: "ease-in-out" },
				{ transform: "none" },
			], { duration });
			gusts.forEach((gust, index) => gust.animate([
				{ strokeDashoffset: 1, opacity: 1 },
				{ strokeDashoffset: 0, opacity: 1, offset: 0.55 },
				{ strokeDashoffset: -1, opacity: 0 },
			], { duration: BLOWING, delay: WIND_UP + index * 50, easing: "ease-out" }));
		},
	};
}
