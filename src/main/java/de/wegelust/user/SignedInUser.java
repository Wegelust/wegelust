package de.wegelust.user;

import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.io.Serial;
import java.util.Collection;
import java.util.List;

/** Is kept in the session, where it is stored in the database without the hash of the password. */
public final class SignedInUser implements UserDetails, CredentialsContainer {

	@Serial
	private static final long serialVersionUID = 1;

	private final long id;
	private final String username;
	private final Role role;
	private final boolean locked;
	private final @Nullable Instant passwordChangedAt;
	private @Nullable String passwordHash;

	public SignedInUser(long id, String username, Role role, boolean locked, @Nullable String passwordHash) {
		this(id, username, role, locked, passwordHash, null);
	}

	SignedInUser(long id, String username, Role role, boolean locked, @Nullable String passwordHash, @Nullable Instant passwordChangedAt) {
		this.id = id;
		this.username = username;
		this.role = role;
		this.locked = locked;
		this.passwordHash = passwordHash;
		this.passwordChangedAt = passwordChangedAt;
	}

	public long id() {
		return id;
	}

	/** Of the password that has been used to sign in. Always known, except in tests. */
	@Nullable Instant passwordChangedAt() {
		return passwordChangedAt;
	}

	public Role role() {
		return role;
	}

	public boolean isDemo() {
		return role == Role.DEMO;
	}

	public boolean isAdmin() {
		return role == Role.ADMIN;
	}

	@Override
	public Collection<? extends GrantedAuthority> getAuthorities() {
		return List.of(new SimpleGrantedAuthority("ROLE_" + role));
	}

	@Override
	public String getUsername() {
		return username;
	}

	@Override
	public @Nullable String getPassword() {
		return passwordHash;
	}

	@Override
	public boolean isAccountNonLocked() {
		return !locked;
	}

	@Override
	public void eraseCredentials() {
		passwordHash = null;
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof SignedInUser user && user.id == id;
	}

	@Override
	public int hashCode() {
		return Long.hashCode(id);
	}

	/** Without the name, because this may end up in a log. */
	@Override
	public String toString() {
		return "user " + id;
	}
}
