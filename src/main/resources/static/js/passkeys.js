import { call } from "./api.js";

/** Passkeys are bytes for the browser and base64url for the server. */
const encode = (buffer) => btoa(String.fromCharCode(...new Uint8Array(buffer)))
	.replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
const decode = (text) => Uint8Array.from(atob(text.replaceAll("-", "+").replaceAll("_", "/")), (char) => char.charCodeAt(0));
const decodeIds = (credentials) => (credentials ?? []).map((credential) => ({ ...credential, id: decode(credential.id) }));

const errorMessage = document.querySelector("#passkey-error");

async function post(url, body, type = "application/json") {
	const response = await call(url, { method: "POST", headers: { "Content-Type": type }, body });
	if (!response.ok) {
		const { detail } = await response.json().catch(() => ({}));
		throw new Error(response.status === 422 && detail ? detail : "Das hat nicht geklappt. Lade die Seite neu und versuche es noch einmal.");
	}
	return response.json();
}

async function create(form) {
	const options = await post("/passkeys/optionen", new URLSearchParams({ password: form.elements.password?.value ?? "" }),
		"application/x-www-form-urlencoded");
	const credential = await navigator.credentials.create({
		publicKey: {
			...options, challenge: decode(options.challenge), user: { ...options.user, id: decode(options.user.id) },
			excludeCredentials: decodeIds(options.excludeCredentials),
		},
	});
	const { response } = credential;
	return post("/passkeys", JSON.stringify({
		label: form.elements.label.value,
		credential: {
			...common(credential),
			response: {
				attestationObject: encode(response.attestationObject), clientDataJSON: encode(response.clientDataJSON),
				transports: response.getTransports?.() ?? [],
			},
		},
	}));
}

async function check() {
	const options = await post("/anmelden/passkey/optionen");
	const credential = await navigator.credentials.get({
		publicKey: { ...options, challenge: decode(options.challenge), allowCredentials: decodeIds(options.allowCredentials) },
	});
	const { response } = credential;
	return post("/anmelden/passkey", JSON.stringify({
		...common(credential),
		response: {
			authenticatorData: encode(response.authenticatorData), clientDataJSON: encode(response.clientDataJSON),
			signature: encode(response.signature), userHandle: response.userHandle ? encode(response.userHandle) : undefined,
		},
	}));
}

const common = (credential) => ({
	id: credential.id, rawId: encode(credential.rawId), type: credential.type,
	clientExtensionResults: credential.getClientExtensionResults(), authenticatorAttachment: credential.authenticatorAttachment,
});

function explain(error) {
	switch (error.name) {
		case "NotAllowedError": return "Der Vorgang wurde abgebrochen oder hat zu lange gedauert.";
		case "InvalidStateError": return "Dieses Gerät hat schon einen Passkey für dein Konto.";
		case "SecurityError": return "Passkeys funktionieren nur unter der Adresse, die für Wegelust eingestellt ist.";
		default: return error.message;
	}
}

function setup(selector, action) {
	const form = document.querySelector(selector);
	form?.addEventListener("submit", async (event) => {
		event.preventDefault();
		const button = form.querySelector("[type=submit]");
		errorMessage.hidden = true;
		button.disabled = true;
		try {
			if (!window.PublicKeyCredential) {
				throw new Error("Dieser Browser unterstützt keine Passkeys.");
			}
			location.assign((await action(form)).location);
		} catch (error) {
			errorMessage.textContent = explain(error);
			errorMessage.hidden = false;
			button.disabled = false;
		}
	});
}

setup("#passkey-create", create);
setup("#passkey-check", check);
