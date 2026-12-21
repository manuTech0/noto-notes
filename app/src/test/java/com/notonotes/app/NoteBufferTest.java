package com.notonotes.app;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class NoteBufferTest {
    private static NoteBuffer textBuffer(String source) {
        return new NoteBuffer(source, true, false, text -> "MD(" + text + ")",
                error -> " (Error: " + error.getMessage() + ")");
    }

    @Test
    public void preservesEmptyLinesThroughRoundTrip() {
        String[] samples = {"", "\n", "\n\n", "\na", "a\n", "\na\n\nb\n", " \n\t\n"};
        for (String sample : samples) {
            NoteBuffer buffer = textBuffer(sample);
            buffer.renderFrom(0);
            assertEquals(sample, buffer.source());
            assertEquals(LineText.split(sample).size(), buffer.lineCount());
        }
    }

    @Test
    public void deletesLastCharacterWithoutDroppingLine() {
        NoteBuffer buffer = textBuffer("ab\ncd");
        buffer.renderFrom(0);
        buffer.editLine(1, "c");
        buffer.renderFrom(1);
        buffer.editLine(1, "");
        buffer.renderFrom(1);
        assertEquals("ab\n", buffer.source());
        assertEquals(2, buffer.lineCount());
        assertEquals("", buffer.line(1).toString());
    }

    @Test
    public void mergesLinesWithBackspaceAndForwardDelete() {
        NoteBuffer buffer = textBuffer("a\n\nb");
        buffer.renderFrom(0);
        int index = buffer.mergeWithPrevious(1);
        assertEquals(0, index);
        assertEquals("a\nb", buffer.source());
        int next = buffer.mergeWithNext(0);
        assertEquals(0, next);
        assertEquals("ab", buffer.source());
        assertEquals(1, buffer.lineCount());
    }

    @Test
    public void insertsNewlinesIntoEmptyAndNonEmptyLines() {
        NoteBuffer empty = textBuffer("");
        empty.replaceLineWithText(0, "\n");
        empty.renderFrom(0);
        assertEquals("\n", empty.source());
        assertEquals(2, empty.lineCount());
        assertEquals(2, empty.splitLine(1, 0));
        empty.renderFrom(0);
        assertEquals("\n\n", empty.source());

        NoteBuffer text = textBuffer("hello");
        text.replaceLineWithText(0, "\nhello");
        text.renderFrom(0);
        assertEquals("\nhello", text.source());
        assertEquals("hello", text.line(1));
    }

    @Test
    public void newlineOffsetsCoverBeginningMiddleEndAndEmptyLine() {
        String line = "abc";
        String atStart = "\n" + line;
        String atMiddle = line.substring(0, 1) + "\n" + line.substring(1);
        String atEnd = line + "\n";
        assertEquals(1, LineText.lineAndColumn(atStart, 1)[0]);
        assertEquals(0, LineText.lineAndColumn(atStart, 1)[1]);
        assertEquals(1, LineText.lineAndColumn(atMiddle, 2)[0]);
        assertEquals(0, LineText.lineAndColumn(atMiddle, 2)[1]);
        assertEquals(1, LineText.lineAndColumn(atEnd, 4)[0]);
        assertEquals(0, LineText.lineAndColumn(atEnd, 4)[1]);
        assertEquals(1, LineText.lineAndColumn("\n", 1)[0]);
        assertEquals(0, LineText.lineAndColumn("\n", 1)[1]);
    }

    @Test
    public void handlesRepeatedEnterAndMultilinePaste() {
        NoteBuffer buffer = textBuffer("a");
        buffer.replaceLineWithText(0, "a\n\n");
        buffer.renderFrom(0);
        assertEquals("a\n\n", buffer.source());
        assertEquals(3, buffer.lineCount());
        buffer.renderFrom(0);
        buffer.replaceLineWithText(1, "x\ny\nz");
        buffer.renderFrom(1);
        assertEquals("a\nx\ny\nz\n", buffer.source());
    }

    @Test
    public void syncDocumentUsesMinimalLineDiff() {
        NoteBuffer buffer = textBuffer("a\nb\nc");
        buffer.renderFrom(0);
        int previousFormats = buffer.formatCount();
        NoteBuffer.Diff diff = buffer.syncDocument("a\nB\nc");
        assertNotNull(diff);
        assertEquals(1, diff.prefix);
        buffer.renderFrom(diff.prefix);
        assertEquals("a\nB\nc", buffer.source());
        assertEquals(previousFormats + 1, buffer.formatCount());

        NoteBuffer.Diff split = buffer.syncDocument("a\nB\nc\nd");
        assertNotNull(split);
        assertEquals(3, split.prefix);
        assertEquals(0, split.removed);
        assertEquals(1, split.inserted);
        buffer.renderFrom(split.prefix);
        assertEquals("a\nB\nc\nd", buffer.source());
        assertNull(buffer.syncDocument("a\nB\nc\nd"));
    }

    @Test
    public void reusesRenderedLinesWhenEvaluatedTextIsUnchanged() {
        int[] formats = {0};
        NoteBuffer buffer = new NoteBuffer("one\ntwo\nthree", true, true, text -> {
            formats[0]++;
            return text.toUpperCase();
        }, error -> " (Error: " + error.getMessage() + ")");
        buffer.renderFrom(0);
        assertEquals(3, formats[0]);
        assertEquals(3, buffer.formatCount());

        buffer.editLine(1, "two!");
        buffer.renderFrom(1);
        assertEquals(4, formats[0]);
        assertEquals(4, buffer.evaluationCount());
        assertTrue(buffer.changed(1));
        assertFalse(buffer.changed(2));
        assertEquals("ONE", buffer.preview(0).toString());
        assertEquals("TWO!", buffer.preview(1).toString());
        assertEquals("THREE", buffer.preview(2).toString());
        assertEquals("one\ntwo!\nthree", buffer.source());
    }

    @Test
    public void singleLineEditDoesNotReprocessOtherLines() {
        StringBuilder source = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            if (i > 0) source.append('\n');
            source.append("line ").append(i);
        }
        NoteBuffer buffer = new NoteBuffer(source.toString(), true, true, text -> "[" + text + "]",
                error -> " (Error: " + error.getMessage() + ")");
        buffer.renderFrom(0);
        assertEquals(100, buffer.evaluationCount());
        assertEquals(100, buffer.formatCount());

        buffer.editLine(50, "changed");
        buffer.renderFrom(50);
        assertEquals(101, buffer.evaluationCount());
        assertEquals(101, buffer.formatCount());
        assertTrue(buffer.changed(50));
        assertFalse(buffer.changed(51));
        assertFalse(buffer.changed(99));
        assertEquals("line 49\nchanged\nline 51\n", buffer.source().substring(
                buffer.source().indexOf("line 49"), buffer.source().indexOf("line 52")));
    }

    @Test
    public void mathBindingsInvalidateDependentLines() {
        NoteBuffer buffer = textBuffer("a = 2\nb = 3\nc = a * b\nSum: {{ a + b }}");
        buffer.renderFrom(0);
        assertEquals("a = 2", buffer.preview(0).toString());
        assertEquals("b = 3", buffer.preview(1).toString());
        assertEquals("c = 6", buffer.preview(2).toString());
        assertEquals("Sum: 5", buffer.preview(3).toString());

        buffer.editLine(0, "a = 4");
        buffer.renderFrom(0);
        assertEquals("c = 12", buffer.preview(2).toString());
        assertEquals("Sum: 7", buffer.preview(3).toString());
        assertEquals("a = 4\nb = 3\nc = a * b\nSum: {{ a + b }}", buffer.source());
        assertTrue(buffer.changed(2));
        assertTrue(buffer.changed(3));
    }

    @Test
    public void previewOnlySubstitutesVariableReferencesInsideBraces() {
        String source = "price = 2000\nprice\nprice: {{ price }} / price / {{ price * 2 }} price";
        NoteBuffer buffer = textBuffer(source);
        buffer.renderFrom(0);

        assertEquals("price", buffer.preview(1).toString());
        assertEquals("price: 2.000 / price / 4.000 price", buffer.preview(2).toString());
        assertEquals(source, buffer.source());
    }

    @Test
    public void showsMathErrorsInTheLinePreview() {
        NoteBuffer buffer = textBuffer("{{ 10 / 0 }}\nnext");
        buffer.renderFrom(0);
        assertEquals("{{ 10 / 0 }} (Error: Division by zero)", buffer.preview(0).toString());
        assertEquals("next", buffer.preview(1).toString());
        assertEquals("{{ 10 / 0 }}\nnext", buffer.source());
    }

    @Test
    public void isolatedEditUsesPrecedingBindingsAndKeepsLaterAssignments() {
        NoteBuffer buffer = textBuffer("a = 1\nTotal: {{ a }}\na = 9\nLater: {{ a }}");
        buffer.renderFrom(0);
        assertEquals("Total: 1", buffer.preview(1).toString());
        assertEquals("Later: 9", buffer.preview(3).toString());

        buffer.editLine(1, "Total: {{ a }}!");
        buffer.renderFrom(1);
        assertEquals("Total: 1!", buffer.preview(1).toString());
        assertEquals("Later: 9", buffer.preview(3).toString());

        buffer.editLine(0, "a = 2");
        buffer.renderFrom(0);
        assertEquals("Total: 2!", buffer.preview(1).toString());
        assertEquals("Later: 9", buffer.preview(3).toString());
    }

    @Test
    public void markdownFormatterIsUsedPerLineAndCanBeDisabled() {
        int[] calls = {0};
        NoteBuffer markdown = new NoteBuffer("**a**\n*b*", true, true, text -> {
            calls[0]++;
            return "[" + text + "]";
        }, error -> " (Error: " + error.getMessage() + ")");
        markdown.renderFrom(0);
        assertEquals(2, calls[0]);
        assertEquals("[**a**]", markdown.preview(0).toString());
        assertEquals("[*b*]", markdown.preview(1).toString());

        NoteBuffer plain = new NoteBuffer("**a**", true, false, text -> {
            throw new AssertionError("formatter must not be called when disabled");
        }, error -> " (Error: " + error.getMessage() + ")");
        plain.renderFrom(0);
        assertEquals("**a**", plain.preview(0).toString());
    }
}
