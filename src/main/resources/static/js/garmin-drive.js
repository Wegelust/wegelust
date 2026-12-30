/** Devices move what is in this folder to their courses, as soon as they are disconnected from the computer. */
const NEW_FILES = "NewFiles";
const DATABASE = "radtour.garmin";
const STORE = "drives";
const KEY = "last";

/** Only browsers like Chrome are able to write to a drive. */
export const drivesSupported = () => "showDirectoryPicker" in window;

/** The database keeps the drive, the local storage is only able to keep texts. */
function withStore(mode, action) {
	return new Promise((resolve, reject) => {
		const opening = indexedDB.open(DATABASE, 1);
		opening.onupgradeneeded = () => opening.result.createObjectStore(STORE);
		opening.onerror = () => reject(opening.error);
		opening.onsuccess = () => {
			const database = opening.result;
			const transaction = database.transaction(STORE, mode);
			const request = action(transaction.objectStore(STORE));
			transaction.oncomplete = () => {
				database.close();
				resolve(request.result);
			};
			transaction.onabort = () => {
				database.close();
				reject(transaction.error);
			};
		};
	});
}

/** The folder with this name, no matter whether it is in upper or lower case. Null if there is none. */
async function folder(parent, name) {
	for await (const entry of parent.values()) {
		if (entry.kind === "directory" && entry.name.toLowerCase() === name.toLowerCase()) {
			return entry;
		}
	}
	return null;
}

/** Accepts the drive as well as the folders on the way to the new files. Null if it is not a Garmin. */
async function findNewFiles(chosen) {
	if (chosen.name.toLowerCase() === NEW_FILES.toLowerCase()) {
		return chosen;
	}
	const garmin = await folder(chosen, "Garmin");
	return await folder(garmin ?? chosen, NEW_FILES);
}

/** The browser asks for permission again after it has been closed. */
async function rememberedDrive() {
	const drive = await withStore("readonly", (store) => store.get(KEY)).catch(() => null);
	return drive && await drive.requestPermission({ mode: "readwrite" }) === "granted" ? drive : null;
}

/** The new files of the last drive, or null if it has not been chosen yet or is not connected. */
async function rememberedNewFiles() {
	try {
		const drive = await rememberedDrive();
		return drive && await findNewFiles(drive);
	} catch (error) {
		if (error.name === "NotFoundError") {
			throw new Error("Das Garmin-Gerät ist nicht angeschlossen. Nach dem Einstecken dauert es einen Moment, bis das Laufwerk erscheint.");
		}
		throw error;
	}
}

/**
 * The folder for new files of the Garmin. Asks for the drive if it is not known yet, so it has to be called right
 * after a click.
 */
export async function openGarmin() {
	const remembered = await rememberedNewFiles();
	if (remembered) {
		return remembered;
	}
	const drive = await window.showDirectoryPicker({ id: "garmin", mode: "readwrite" });
	const newFiles = await findNewFiles(drive);
	if (!newFiles) {
		throw new Error("Das ist kein Garmin-Gerät. Bitte das Laufwerk GARMIN auswählen.");
	}
	await withStore("readwrite", (store) => store.put(drive, KEY));
	return newFiles;
}

export async function copyTo(directory, fileName, content) {
	const file = await directory.getFileHandle(fileName, { create: true });
	const writable = await file.createWritable();
	await writable.write(content);
	await writable.close();
}
