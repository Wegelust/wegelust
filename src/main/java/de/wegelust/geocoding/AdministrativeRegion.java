package de.wegelust.geocoding;

import org.jspecify.annotations.Nullable;

/**
 * Where a place belongs to, with the German names if there are any.
 *
 * @param countryCode for example DE
 * @param state       also a canton or a French region, null for cities that are a state of their own
 * @param county      also a French department
 */
public record AdministrativeRegion(@Nullable String countryCode, @Nullable String state, @Nullable String county, @Nullable String city) {
}
