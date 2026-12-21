package com.notonotes.app;

import java.util.Locale;
import java.util.Set;

final class NoteNames {
    private NoteNames() {}

    static String key(String title) {
        return title.trim().toLowerCase(Locale.ROOT);
    }

    static String unique(String title, Set<String> used, String fallback) {
        String name = title.trim();
        if (name.isEmpty()) name = fallback;
        if (used.add(key(name))) return name;
        String base = name.replaceFirst(" [1-9][0-9]*$", "");
        for (int number = 2; ; number++) {
            String candidate = base + " " + number;
            if (used.add(key(candidate))) return candidate;
        }
    }
}
