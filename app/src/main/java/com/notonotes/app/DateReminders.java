package com.notonotes.app;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extracts explicit date assignments; date() expressions alone are not reminders. */
final class DateReminders {
    private static final Pattern ASSIGNMENT = Pattern.compile("^\\s*date\\(([^)]*)\\)\\s*=\\s*([\"'])(.*?)\\2\\s*$");

    static final class Entry {
        final LocalDateTime date;
        final String description;
        Entry(LocalDateTime date, String description) {
            this.date = date;
            this.description = description;
        }
    }

    static List<Entry> parse(String body) {
        List<Entry> entries = new ArrayList<>();
        for (String line : body.split("\\n", -1)) {
            Matcher match = ASSIGNMENT.matcher(line);
            if (!match.matches()) continue;
            LocalDateTime date = DateText.parse(match.group(1));
            if (date != null) entries.add(new Entry(date, match.group(3)));
        }
        return entries;
    }

    private DateReminders() { }
}
