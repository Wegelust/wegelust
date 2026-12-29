/**
 * The messages Garmin devices exchange with a phone. Garmin does not document them. What is known comes from
 * Gadgetbridge (https://codeberg.org/Freeyourgadget/Gadgetbridge, AGPL-3.0), this is a translation of the parts
 * that are needed to send a course.
 */
export const TYPE = {
	RESPONSE: 5000,
	UPLOAD_REQUEST: 5003,
	FILE_TRANSFER_DATA: 5004,
	CREATE_FILE: 5005,
	DEVICE_INFORMATION: 5024,
	SYSTEM_EVENT: 5030,
	SUPPORTED_FILE_TYPES_REQUEST: 5031,
	CONFIGURATION: 5050,
	AUTH_NEGOTIATION: 5101,
};
export const STATUS = { ACK: 0, UNSUPPORTED: 2 };
export const EVENT = { SYNC_COMPLETE: 0, PAIR_COMPLETE: 4, SYNC_READY: 8, SETUP_WIZARD_COMPLETE: 14 };

/** Data type and sub type of a course. */
const COURSE = [128, 6];
/** What a phone is able to do. Only what is needed for courses, so that the device does not ask for anything else. */
const CAPABILITIES = { CONNECT_MOBILE_FIT_LINK: 0, SYNC: 3, HOST_INITIATED_SYNC: 5, COURSE_DOWNLOAD: 17, CYCLING: 44, MULTI_LINK: 76 };
const CAPABILITY_BYTES = 16;
/** Bytes of a message with a part of a file that are not from the file. */
export const DATA_OVERHEAD = 13;

const CRC_TABLE = [
	0x0000, 0xcc01, 0xd801, 0x1400, 0xf001, 0x3c00, 0x2800, 0xe401,
	0xa001, 0x6c00, 0x7800, 0xb401, 0x5000, 0x9c01, 0x8801, 0x4400,
];

export function crc16(bytes, crc = 0) {
	for (const byte of bytes) {
		crc = (crc >> 4) ^ CRC_TABLE[crc & 15] ^ CRC_TABLE[byte & 15];
		crc = (crc >> 4) ^ CRC_TABLE[crc & 15] ^ CRC_TABLE[byte >> 4];
	}
	return crc;
}

const u8 = (value) => [value & 0xff];
const u16 = (value) => [value & 0xff, (value >> 8) & 0xff];
const u32 = (value) => [...u16(value), ...u16(value >>> 16)];
const text = (value) => {
	const bytes = new TextEncoder().encode(value);
	return [bytes.length, ...bytes];
};

/** Adds length and checksum. */
export function message(type, ...parts) {
	const content = [...u16(type), ...parts.flatMap((part) => [...part])];
	const bytes = [...u16(content.length + 4), ...content];
	return Uint8Array.from([...bytes, ...u16(crc16(bytes))]);
}

/** The type and a view on what follows it, or null if the message is damaged. */
export function parse(bytes) {
	const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
	const end = bytes.length - 2;
	if (end < 4 || view.getUint16(0, true) !== bytes.length || view.getUint16(end, true) !== crc16(bytes.subarray(0, end))) {
		return null;
	}
	const type = view.getUint16(2, true);
	return {
		// there is a short form that also contains a sequence number
		type: type & 0x8000 ? (type & 0xff) + 5000 : type,
		body: new DataView(bytes.buffer, bytes.byteOffset + 4, end - 4),
	};
}

export const status = (type, code) => message(TYPE.RESPONSE, u16(type), u8(code));
export const systemEvent = (event) => message(TYPE.SYSTEM_EVENT, u8(event), u8(0));
export const supportedFileTypes = () => message(TYPE.SUPPORTED_FILE_TYPES_REQUEST);

/** Tells the device who it is connected to. */
export function hostInformation(body) {
	const protocolFlags = Math.floor(body.getUint16(0, true) / 100) === 1 ? 1 : 0;
	return message(TYPE.RESPONSE, u16(TYPE.DEVICE_INFORMATION), u8(STATUS.ACK), u16(150), u16(0xffff), u32(0xffffffff),
		u16(7791), u16(0xffff), text("Radtour"), text("Radtour"), text("Radtour"), u8(protocolFlags));
}

export const maxPacketSize = (body) => body.getUint16(10, true);

export function configuration() {
	const bits = new Uint8Array(CAPABILITY_BYTES);
	Object.values(CAPABILITIES).forEach((bit) => {
		bits[bit >> 3] |= 1 << (bit & 7);
	});
	return message(TYPE.CONFIGURATION, u8(bits.length), bits);
}

/**
 * Tells that no additional authentication is supported. Accepting what the device asks for would require further steps,
 * and an Edge 530 disconnects when they do not follow.
 */
export const authNegotiated = (body) => message(TYPE.RESPONSE, u16(TYPE.AUTH_NEGOTIATION), u8(STATUS.ACK), u8(0),
	u8(body.getUint8(0)), u32(0));

export function createCourse(size) {
	const id = crypto.getRandomValues(new Uint8Array(8));
	return message(TYPE.CREATE_FILE, u32(size), COURSE, u16(0), u8(0), u8(0), u16(0xffff), u16(0), id);
}

export const uploadRequest = (fileIndex, size) =>
	message(TYPE.UPLOAD_REQUEST, u16(fileIndex), u32(size), u32(0), u16(0));

/** The checksum covers the file up to the end of this part. */
export const fileData = (part, offset, crc) => message(TYPE.FILE_TRANSFER_DATA, u8(0), u16(crc), u32(offset), part);

/** Replaces the zeros, which then mark where a message begins and ends. */
export function encodeFrame(bytes) {
	const result = [0];
	let block = [];
	const finish = (code) => {
		result.push(code, ...block);
		block = [];
	};
	for (const byte of bytes) {
		if (byte === 0) {
			finish(block.length + 1);
		} else {
			block.push(byte);
			if (block.length === 254) {
				finish(255);
			}
		}
	}
	finish(block.length + 1);
	return Uint8Array.from([...result, 0]);
}

function decodeFrame(bytes) {
	const result = [];
	for (let i = 0; i < bytes.length;) {
		const code = bytes[i];
		if (i + code > bytes.length) {
			return null;
		}
		result.push(...bytes.slice(i + 1, i + code));
		i += code;
		if (code !== 255 && i < bytes.length) {
			result.push(0);
		}
	}
	return Uint8Array.from(result);
}

/** Puts messages together that arrive in pieces. Damaged ones are left out. */
export function createFrameReader(onMessage) {
	let bytes = [];
	return (piece) => {
		for (const byte of piece) {
			if (byte !== 0) {
				bytes.push(byte);
			} else if (bytes.length > 0) {
				const decoded = decodeFrame(bytes);
				bytes = [];
				if (decoded) {
					onMessage(decoded);
				}
			}
		}
	};
}
