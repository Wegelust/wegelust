/** Accepts files that are dropped anywhere in the window. The overlay tells that while they are dragged. */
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
	document.addEventListener("drop", (event) => {
		if (!hasFiles(event)) {
			return;
		}
		event.preventDefault();
		overlay.hidden = true;
		const files = [...event.dataTransfer.files];
		if (files.length > 0 && !blocked()) {
			onDrop(files);
		}
	});
}
