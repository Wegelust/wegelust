package de.wegelust.garmin;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Optional;

/** Encrypts what others must not read in the database or its backups. */
final class SecretBox {

	private static final int MIN_KEY_LENGTH = 32;
	private static final int NONCE_BYTES = 12;
	private static final int TAG_BITS = 128;

	private final SecretKeySpec key;
	private final SecureRandom random = new SecureRandom();

	/** @param key random characters, not a password that somebody has thought of */
	SecretBox(String key) {
		if (key.length() < MIN_KEY_LENGTH) {
			throw new IllegalArgumentException("The encryption key needs at least " + MIN_KEY_LENGTH + " characters");
		}
		try {
			this.key = new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)), "AES");
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	/** @param owner needed to read it again, so it is of no use for anybody else */
	byte[] encrypt(String secret, String owner) {
		byte[] nonce = new byte[NONCE_BYTES];
		random.nextBytes(nonce);
		try {
			byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, nonce, owner).doFinal(secret.getBytes(StandardCharsets.UTF_8));
			return ByteBuffer.allocate(NONCE_BYTES + encrypted.length).put(nonce).put(encrypted).array();
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Empty if it was encrypted with another key or for another owner. */
	Optional<String> decrypt(byte[] content, String owner) {
		ByteBuffer buffer = ByteBuffer.wrap(content);
		byte[] nonce = new byte[NONCE_BYTES];
		buffer.get(nonce);
		byte[] encrypted = new byte[buffer.remaining()];
		buffer.get(encrypted);
		try {
			return Optional.of(new String(cipher(Cipher.DECRYPT_MODE, nonce, owner).doFinal(encrypted), StandardCharsets.UTF_8));
		} catch (AEADBadTagException e) {
			return Optional.empty();
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	private Cipher cipher(int mode, byte[] nonce, String owner) throws GeneralSecurityException {
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
		cipher.updateAAD(owner.getBytes(StandardCharsets.UTF_8));
		return cipher;
	}
}
