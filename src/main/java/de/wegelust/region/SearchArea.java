package de.wegelust.region;

import java.util.List;

/**
 * Where addresses and places can be found by their name.
 *
 * @param known   whether the data tells for which regions it is. Older data does not
 * @param names   of the regions for which it has been built, empty if that is not known
 * @param missing names of the regions of Wegelust in which the search does not find everything
 */
public record SearchArea(boolean known, List<String> names, List<String> missing) {
}
