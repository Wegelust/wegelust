package de.wegelust.advice;

import org.jspecify.annotations.Nullable;

import java.time.LocalDate;

/**
 * On which days a ride can begin.
 *
 * @param first today
 * @param last  the last one with a forecast until its end, null without weather, because then nothing depends on it
 */
public record DepartureDays(LocalDate first, @Nullable LocalDate last) {
}
