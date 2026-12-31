package de.wegelust.web;

import de.wegelust.WegelustProperties;
import de.wegelust.routing.Bike;
import org.springframework.stereotype.Component;

import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Formats values for the templates in the same way as format.js does for the scripts. */
@Component("format")
public class Format {

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EE, dd.MM.yyyy", Locale.GERMAN);
	private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN);
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EE, dd.MM.", Locale.GERMAN);
	private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.GERMAN);
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN);

	private final ZoneId zone;

	Format(WegelustProperties properties) {
		this.zone = properties.timeZone();
	}

	public String bike(Bike bike) {
		return switch (bike) {
			case ROAD -> "Rennrad";
			case GRAVEL -> "Gravel";
			case MTB -> "MTB";
			case TOURING -> "Tour";
		};
	}

	public String kilometers(double meters) {
		return number(meters / 1000, 1) + " km";
	}

	public String meters(double meters) {
		return number(meters, 0) + " m";
	}

	/** Meters as long as they are easier to read. */
	public String length(double meters) {
		return meters < 1000 ? meters(meters) : kilometers(meters);
	}

	/** Where something is, for example "km 21". */
	public String position(double meters) {
		return "km " + number(meters / 1000, 0);
	}

	public String ascent(double meters) {
		return number(meters, 0) + " hm";
	}

	public String gradient(double gradient) {
		return gradient < 0.01 ? "unter 1 %" : number(gradient * 100, 0) + " %";
	}

	/** A value the user has entered, with a decimal only if there is one. */
	public String percent(double percent) {
		return number(percent, percent % 1 == 0 ? 0 : 1) + " %";
	}

	public String speed(double kilometersPerHour) {
		return number(kilometersPerHour, 1) + " km/h";
	}

	/** A value the user has entered, with a decimal only if there is one. */
	public String plannedSpeed(double kilometersPerHour) {
		return number(kilometersPerHour, kilometersPerHour % 1 == 0 ? 0 : 1) + " km/h";
	}

	/** How long it takes at an average speed. */
	public String duration(double meters, double kilometersPerHour) {
		return duration(Math.round(meters / kilometersPerHour * 3.6));
	}

	public String duration(Duration duration) {
		long minutes = Math.round(duration.toSeconds() / 60.0);
		return minutes < 60 ? minutes + " min" : "%d h %02d min".formatted(minutes / 60, minutes % 60);
	}

	public String duration(long seconds) {
		return duration(Duration.ofSeconds(seconds));
	}

	/** How far away a day is, e.g. "morgen", "in 4 Tagen" or "in 3 Wochen". Weeks only if they are complete. */
	public String inDays(long days) {
		if (days == 0) {
			return "heute";
		}
		if (days == 1) {
			return "morgen";
		}
		return days >= 14 && days % 7 == 0 ? "in " + days / 7 + " Wochen" : "in " + days + " Tagen";
	}

	public String date(Instant instant) {
		return DATE.format(instant.atZone(zone));
	}

	public String date(LocalDate date) {
		return DATE.format(date);
	}

	/** Without the day of the week, where there is little space. */
	public String shortDate(Instant instant) {
		return SHORT_DATE.format(instant.atZone(zone));
	}

	/** For example "seit 28.12.2026". */
	public String since(Instant instant) {
		return LocalDate.ofInstant(instant, zone).equals(LocalDate.now(zone)) ? "seit heute" : "seit " + shortDate(instant);
	}

	public String day(OffsetDateTime time) {
		return DAY.format(time.atZoneSameInstant(zone));
	}

	public String date(OffsetDateTime time) {
		return date(time.toInstant());
	}

	public String time(Instant instant) {
		return TIME.format(instant.atZone(zone));
	}

	public String dateTime(Instant instant) {
		return date(instant) + ", " + time(instant) + " Uhr";
	}

	public String count(long count) {
		return number(count, 0);
	}

	public String month(YearMonth month) {
		return MONTH.format(month);
	}

	private static String number(double value, int decimals) {
		NumberFormat format = NumberFormat.getInstance(Locale.GERMANY);
		format.setMinimumFractionDigits(decimals);
		format.setMaximumFractionDigits(decimals);
		format.setRoundingMode(RoundingMode.HALF_UP);
		return format.format(value);
	}
}
