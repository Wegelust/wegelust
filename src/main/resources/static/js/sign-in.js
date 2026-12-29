const dialog = document.querySelector("#sign-in");
const otherUserDialog = document.querySelector("#other-user");

/** Shown when the session has ended. The page stays as it is, because it may contain a route that has not been saved. */
export function askToSignIn() {
	if (dialog && !dialog.open) {
		dialog.showModal();
	}
}

/** Somebody else has signed in, so this page can not be used any longer. */
export function endForOtherUser() {
	dialog?.close();
	if (otherUserDialog && !otherUserDialog.open) {
		otherUserDialog.showModal();
	}
}

export const isEnded = () => Boolean(otherUserDialog?.open);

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
		endForOtherUser();
	}
}

window.addEventListener("focus", check);
document.querySelector("#sign-in-later")?.addEventListener("click", () => dialog.close());
document.querySelector("#other-user-reload")?.addEventListener("click", () => location.assign("/"));
otherUserDialog?.addEventListener("cancel", (event) => event.preventDefault());
// browsers close a dialog at the second attempt, even if the first one was prevented
otherUserDialog?.addEventListener("close", () => otherUserDialog.showModal());
