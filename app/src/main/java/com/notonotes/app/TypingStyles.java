package com.notonotes.app;

import java.util.ArrayList;
import java.util.List;

/** Sorted, non-overlapping runs in UTF-16 editor offsets. Zero selects the normal style. */
final class TypingStyles {
    record Run(int start, int end, int size, int color) {}
    List<Run> runs = new ArrayList<>();

    TypingStyles(String encoded) {
        if (encoded.isEmpty()) return;
        for (String item : encoded.split(";")) {
            String[] fields = item.split(",");
            append(Integer.parseInt(fields[0]), Integer.parseInt(fields[1]),
                    Integer.parseInt(fields[2]), Integer.parseInt(fields[3]));
        }
    }

    String encode() {
        StringBuilder encoded = new StringBuilder();
        for (Run run : runs) encoded.append(run.start).append(',').append(run.end).append(',')
                .append(run.size).append(',').append(run.color).append(';');
        return encoded.toString();
    }

    private void append(int start, int end, int size, int color) {
        if (start >= end || (size == 0 && color == 0)) return;
        if (!runs.isEmpty()) {
            Run previous = runs.get(runs.size() - 1);
            if (previous.end == start && previous.size == size && previous.color == color) {
                runs.set(runs.size() - 1, new Run(previous.start, end, size, color));
                return;
            }
        }
        runs.add(new Run(start, end, size, color));
    }

    void copySlice(List<Run> original, int start, int end, int shift) {
        for (Run run : original) {
            if (run.start >= end) break;
            append(Math.max(start, run.start) + shift, Math.min(end, run.end) + shift, run.size, run.color);
        }
    }

    void replace(int at, int removed, int added, int size, int color) {
        if (runs.isEmpty() && size == 0 && color == 0) return;
        List<Run> original = runs;
        runs = new ArrayList<>();
        copySlice(original, 0, at, 0);
        append(at, at + added, size, color);
        copySlice(original, at + removed, Integer.MAX_VALUE, added - removed);
    }
}
