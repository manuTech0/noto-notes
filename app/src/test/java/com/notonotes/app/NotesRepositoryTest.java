package com.notonotes.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class NotesRepositoryTest {
    @Test public void restoreMovesNoteOutOfTrash() {
        Context context = RuntimeEnvironment.getApplication();
        Note note = Note.create("Restore me", "body");
        try (NotesDatabase db = new NotesDatabase(context)) {
            NotesRepository repository = new NotesRepository(db, context);
            repository.save(note);
            repository.moveToTrash(note.id);
            assertTrue(repository.get(note.id).trashed);

            repository.restore(note.id);

            assertFalse(repository.get(note.id).trashed);
            assertTrue(repository.list("", false, true).stream()
                    .noneMatch(item -> item.id.equals(note.id)));
            assertTrue(repository.list("", false, false).stream()
                    .anyMatch(item -> item.id.equals(note.id)));
        }
    }
}
