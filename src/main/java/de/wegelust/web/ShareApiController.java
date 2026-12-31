package de.wegelust.web;

import de.wegelust.share.Share.Target;
import de.wegelust.share.ShareRepository;
import de.wegelust.user.SignedInUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api")
class ShareApiController {

	private final ShareRepository shares;
	private final OwnLines own;

	ShareApiController(ShareRepository shares, OwnLines own) {
		this.shares = shares;
		this.own = own;
	}

	/** Whether changes of this tour are visible for others as soon as they are saved. */
	@GetMapping("/shares/tours/{id}")
	Map<String, Boolean> tour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		own.tour(user, id);
		return Map.of("shared", shares.find(user.id(), Target.tour(id)).isPresent());
	}
}
