package com.notonotes.app;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/** Parses and formats the date values used by date() assignments. */
final class DateText {
    private static final DateTimeFormatter FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT);

    private DateText() { }

    static String format(LocalDateTime value) {
        return FORMAT.format(value);
    }

    /** Accepts old date-only values as well as date-time values with seconds. */
    static LocalDateTime parse(String source) {
        String text = source == null ? "" : source.trim();
        if (text.isEmpty()) return null;
        try {
            String iso = text.indexOf(' ') >= 0 ? text.replaceFirst("\\s+", "T") : text;
            return LocalDateTime.parse(iso);
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDate.parse(text).atStartOfDay();
            } catch (DateTimeParseException ignoredAgain) {
                return null;
            }
        }
    }
}
