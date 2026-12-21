package com.notonotes.app;

import org.junit.Test;
import java.io.File;
import java.io.FileOutputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class NotesZipTest {
    @Test public void roundTripsMarkdownWithUniqueSafeFolders() throws Exception {
        File archive = File.createTempFile("notes-test-", ".zip");
        try {
            NotesZip.write(new FileOutputStream(archive), List.of(
                    Note.create("Rapat/Tim", "# Rapat\n\n**Café**\n"),
                    Note.create("rapat_tim", "date(2030-01-01) = 'Uji'")), "Untitled");
            try (ZipFile zip = new ZipFile(archive)) {
                assertNotNull(zip.getEntry("Rapat_Tim/notes.md"));
                assertNotNull(zip.getEntry("rapat_tim 2/notes.md"));
            }
            List<Note> notes = NotesZip.read(archive);
            assertEquals("# Rapat\n\n**Café**\n", notes.get(0).body);
            assertEquals("rapat_tim 2", notes.get(1).title);
            assertEquals("date(2030-01-01) = 'Uji'", notes.get(1).body);
        } finally {
            archive.delete();
        }
    }

    @Test public void incrementsNamesRegardlessOfCase() {
        Set<String> used = new HashSet<>(Set.of("rapat", "rapat 2"));
        assertEquals("Rapat 3", NoteNames.unique("Rapat", used, "Untitled"));
        assertEquals("Rapat 4", NoteNames.unique("Rapat 2", used, "Untitled"));
        assertEquals("Untitled", NoteNames.unique("", used, "Untitled"));
    }
}
