/** The heart of the logo with a crown, on two wheels, the same as in fragments/icons.html. Each needs its own mask, a hidden one would hide the others. */
export function createRider(id) {
	const rider = document.createElement("div");
	rider.className = "rider";
	rider.innerHTML = `<svg viewBox="0 -24 64 82" aria-hidden="true">
		<defs><mask id="${id}" maskUnits="userSpaceOnUse" x="-10" y="-40" width="90" height="110">
			<path d="M-10-40H80V70H-10z" fill="#fff"/><circle cx="12" cy="47.5" r="13.5"/><circle cx="52" cy="47.5" r="13.5"/>
		</mask></defs>
		<g mask="url(#${id})"><g transform="rotate(12 32 40)">
			<path d="M32 55C16 43 9 35 9 23 9 8 27 5 32 17 37 5 55 8 55 23 55 35 48 43 32 55z" fill="var(--color-route)"/>
			<g class="rider__crown" fill="var(--color-logo-heart)">
				<path d="M18 5 14-13 25-5 32-19 39-5 50-13 46 5z" stroke="var(--color-logo-heart)" stroke-width="2.5" stroke-linejoin="round"/>
				<circle cx="13" cy="-15" r="3.2"/><circle cx="32" cy="-20" r="3.2"/><circle cx="51" cy="-15" r="3.2"/>
			</g>
		</g></g>
		<g fill="none" stroke="var(--color-sign-dark)" stroke-width="5"><circle cx="12" cy="47.5" r="8"/><circle cx="52" cy="47.5" r="8"/></g>
	</svg>`;
	return rider;
}
