/** A value from the styles. These colors are apart from the map, so that others can use them without loading it. */
export const token = (name) => getComputedStyle(document.documentElement).getPropertyValue(name).trim();
export const ROUTE_COLOR = token("--color-route");
export const TOUR_COLORS = [0, 1, 2, 3].map((index) => token(`--color-tour-${index}`));
/** One for each round trip the server suggests at most. */
export const SUGGESTION_COLORS = [1, 2, 3, 4, 5, 6].map((index) => token(`--color-suggestion-${index}`));
/** Readable on each of them. */
export const SUGGESTION_TEXT_COLORS = ["#ffffff", "#10281c", "#ffffff", "#10281c", "#ffffff", "#10281c"];
/** Of the lines that are drawn while round trips are calculated. */
export const SEARCH_COLORS = [1, 2, 3, 4, 5].map((index) => token(`--color-search-${index}`));
/** For S0 to S3 of trails for mountain bikes, the last one is for all that are harder. */
export const TRAIL_COLORS = [0, 1, 2, 3, 4].map((level) => token(`--color-trail-s${level}`));
export const SLOPE_COLORS = [1, 2, 3].map((level) => token(`--color-slope-${level}`));
/** Without it, the color between flat and the first level would look like the second one. */
export const SLOPE_START = token("--color-slope-start");
