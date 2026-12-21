package com.notonotes.app;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class LineTextTest {
    @Test
    public void preservesEmptyLeadingAndTrailingLines() {
        assertEquals(Arrays.asList(""), LineText.split(""));
        assertEquals(Arrays.asList("", "a", "", "b", ""), LineText.split("\na\n\nb\n"));
        assertEquals("", LineText.join(LineText.split("")));
        assertEquals("\na\n\nb\n", LineText.join(LineText.split("\na\n\nb\n")));
    }

    @Test
    public void mapsOffsetsAcrossLines() {
        String source = "alpha\n\nbeta\ngamma";
        assertArrayEquals(new int[]{0, 0}, LineText.lineAndColumn(source, 0));
        assertArrayEquals(new int[]{1, 0}, LineText.lineAndColumn(source, 6));
        assertArrayEquals(new int[]{2, 2}, LineText.lineAndColumn(source, 9));
        assertArrayEquals(new int[]{3, 5}, LineText.lineAndColumn(source, source.length()));
        assertEquals(9, LineText.offsetOf(LineText.split(source), 2, 2));
        assertEquals(6, LineText.offsetOf(LineText.split(source), 1, 0));
    }

    @Test
    public void mapsPreviewPressToSourceWords() {
        assertEquals(3, LineText.previewOffsetToRaw("**bold** text", "bold text", 1));
        assertEquals(9, LineText.previewOffsetToRaw("**bold** text", "bold text", 5));
        assertEquals(0, LineText.previewOffsetToRaw("line", "", 0));
    }

    @Test
    public void clipboardOpsKeepMultilineSelectionContent() {
        String source = "alpha\nbeta\ngamma";
        int start = LineText.offsetOf(LineText.split(source), 0, 2);
        int end = LineText.offsetOf(LineText.split(source), 2, 3);
        String selected = source.substring(start, end);
        assertEquals("pha\nbeta\ngam", selected);

        String pasted = source.substring(0, start) + "[" + selected + "]" + source.substring(end);
        NoteBuffer buffer = new NoteBuffer(pasted, true, false, text -> text,
                error -> " (Error: " + error.getMessage() + ")");
        assertEquals(pasted, buffer.source());
        assertTrue(buffer.source().contains("[" + selected + "]"));

        String deleted = source.substring(0, start) + source.substring(end);
        NoteBuffer cut = new NoteBuffer(deleted, true, false, text -> text,
                error -> " (Error: " + error.getMessage() + ")");
        assertEquals("alma", cut.source());
        assertFalse(cut.source().contains(selected));
    }
}
