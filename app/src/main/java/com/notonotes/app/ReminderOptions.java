package com.notonotes.app;

import java.util.ArrayList;
import java.util.List;

/** Matches options to edited date entries without losing choices on ordinary edits. */
final class ReminderOptions {
    static final class Option {
        final String date;
        final String description;
        final String type;
        final boolean enabled;
        Option(String date, String description, String type) {
            this(date, description, type, true);
        }
        Option(String date, String description, String type, boolean enabled) {
            this.enabled = enabled;
            this.date = date;
            this.description = description;
            this.type = type;
        }
    }

    static List<Option> reconcile(List<Option> previous, List<DateReminders.Entry> entries) {
        List<Option> result = new ArrayList<>();
        boolean[] used = new boolean[previous.size()];
        int[] matches = new int[entries.size()];
        java.util.Arrays.fill(matches, -1);
        for (int i = 0; i < entries.size(); i++) {
            DateReminders.Entry entry = entries.get(i);
            for (int j = 0; j < previous.size(); j++) {
                Option old = previous.get(j);
                if (!used[j] && old.date.equals(entry.date.toString()) && old.description.equals(entry.description)) {
                    matches[i] = j;
                    used[j] = true;
                    break;
                }
            }
        }
        for (int i = 0; i < entries.size(); i++) {
            if (matches[i] < 0 && previous.size() == entries.size() && !used[i]) {
                matches[i] = i;
                used[i] = true;
            }
            DateReminders.Entry entry = entries.get(i);
            String type = matches[i] < 0 ? "notification" : previous.get(matches[i]).type;
            result.add(new Option(entry.date.toString(), entry.description, type, matches[i] < 0 || previous.get(matches[i]).enabled));
        }
        return result;
    }
    private ReminderOptions() { }
}
