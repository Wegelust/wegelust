package de.wegelust.poi;

public enum PoiType {
	SUPERMARKET(Category.SUPPLY),
	/** Small and often open for long. In Japan the most common way to get something to eat. */
	CONVENIENCE(Category.SUPPLY),
	BAKERY(Category.SUPPLY), CAFE(Category.SUPPLY), ICE_CREAM(Category.SUPPLY), FUEL(Category.SUPPLY), CEMETERY(Category.SUPPLY),
	/** In the mountains, with something to eat. */
	HUT(Category.SUPPLY),
	DRINKING_WATER(Category.SUPPLY),
	HOTEL(Category.LODGING), GUEST_HOUSE(Category.LODGING), HOSTEL(Category.LODGING), CAMP_SITE(Category.LODGING),
	/** From an imported file that does not tell what it is. */
	OTHER(Category.OTHER);

	private final Category category;

	PoiType(Category category) {
		this.category = category;
	}

	public Category category() {
		return category;
	}

	/** Types that are searched together, so that another selection of them can be answered from the cache. */
	public enum Category {
		SUPPLY, LODGING,
		/** Can not be searched. */
		OTHER
	}
}
