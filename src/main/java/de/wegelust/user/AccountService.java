package de.wegelust.user;

import de.wegelust.recording.RecordingsChanged;
import de.wegelust.user.OneTimeLink.Kind;
import de.wegelust.WegelustProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/** Creates, changes and deletes accounts. */
@Service
public class AccountService {

	public static final int MIN_PASSWORD_LENGTH = 12;
	/** BCrypt does not look at more. */
	static final int MAX_PASSWORD_BYTES = 72;
	static final Pattern USERNAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N}._-]{1,49}");

	static final Duration INVITATION_VALIDITY = Duration.ofDays(7);
	static final Duration PASSWORD_VALIDITY = Duration.ofHours(24);

	private final UserRepository users;
	private final OneTimeLinkRepository links;
	private final UserSessions sessions;
	private final PasswordEncoder encoder;
	private final ApplicationEventPublisher events;
	private final String baseUrl;

	AccountService(UserRepository users, OneTimeLinkRepository links, UserSessions sessions, PasswordEncoder encoder,
				   ApplicationEventPublisher events, WegelustProperties properties) {
		this.users = users;
		this.links = links;
		this.sessions = sessions;
		this.encoder = encoder;
		this.events = events;
		this.baseUrl = properties.baseUrl().toString().replaceFirst("/$", "");
	}

	public List<User> users() {
		return users.findAll();
	}

	public List<OneTimeLink> openInvitations() {
		return links.findOpenInvitations();
	}

	public List<OneTimeLink> usedInvitations() {
		return links.findUsedInvitations();
	}

	/** An admin can still see for some time who has not used an invitation. */
	@Scheduled(cron = "0 45 3 * * *")
	void deleteExpiredLinks() {
		links.deleteExpired(Duration.ofDays(30));
	}

	/** Returns the link, which is not shown again. */
	public String invite(String note, boolean admin) {
		return invitationUrl(links.create(Kind.INVITATION, note.strip(), admin ? Role.ADMIN : Role.USER, null, INVITATION_VALIDITY));
	}

	/** For whoever reads the log. Replaces the one of the previous start. */
	@Transactional
	String inviteFirstAdmin() {
		links.revokeOpen(Kind.INVITATION, null);
		return invitationUrl(links.create(Kind.INVITATION, FirstAdmin.NOTE, Role.ADMIN, null, INVITATION_VALIDITY));
	}

	private String invitationUrl(String token) {
		return baseUrl + "/einladung/" + token;
	}

	public void revokeInvitation(long id) {
		links.revokeInvitation(id);
	}

	/** Returns a link to choose a new password. A previous one does not work any longer. */
	@Transactional
	public String createPasswordLink(long userId) {
		User user = users.findById(userId).orElseThrow(() -> new AccountException("Diesen Nutzer gibt es nicht mehr."));
		if (user.role() == Role.DEMO) {
			throw new AccountException("Das Passwort des Testnutzers steht in der Konfiguration.");
		}
		links.revokeOpen(Kind.PASSWORD, userId);
		return baseUrl + "/passwort/" + links.create(Kind.PASSWORD, null, null, userId, PASSWORD_VALIDITY);
	}

	/** Just looking at the link does not use it, because messengers do so for a preview. */
	public boolean isInvitation(String token) {
		return links.find(Kind.INVITATION, token).isPresent();
	}

	/** Whose password can be changed with the link. */
	public Optional<User> findPasswordLink(String token) {
		return links.find(Kind.PASSWORD, token).map(OneTimeLink::userId).flatMap(users::findById);
	}

	@Transactional
	public void acceptInvitation(String token, String username, String password, String repeated) {
		String name = Normalizer.normalize(username.strip(), Normalizer.Form.NFC);
		if (!USERNAME.matcher(name).matches()) {
			throw new AccountException("Der Benutzername braucht 2 bis 50 Zeichen: Buchstaben, Ziffern, Punkt, Minus und Unterstrich.");
		}
		checkPassword(password, repeated, name);
		OneTimeLink link = links.use(Kind.INVITATION, token).orElseThrow(AccountService::outdatedLink);
		try {
			links.setUser(link.id(), users.insert(name, encoder.encode(password), link.role()));
		} catch (DuplicateKeyException e) {
			// also takes back that the link has been used
			throw new AccountException("Dieser Benutzername ist schon vergeben.");
		}
	}

	@Transactional
	public void resetPassword(String token, String password, String repeated) {
		User user = findPasswordLink(token).orElseThrow(AccountService::outdatedLink);
		checkPassword(password, repeated, user.username());
		links.use(Kind.PASSWORD, token).orElseThrow(AccountService::outdatedLink);
		users.setPassword(user.id(), encoder.encode(password));
		sessions.end(user.username(), null);
	}

	private static AccountException outdatedLink() {
		return new AccountException("Dieser Link gilt nicht mehr. Lass dir einen neuen geben.");
	}

	/** The old password has to be checked before. */
	@Transactional
	public void changePassword(SignedInUser user, String password, String repeated, String currentSession) {
		checkPassword(password, repeated, user.getUsername());
		users.setPassword(user.id(), encoder.encode(password));
		links.revokeOpen(Kind.PASSWORD, user.id());
		sessions.end(user.getUsername(), currentSession);
	}

	private static void checkPassword(String password, String repeated, String username) {
		if (password.codePointCount(0, password.length()) < MIN_PASSWORD_LENGTH) {
			throw new AccountException("Das Passwort braucht mindestens " + MIN_PASSWORD_LENGTH + " Zeichen.");
		}
		if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
			throw new AccountException("Das Passwort ist zu lang, möglich sind " + MAX_PASSWORD_BYTES + " Zeichen.");
		}
		if (password.equalsIgnoreCase(username)) {
			throw new AccountException("Das Passwort darf nicht der Benutzername sein.");
		}
		if (!password.equals(repeated)) {
			throw new AccountException("Die beiden Passwörter sind verschieden.");
		}
	}

	@Transactional
	public void setLocked(long userId, boolean locked) {
		User user = users.findById(userId).orElseThrow(() -> new AccountException("Diesen Nutzer gibt es nicht mehr."));
		if (locked) {
			checkNotLastAdmin(user);
		}
		users.setLocked(userId, locked);
		if (locked) {
			links.revokeOpen(Kind.PASSWORD, userId);
			sessions.end(user.username(), null);
		}
	}

	/** Deletes everything that belongs to the user. */
	@Transactional
	public void delete(long userId) {
		User user = users.findById(userId).orElseThrow(() -> new AccountException("Diesen Nutzer gibt es nicht mehr."));
		checkNotLastAdmin(user);
		users.delete(userId);
		sessions.end(user.username(), null);
		events.publishEvent(new RecordingsChanged(userId));
	}

	private void checkNotLastAdmin(User user) {
		if (user.role() == Role.ADMIN && !users.existsOtherAdmin(user.id())) {
			throw new AccountException("Das ist der letzte Admin. Lade zuerst einen anderen ein.");
		}
	}

	/** For the command on the server. */
	String createPasswordLink(String username) {
		return createPasswordLink(find(username).id());
	}

	User find(String username) {
		return users.findByName(username).orElseThrow(() -> new AccountException("Diesen Nutzer gibt es nicht: " + username));
	}

	void endSessions(String username) {
		sessions.end(username, null);
	}
}
