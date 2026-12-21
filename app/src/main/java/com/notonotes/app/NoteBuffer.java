package com.notonotes.app;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Authoritative line model plus an incremental per-line render cache.
 * Only lines invalidated by an edit are evaluated/formatted again.
 */
final class NoteBuffer {
    interface Formatter {
        CharSequence format(String text);
    }

    interface ErrorFormatter {
        String format(IllegalArgumentException error);
    }

    static final class Diff {
        final int prefix;
        final int removed;
        final int inserted;

        Diff(int prefix, int removed, int inserted) {
            this.prefix = prefix;
            this.removed = removed;
            this.inserted = inserted;
        }
    }

    private static final class RenderedLine {
        String evaluated;
        CharSequence preview;
        boolean markdownApplied;
        boolean changed;
        Runnable undo;
    }

    private static final Pattern EMBEDDED_IMAGE =
            Pattern.compile("!\\[([^\\]]*)\\](?:\\([^)]*\\)|\\[[^]]*\\])?");

    private final ArrayList<String> lines = new ArrayList<>();
    private final ArrayList<RenderedLine> rendered = new ArrayList<>();
    private final TemplateEngine engine = new TemplateEngine();
    private final Map<String, Object> bindings = new HashMap<>();
    private final boolean mathEnabled;
    private final boolean markdownEnabled;
    private final Formatter formatter;
    private final ErrorFormatter errorFormatter;
    private int isolatedIndex = -1;
    private int evaluationCount;
    private int formatCount;

    NoteBuffer(String source, boolean mathEnabled, boolean markdownEnabled,
               Formatter formatter, ErrorFormatter errorFormatter) {
        this.mathEnabled = mathEnabled;
        this.markdownEnabled = markdownEnabled;
        this.formatter = formatter;
        this.errorFormatter = errorFormatter;
        lines.addAll(LineText.split(source));
        for (int i = 0; i < lines.size(); i++) rendered.add(new RenderedLine());
    }

    int lineCount() { return lines.size(); }

    String line(int index) { return lines.get(index); }

    String source() { return LineText.join(lines); }

    int evaluationCount() { return evaluationCount; }

    int formatCount() { return formatCount; }

    CharSequence preview(int index) { return rendered.get(index).preview; }

    boolean changed(int index) { return rendered.get(index).changed; }

    private void invalidateFrom(int first) {
        isolatedIndex = -1;
        int start = Math.max(0, first);
        for (int i = rendered.size() - 1; i >= start; i--) {
            RenderedLine line = rendered.get(i);
            if (line.undo != null) {
                line.undo.run();
                line.undo = null;
            }
        }
    }

    void renderFrom(int first) {
        int start = Math.max(0, Math.min(first, lines.size()));
        if (isolatedIndex == start) {
            int index = isolatedIndex;
            isolatedIndex = -1;
            Map<String, Object> savedBindings = new HashMap<>(bindings);
            for (int i = rendered.size() - 1; i > index; i--) {
                RenderedLine line = rendered.get(i);
                if (line.undo != null) line.undo.run();
            }
            RenderedLine cached = rendered.get(index);
            cached.undo = null;
            String evaluated = evaluateSource(lines.get(index), engine, bindings, mathEnabled, errorFormatter);
            applyEvaluated(cached, evaluated);
            for (int i = index + 1; i < rendered.size(); i++) rendered.get(i).changed = false;
            bindings.clear();
            bindings.putAll(savedBindings);
            return;
        }
        invalidateFrom(start);
        for (int i = start; i < lines.size(); i++) {
            RenderedLine cached = rendered.get(i);
            String source = lines.get(i);
            String name = TemplateEngine.assignmentName(source);
            boolean existed = name != null && bindings.containsKey(name);
            Object previous = name != null ? bindings.get(name) : null;
            if (name != null) {
                cached.undo = () -> {
                    if (existed) bindings.put(name, previous);
                    else bindings.remove(name);
                };
            }
            String evaluated = evaluateSource(source, engine, bindings, mathEnabled, errorFormatter);
            applyEvaluated(cached, evaluated);
        }
    }

    static List<CharSequence> previewExcerpt(String source, boolean mathEnabled,
                                              Formatter formatter, ErrorFormatter errorFormatter) {
        List<CharSequence> excerpt = new ArrayList<>(3);
        TemplateEngine engine = new TemplateEngine();
        Map<String, Object> bindings = new HashMap<>();
        int start = 0;
        while (start < source.length() && excerpt.size() < 3) {
            int end = source.indexOf('\n', start);
            if (end < 0) end = source.length();
            String line = source.substring(start, end);
            start = end + 1;
            if (line.trim().isEmpty()) continue;
            String evaluated = evaluateSource(line, engine, bindings, mathEnabled, errorFormatter);
            CharSequence preview = formatter.format(evaluated);
            if (preview != null && preview.length() > 0) excerpt.add(preview);
        }
        return excerpt;
    }

    private static String evaluateSource(String source, TemplateEngine engine,
                                         Map<String, Object> bindings, boolean mathEnabled,
                                         ErrorFormatter errorFormatter) {
        String evaluated = source;
        if (mathEnabled) {
            try {
                evaluated = engine.evaluateLine(source, bindings);
            } catch (IllegalArgumentException error) {
                evaluated = source + errorFormatter.format(error);
            }
        }
        return EMBEDDED_IMAGE.matcher(evaluated).replaceAll("$1");
    }

    private boolean applyEvaluated(RenderedLine cached, String evaluated) {
        evaluationCount++;
        boolean needsFormat = cached.preview == null
                || !evaluated.equals(cached.evaluated)
                || cached.markdownApplied != markdownEnabled;
        cached.evaluated = evaluated;
        if (needsFormat) {
            CharSequence preview = markdownEnabled ? formatter.format(evaluated) : evaluated;
            cached.preview = preview == null ? "" : preview;
            cached.markdownApplied = markdownEnabled;
            formatCount++;
            cached.changed = true;
        } else {
            cached.changed = false;
        }
        return needsFormat;
    }

    void editLine(int index, String text) {
        if (text.indexOf('\n') >= 0) throw new IllegalArgumentException("Use replaceLineWithText");
        String previous = lines.get(index);
        boolean mutatesBindings = TemplateEngine.assignmentName(previous) != null
                || TemplateEngine.assignmentName(text) != null;
        if (mutatesBindings) invalidateFrom(index);
        else isolatedIndex = index;
        lines.set(index, text);
    }

    int replaceLineWithText(int index, String text) {
        List<String> parts = LineText.split(text);
        invalidateFrom(index);
        if (parts.size() == 1) {
            lines.set(index, parts.get(0));
        } else {
            lines.remove(index);
            lines.addAll(index, parts);
            for (int i = 1; i < parts.size(); i++) rendered.add(index + i, new RenderedLine());
        }
        return index + parts.size() - 1;
    }

    int splitLine(int index, int offset) {
        String source = lines.get(index);
        int at = Math.max(0, Math.min(offset, source.length()));
        invalidateFrom(index);
        lines.set(index, source.substring(0, at));
        lines.add(index + 1, source.substring(at));
        rendered.add(index + 1, new RenderedLine());
        return index + 1;
    }

    int mergeWithPrevious(int index) {
        if (index <= 0) throw new IllegalArgumentException("No previous line");
        invalidateFrom(index - 1);
        lines.set(index - 1, lines.get(index - 1) + lines.get(index));
        lines.remove(index);
        rendered.remove(index);
        return index - 1;
    }

    int mergeWithNext(int index) {
        if (index >= lines.size() - 1) throw new IllegalArgumentException("No next line");
        invalidateFrom(index);
        lines.set(index, lines.get(index) + lines.get(index + 1));
        lines.remove(index + 1);
        rendered.remove(index + 1);
        return index;
    }

    int moveLine(int from, int to) {
        if (from == to) return from;
        int first = Math.min(from, to);
        invalidateFrom(first);
        String source = lines.remove(from);
        RenderedLine cached = rendered.remove(from);
        cached.undo = null;
        lines.add(to, source);
        rendered.add(to, cached);
        return first;
    }

    /** Applies a full-buffer change using a minimal line diff. */
    Diff syncDocument(String source) {
        ArrayList<String> next = LineText.split(source);
        int oldCount = lines.size();
        int newCount = next.size();
        if (oldCount == newCount && lines.equals(next)) return null;
        int prefix = 0;
        while (prefix < oldCount && prefix < newCount && lines.get(prefix).equals(next.get(prefix))) {
            prefix++;
        }
        int suffix = 0;
        while (suffix < oldCount - prefix && suffix < newCount - prefix
                && lines.get(oldCount - 1 - suffix).equals(next.get(newCount - 1 - suffix))) {
            suffix++;
        }
        int oldEnd = oldCount - suffix;
        int newEnd = newCount - suffix;
        int removed = oldEnd - prefix;
        int inserted = newEnd - prefix;
        invalidateFrom(prefix);
        for (int i = oldEnd - 1; i >= prefix; i--) {
            lines.remove(i);
            rendered.remove(i);
        }
        for (int i = prefix; i < newEnd; i++) {
            lines.add(i, next.get(i));
            rendered.add(i, new RenderedLine());
        }
        return new Diff(prefix, removed, inserted);
    }
}
