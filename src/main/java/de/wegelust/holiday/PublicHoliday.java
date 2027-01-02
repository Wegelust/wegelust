package de.wegelust.holiday;

/** Whether a day is a public holiday at a place. */
public enum PublicHoliday {

	NO,
	/** Only in some municipalities, or not for everybody, or it is not known in which region the place is. */
	POSSIBLE,
	YES
}
