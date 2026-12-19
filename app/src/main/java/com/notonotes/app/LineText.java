package com.notonotes.app;

import java.util.ArrayList;
import java.util.List;

/** Pure line splitting and offset helpers that preserve empty lines. */
final class LineText {
    private LineText() { }

    static ArrayList<String> split(String source) {
        ArrayList<String> lines = new ArrayList<>();
        String text = source == null ? "" : source;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                lines.add(text.substring(start, i));
                start = i + 1;
            }
        }
        lines.add(text.substring(start));
        return lines;
    }

    static String join(List<String> lines) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) out.append('\n');
            out.append(lines.get(i));
        }
        return out.toString();
    }

    /** Returns {line, column} for a document offset, clamped to the text. */
    static int[] lineAndColumn(String text, int offset) {
        String source = text == null ? "" : text;
        int at = Math.max(0, Math.min(offset, source.length()));
        int line = 0;
        int lineStart = 0;
        for (int i = 0; i < at; i++) {
            if (source.charAt(i) == '\n') {
                line++;
                lineStart = i + 1;
            }
        }
        return new int[]{line, at - lineStart};
    }

    static int offsetOf(List<String> lines, int line, int column) {
        if (lines.isEmpty()) return 0;
        int target = Math.max(0, Math.min(line, lines.size() - 1));
        int offset = 0;
        for (int i = 0; i < target; i++) offset += lines.get(i).length() + 1;
        return offset + Math.max(0, Math.min(column, lines.get(target).length()));
    }

    /** Maps a rendered-preview press to the closest source offset. */
    static int previewOffsetToRaw(String raw, String preview, int previewOffset) {
        String source = raw == null ? "" : raw;
        String shown = preview == null ? "" : preview;
        int at = Math.max(0, Math.min(previewOffset, shown.length()));
        int start = at;
        int end = at;
        while (start > 0 && isWord(shown.charAt(start - 1))) start--;
        while (end < shown.length() && isWord(shown.charAt(end))) end++;
        if (end > start) {
            String word = shown.substring(start, end);
            int found = source.indexOf(word);
            if (found >= 0) return Math.min(source.length(), found + (at - start));
        }
        return Math.min(source.length(), at);
    }

    private static boolean isWord(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '\'';
    }
}
