package de.wegelust.region;

import de.wegelust.region.CoveredArea.CoveredRegion;
import de.wegelust.region.RegionRepository.Outlined;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Shows for which areas there are places. */
@Component
public class RegionMap {

	/** Geofabrik only has English names. These are the regions of the first start, others keep theirs. */
	private static final Map<String, String> GERMAN_NAMES = Map.of("dach", "Deutschland, Österreich, Schweiz",
		"alsace", "Elsass", "lorraine", "Lothringen", "franche-comte", "Franche-Comté");

	static final Comparator<Object> BY_NAME = Collator.getInstance(Locale.GERMAN);

	private final RegionRepository regions;
	private @Nullable CoveredArea area;

	RegionMap(RegionRepository regions) {
		this.regions = regions;
	}

	@EventListener
	synchronized void on(RegionsChanged event) {
		area = null;
	}

	/** Merging the regions takes a moment, so it is only done after they have changed. */
	public synchronized CoveredArea area() {
		if (area == null) {
			List<CoveredRegion> covered = new ArrayList<>();
			List<Outline> outlines = new ArrayList<>();
			for (Outlined region : regions.findOutlined()) {
				Outline outline = Outline.parse(region.outline());
				outlines.add(outline);
				covered.add(new CoveredRegion(nameOf(region), outline.bounds()));
			}
			covered.sort(Comparator.comparing(CoveredRegion::name, BY_NAME));
			area = new CoveredArea(covered, CoveredArea.merge(outlines));
		}
		return area;
	}

	/** Without the larger regions it is part of. */
	static String nameOf(Outlined region) {
		return GERMAN_NAMES.getOrDefault(region.id(), region.name().substring(region.name().lastIndexOf('›') + 1).strip());
	}
}
