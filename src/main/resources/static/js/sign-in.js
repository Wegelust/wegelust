const dialog = document.querySelector("#sign-in");

/** Shown when the session has ended. The page stays as it is, because it may contain a route that has not been saved. */
export function askToSignIn() {
	if (dialog && !dialog.open) {
		dialog.showModal();
	}
}

/** The user comes back from the tab where they have signed in. */
async function check() {
	if (!dialog?.open) {
		return;
	}
	const response = await fetch("/api/session", { headers: { "X-Requested-With": "fetch" } }).catch(() => null);
	if (!response?.ok) {
		return;
	}
	dialog.close();
	const { user } = await response.json();
	if (String(user) !== document.body.dataset.user) {
		// this page belongs to somebody else
		location.assign("/");
	}
}

window.addEventListener("focus", check);
document.querySelector("#sign-in-later")?.addEventListener("click", () => dialog.close());
