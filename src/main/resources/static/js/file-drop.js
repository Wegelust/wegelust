/** An export of Komoot has two levels. Without a limit somebody could wait for the content of the whole disk. */
const MAX_DEPTH = 3;

async function childrenOf(folder) {
	const reader = folder.createReader();
	const children = [];
	for (;;) {
		// it only returns some of them at a time
		const next = await new Promise((resolve, reject) => reader.readEntries(resolve, reject));
		if (next.length === 0) {
			return children;
		}
		children.push(...next);
	}
}

/** The files with their paths, also those in folders. */
async function filesOf(entries, depth = 0) {
	const found = await Promise.all(entries.map(async (entry) => {
		if (entry.isDirectory) {
			return depth < MAX_DEPTH ? filesOf(await childrenOf(entry), depth + 1) : [];
		}
		return { file: await new Promise((resolve, reject) => entry.file(resolve, reject)), path: entry.fullPath };
	}));
	return found.flat();
}

/**
 * Accepts files and folders that are dropped anywhere in the window. The overlay tells that while they are dragged.
 * `onDrop` receives the files with their paths and whether there was a folder, or null if they could not be read.
 */
export function setupFileDrop(overlay, onDrop) {
	const hasFiles = ({ dataTransfer }) => dataTransfer?.types.includes("Files");
	/** An open dialog has to be answered first. */
	const blocked = () => document.querySelector("dialog[open]") !== null;

	// without this the browser would leave the application and open the file
	document.addEventListener("dragover", (event) => {
		if (hasFiles(event)) {
			event.preventDefault();
			event.dataTransfer.dropEffect = blocked() ? "none" : "copy";
			overlay.hidden = blocked();
		}
	});
	// it covers everything, so leaving it means leaving the window
	overlay.addEventListener("dragleave", () => {
		overlay.hidden = true;
	});
	document.addEventListener("drop", async (event) => {
		if (!hasFiles(event)) {
			return;
		}
		event.preventDefault();
		overlay.hidden = true;
		if (blocked()) {
			return;
		}
		// both are only available until the event has been handled
		const files = [...event.dataTransfer.files].map((file) => ({ file, path: file.name }));
		const entries = [...event.dataTransfer.items].map((item) => item.webkitGetAsEntry?.()).filter(Boolean);
		if (entries.some(({ isDirectory }) => isDirectory)) {
			onDrop(await filesOf(entries).catch(() => null), true);
		} else if (files.length > 0) {
			onDrop(files, false);
		}
	});
}
