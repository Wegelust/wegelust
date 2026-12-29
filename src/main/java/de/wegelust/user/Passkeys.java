package de.wegelust.user;

import de.wegelust.WegelustProperties;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.webauthn.api.AuthenticatorAssertionResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorSelectionCriteria;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.api.PublicKeyCredential;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRequestOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.ResidentKeyRequirement;
import org.springframework.security.web.webauthn.api.UserVerificationRequirement;
import org.springframework.security.web.webauthn.jackson.WebauthnJacksonModule;
import org.springframework.security.web.webauthn.management.ImmutablePublicKeyCredentialCreationOptionsRequest;
import org.springframework.security.web.webauthn.management.ImmutablePublicKeyCredentialRequestOptionsRequest;
import org.springframework.security.web.webauthn.management.ImmutableRelyingPartyRegistrationRequest;
import org.springframework.security.web.webauthn.management.JdbcPublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.JdbcUserCredentialRepository;
import org.springframework.security.web.webauthn.management.RelyingPartyAuthenticationRequest;
import org.springframework.security.web.webauthn.management.RelyingPartyPublicKey;
import org.springframework.security.web.webauthn.management.Webauthn4JRelyingPartyOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** The second factor. It is bound to the address of Wegelust, so it can not be used on a page that only looks like it. */
@Service
public class Passkeys {

	private static final int MAX_LABEL_LENGTH = 50;

	private final JsonMapper mapper = JsonMapper.builder().addModule(new WebauthnJacksonModule()).build();
	private final JdbcClient jdbc;
	private final JdbcPublicKeyCredentialUserEntityRepository entities;
	private final JdbcUserCredentialRepository credentials;
	private final Webauthn4JRelyingPartyOperations operations;

	Passkeys(JdbcClient jdbc, JdbcOperations operations, WegelustProperties properties) {
		this.jdbc = jdbc;
		this.entities = new JdbcPublicKeyCredentialUserEntityRepository(operations);
		this.credentials = new JdbcUserCredentialRepository(operations);
		URI url = properties.baseUrl();
		this.operations = new Webauthn4JRelyingPartyOperations(entities, credentials,
			PublicKeyCredentialRpEntity.builder().id(url.getHost()).name("Wegelust").build(),
			Set.of(url.getScheme() + "://" + url.getAuthority()));
		// the device has to check a finger, a face or a PIN, possessing it is not enough
		this.operations.setCustomizeRequestOptions(options -> options.userVerification(UserVerificationRequirement.REQUIRED));
		this.operations.setCustomizeCreationOptions(options -> options.authenticatorSelection(AuthenticatorSelectionCriteria.builder()
			.userVerification(UserVerificationRequirement.REQUIRED).residentKey(ResidentKeyRequirement.PREFERRED).build()));
	}

	public boolean exist(String username) {
		return !find(username).isEmpty();
	}

	/** The oldest first. */
	public List<Passkey> find(String username) {
		PublicKeyCredentialUserEntity entity = entities.findByUsername(username);
		return entity == null ? List.of() : credentials.findByUserId(entity.getId()).stream()
			.sorted(Comparator.comparing(CredentialRecord::getCreated))
			.map(record -> new Passkey(record.getCredentialId().toBase64UrlString(), record.getLabel(), record.getCreated(), record.getLastUsed()))
			.toList();
	}

	PublicKeyCredentialCreationOptions creationOptions(Authentication user) {
		return operations.createPublicKeyCredentialCreationOptions(new ImmutablePublicKeyCredentialCreationOptionsRequest(user));
	}

	PublicKeyCredentialRequestOptions requestOptions(Authentication user) {
		return operations.createCredentialRequestOptions(new ImmutablePublicKeyCredentialRequestOptionsRequest(user));
	}

	String toJson(Object options) {
		return mapper.writeValueAsString(options);
	}

	/** @param answer of the browser to the options, together with a label */
	void register(PublicKeyCredentialCreationOptions options, String answer) {
		RelyingPartyPublicKey key = mapper.readValue(answer, RelyingPartyPublicKey.class);
		String label = key.getLabel().strip();
		if (label.isEmpty() || label.length() > MAX_LABEL_LENGTH) {
			throw new IllegalArgumentException("Not a valid label");
		}
		operations.registerCredential(new ImmutableRelyingPartyRegistrationRequest(options,
			new RelyingPartyPublicKey(key.getCredential(), label)));
	}

	/** Throws an exception if the answer of the browser is not from a passkey of this user. */
	void verify(PublicKeyCredentialRequestOptions options, String answer, String username) {
		PublicKeyCredential<AuthenticatorAssertionResponse> credential = mapper.readValue(answer, new TypeReference<>() {
		});
		PublicKeyCredentialUserEntity owner = operations.authenticate(new RelyingPartyAuthenticationRequest(options, credential));
		if (!owner.getName().equals(username)) {
			throw new IllegalArgumentException("The passkey belongs to somebody else");
		}
	}

	/** @param keepOne for an admin, who must not be without a second factor */
	@Transactional
	public void remove(String username, String id, boolean keepOne) {
		// two requests at the same time must not remove the last two
		jdbc.sql("select id from user_entities where name = :name for update").param("name", username).query(String.class).optional();
		List<Passkey> existing = find(username);
		if (existing.stream().noneMatch(passkey -> passkey.id().equals(id))) {
			return;
		}
		if (keepOne && existing.size() == 1) {
			throw new AccountException("Ein Admin braucht mindestens einen Passkey. Richte zuerst einen anderen ein.");
		}
		credentials.delete(Bytes.fromBase64(id));
	}

	/** For the command on the server, if all devices are lost. */
	void removeAll(String username) {
		jdbc.sql("delete from user_entities where name = :name").param("name", username).update();
	}

	public record Passkey(String id, String label, Instant created, Instant lastUsed) {
	}
}
