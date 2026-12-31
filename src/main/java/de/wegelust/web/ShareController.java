package de.wegelust.web;

import de.wegelust.geo.Coordinate;
import de.wegelust.share.HiddenAreas;
import de.wegelust.share.Share;
import de.wegelust.share.Share.Options;
import de.wegelust.share.Share.Target;
import de.wegelust.share.ShareRepository;
import de.wegelust.share.VisibleLine;
import de.wegelust.user.SignedInUser;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/** Where the owner shares a tour or a ride, and ends that. Each answer is the content of the section in the panel. */
@Controller
class ShareController {

	private final ShareRepository shares;
	private final HiddenAreas hidden;
	private final OwnLines own;

	ShareController(ShareRepository shares, HiddenAreas hidden, OwnLines own) {
		this.shares = shares;
		this.hidden = hidden;
		this.own = own;
	}

	@ModelAttribute
	void neverCache(HttpServletResponse response) {
		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
	}

	@GetMapping("/touren/{id}/teilen")
	String tour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, Model model) {
		return show(user, Target.tour(id), own.tour(user, id).coordinates(), model);
	}

	@GetMapping("/aufzeichnungen/{id}/teilen")
	String recording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, Model model) {
		return show(user, Target.recording(id), own.recording(user, id).coordinates(), model);
	}

	/** Also changes what an existing link shows. */
	@PostMapping("/touren/{id}/teilen")
	String shareTour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, @RequestParam(defaultValue = "false") boolean showStart,
					 @RequestParam(defaultValue = "false") boolean showEnd, @RequestParam(defaultValue = "false") boolean showPictures, Model model) {
		return save(user, Target.tour(id), own.tour(user, id).coordinates(), new Options(showStart, showEnd, showPictures), model);
	}

	@PostMapping("/aufzeichnungen/{id}/teilen")
	String shareRecording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, @RequestParam(defaultValue = "false") boolean showStart,
						  @RequestParam(defaultValue = "false") boolean showEnd, @RequestParam(defaultValue = "false") boolean showPictures, Model model) {
		return save(user, Target.recording(id), own.recording(user, id).coordinates(), new Options(showStart, showEnd, showPictures), model);
	}

	@PostMapping("/touren/{id}/teilen/beenden")
	String endTour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, Model model) {
		List<Coordinate> line = own.tour(user, id).coordinates();
		shares.delete(user.id(), Target.tour(id));
		return show(user, Target.tour(id), line, model);
	}

	@PostMapping("/aufzeichnungen/{id}/teilen/beenden")
	String endRecording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, Model model) {
		List<Coordinate> line = own.recording(user, id).coordinates();
		shares.delete(user.id(), Target.recording(id));
		return show(user, Target.recording(id), line, model);
	}

	private String save(SignedInUser user, Target target, List<Coordinate> line, Options options, Model model) {
		if (hidden.cut(user.id(), line, options).isPresent()) {
			shares.save(user.id(), target, options);
		} else {
			model.addAttribute("tooShort", true);
		}
		return show(user, target, line, model);
	}

	private String show(SignedInUser user, Target target, List<Coordinate> line, Model model) {
		addShare(shares, user, target, line, model);
		return "fragments/share :: share";
	}

	/** Everything the fragment needs, which is also part of the page of a tour or a ride. */
	static void addShare(ShareRepository shares, SignedInUser user, Target target, List<Coordinate> line, Model model) {
		Share share = shares.find(user.id(), target).orElse(null);
		model.addAttribute("target", target);
		model.addAttribute("share", share);
		model.addAttribute("hasShares", shares.existsAny(user.id()));
		model.addAttribute("options", share == null ? Options.DEFAULTS : share.options());
		model.addAttribute("endsAtStart", VisibleLine.endsAtStart(line));
	}
}
