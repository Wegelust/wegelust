import {
	authNegotiated, configuration, crc16, createCourse, createFrameReader, DATA_OVERHEAD, encodeFrame, EVENT, fileData,
	hostInformation, maxPacketSize, parse, STATUS, status, supportedFileTypes, systemEvent, TYPE, uploadRequest,
} from "./garmin-protocol.js";

const uuid = (start) => `${start}-667b-11e3-949a-0800200c9a66`;
/** What devices announce that wait for a phone. Not all of them tell their name before they are connected. */
const ANNOUNCED = uuid("6a4e3e10");
/** Newer devices have several services on one connection, each message starts with the handle of its service. */
const MULTI_LINK = uuid("6a4e2800");
const MULTI_LINK_PAIRS = [0, 1, 2, 3, 4].map((n) => ({ receive: uuid(`6a4e281${n}`), send: uuid(`6a4e282${n}`) }));
const DIRECT = [
	{ service: uuid("6a4e2401"), receive: uuid("6a4ecd28"), send: uuid("6a4e4c80") },
	{
		service: "9b012401-bc30-ce9a-e111-0f67e491abde", receive: "4acbcd28-7425-868e-f447-915c8f00d0cb",
		send: "df334c80-e6a7-d082-274d-78fc66f85e16",
	},
];
const HANDLE_REQUEST = { REGISTER: 0, REGISTERED: 1, CLOSE_ALL: 5, ALL_CLOSED: 6 };
const MESSAGE_SERVICE = 1;
/** Any number, the device repeats it in its answers. */
const CLIENT_ID = [2, 0, 0, 0, 0, 0, 0, 0];
/** Every connection is able to send this many bytes at once. */
const MIN_WRITE = 20;
/** Larger ones have not been tried. */
const MAX_PACKET = 500;
const PAIRED_KEY = "radtour.garmin-paired";
/** Pairing has to be confirmed on the device and on the computer. */
const CONNECT_MILLIS = 60_000;
const ANSWER_MILLIS = 15_000;
/** Time for the device to store the course before the connection ends. */
const FINISH_MILLIS = 1500;

const CREATE_ERRORS = {
	1: "Diese Strecke ist schon auf dem Garmin.",
	2: "Auf dem Garmin ist kein Platz mehr.",
	3: "Dieses Gerät nimmt keine Strecken per Bluetooth an.",
	4: "Auf dem Garmin sind zu viele Strecken gespeichert.",
	5: "Auf dem Garmin ist kein Platz mehr für Strecken.",
};

const hex = (bytes) => [...bytes].map((byte) => byte.toString(16).padStart(2, "0")).join(" ");
const log = (...values) => console.debug("[garmin]", ...values);
const pause = (millis) => new Promise((resolve) => {
	setTimeout(resolve, millis);
});

export const bluetoothSupported = () => "bluetooth" in navigator;

/** The browser asks the user for the device. Has to be called right after a click. */
export const chooseDevice = () => navigator.bluetooth.requestDevice({
	filters: [{ services: [ANNOUNCED] }, { namePrefix: "Edge" }],
	optionalServices: [MULTI_LINK, ...DIRECT.map(({ service }) => service)],
});

/** The characteristics to send and receive with, and whether messages start with a handle. */
async function findLink(server) {
	const services = await server.getPrimaryServices();
	log("services", services.map((service) => service.uuid));
	for (const service of services) {
		const characteristics = await service.getCharacteristics();
		log(service.uuid, characteristics.map((characteristic) => characteristic.uuid));
		const find = (id) => characteristics.find((characteristic) => characteristic.uuid === id);
		const pairs = service.uuid === MULTI_LINK ? MULTI_LINK_PAIRS : DIRECT.filter((pair) => pair.service === service.uuid);
		const pair = pairs.find(({ receive, send }) => find(receive) && find(send));
		if (pair) {
			return { receive: find(pair.receive), send: find(pair.send), multiLink: service.uuid === MULTI_LINK };
		}
	}
	throw new Error("Dieses Gerät lässt sich nicht als Garmin ansprechen.");
}

/** Sends the course, a FIT file. `onProgress` receives the part that has arrived, from 0 to 1. */
export async function sendCourse(device, course, onProgress) {
	/** Who waits for an answer, by the type of the message that is answered. */
	const waiting = new Map();
	let fail = () => {};
	const failed = new Promise((_, reject) => {
		fail = reject;
	});
	// it may fail while nobody waits
	failed.catch(() => {});
	const disconnected = () => fail(new Error("Die Verbindung zum Garmin ist abgebrochen."));
	device.addEventListener("gattserverdisconnected", disconnected);

	let link = null;
	let handle = null;
	let packetSize = MIN_WRITE;
	/** The browser does not tell how much fits into one write. The device uses all of it, so its messages show that. */
	let writeSize = MIN_WRITE;
	let writes = Promise.resolve();

	const within = (promise, millis, text) => {
		let timer;
		const timeout = new Promise((_, reject) => {
			timer = setTimeout(() => reject(new Error(text)), millis);
		});
		return Promise.race([promise, failed, timeout]).finally(() => clearTimeout(timer));
	};

	/** The browser only accepts one write after the other. */
	function write(bytes) {
		writes = writes.then(() => (link.send.properties.writeWithoutResponse
			? link.send.writeValueWithoutResponse(bytes)
			: link.send.writeValueWithResponse(bytes)));
		writes.catch(fail);
		return writes;
	}

	function send(bytes) {
		log("->", hex(bytes.subarray(0, 40)));
		const frame = encodeFrame(bytes);
		const prefix = link.multiLink ? [handle] : [];
		const size = writeSize - prefix.length;
		for (let i = 0; i < frame.length; i += size) {
			write(Uint8Array.from([...prefix, ...frame.subarray(i, i + size)]));
		}
	}

	const answerTo = (type) => within(new Promise((resolve) => {
		waiting.set(type, resolve);
	}), ANSWER_MILLIS, "Der Garmin antwortet nicht mehr.");

	const ready = Promise.withResolvers();

	function receive(bytes) {
		const received = parse(bytes);
		log("<-", hex(bytes));
		if (!received) {
			return;
		}
		const { type, body } = received;
		if (type === TYPE.RESPONSE) {
			const answered = body.getUint16(0, true);
			waiting.get(answered)?.(new DataView(body.buffer, body.byteOffset + 2, body.byteLength - 2));
			waiting.delete(answered);
		} else if (type === TYPE.DEVICE_INFORMATION) {
			packetSize = Math.min(maxPacketSize(body), MAX_PACKET);
			send(hostInformation(body));
		} else if (type === TYPE.CONFIGURATION) {
			send(status(type, STATUS.ACK));
			send(configuration());
			ready.resolve();
		} else if (type === TYPE.AUTH_NEGOTIATION) {
			send(authNegotiated(body));
		} else {
			send(status(type, STATUS.UNSUPPORTED));
		}
	}

	const readFrame = createFrameReader(receive);

	function register(reliable = 0) {
		write(Uint8Array.from([0, HANDLE_REQUEST.REGISTER, ...CLIENT_ID, MESSAGE_SERVICE, 0, reliable]));
	}

	function receiveHandle(bytes) {
		log("<- handle", hex(bytes));
		if (bytes[1] === HANDLE_REQUEST.ALL_CLOSED) {
			register();
		} else if (bytes[1] === HANDLE_REQUEST.REGISTERED && bytes[10] === MESSAGE_SERVICE) {
			if (bytes[12] !== 0) {
				fail(new Error("Der Garmin hat die Verbindung abgelehnt."));
				return;
			}
			handle = bytes[13];
		}
	}

	const received = ({ target }) => {
		const bytes = new Uint8Array(target.value.buffer, target.value.byteOffset, target.value.byteLength);
		writeSize = Math.max(writeSize, bytes.length);
		if (!link.multiLink) {
			readFrame(bytes);
		} else if (bytes[0] === 0) {
			receiveHandle(bytes);
		} else if (bytes[0] === handle) {
			readFrame(bytes.subarray(1));
		}
	};

	async function connect() {
		const server = await device.gatt.connect();
		link = await findLink(server);
		link.receive.addEventListener("characteristicvaluechanged", received);
		await link.receive.startNotifications();
		if (link.multiLink) {
			write(Uint8Array.from([0, HANDLE_REQUEST.CLOSE_ALL, ...CLIENT_ID, 0, 0, 0]));
		}
		await ready.promise;
	}

	/** Without this the device would keep waiting for the first setup to end. */
	function finishPairing() {
		if (!localStorage.getItem(PAIRED_KEY)) {
			send(systemEvent(EVENT.PAIR_COMPLETE));
			send(systemEvent(EVENT.SYNC_COMPLETE));
			send(systemEvent(EVENT.SETUP_WIZARD_COMPLETE));
		}
	}

	async function upload() {
		let answer = answerTo(TYPE.CREATE_FILE);
		send(createCourse(course.length));
		const created = await answer;
		if (created.getUint8(0) !== STATUS.ACK || created.getUint8(1) !== 0) {
			throw new Error((created.getUint8(0) === STATUS.ACK && CREATE_ERRORS[created.getUint8(1)])
				|| "Der Garmin hat die Strecke abgelehnt.");
		}
		answer = answerTo(TYPE.UPLOAD_REQUEST);
		send(uploadRequest(created.getUint16(2, true), course.length));
		const accepted = await answer;
		if (accepted.getUint8(0) !== STATUS.ACK || accepted.getUint8(1) !== 0) {
			throw new Error("Der Garmin hat die Übertragung abgelehnt.");
		}
		let crc = 0;
		for (let offset = 0; offset < course.length;) {
			const part = course.subarray(offset, offset + packetSize - DATA_OVERHEAD);
			crc = crc16(part, crc);
			answer = answerTo(TYPE.FILE_TRANSFER_DATA);
			send(fileData(part, offset, crc));
			const arrived = await answer;
			offset += part.length;
			if (arrived.getUint8(0) !== STATUS.ACK || arrived.getUint8(1) !== 0 || arrived.getUint32(2, true) !== offset) {
				throw new Error("Bei der Übertragung ist etwas verloren gegangen. Bitte noch einmal versuchen.");
			}
			onProgress(offset / course.length);
		}
		send(systemEvent(EVENT.SYNC_COMPLETE));
	}

	try {
		await within(connect(), CONNECT_MILLIS, "Der Garmin antwortet nicht. Ist er mit diesem Rechner gekoppelt?");
		log("connected", { multiLink: link.multiLink, packetSize, writeSize });
		send(supportedFileTypes());
		send(systemEvent(EVENT.SYNC_READY));
		finishPairing();
		await upload();
		await within(writes, ANSWER_MILLIS, "Der Garmin antwortet nicht mehr.");
		localStorage.setItem(PAIRED_KEY, "true");
		await pause(FINISH_MILLIS);
	} finally {
		device.removeEventListener("gattserverdisconnected", disconnected);
		link?.receive.removeEventListener("characteristicvaluechanged", received);
		device.gatt.disconnect();
	}
}
