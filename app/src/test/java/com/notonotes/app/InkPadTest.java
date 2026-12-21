package com.notonotes.app;

import static org.junit.Assert.*;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class InkPadTest {
    @Test
    public void completedStrokesKeepTheirOwnBrushAndIgnoreInactiveOrCancelledInput() {
        Context context = RuntimeEnvironment.getApplication();
        List<byte[]> saved = new ArrayList<>();
        FrameLayout parent = new FrameLayout(context);
        InkPad pad = new InkPad(context, saved::add);
        parent.addView(pad);
        pad.layout(0, 0, 320, 480);
        assertFalse(touch(pad, MotionEvent.ACTION_DOWN));
        pad.drawing = true;
        pad.color = 0xff555555;
        pad.width = 1;
        assertTrue(touch(pad, MotionEvent.ACTION_DOWN));
        touch(pad, MotionEvent.ACTION_MOVE);
        touch(pad, MotionEvent.ACTION_UP);
        pad.color = 0xffff0000;
        pad.width = 5;
        pad.layout(0, 0, 480, 320);
        touch(pad, MotionEvent.ACTION_DOWN);
        touch(pad, MotionEvent.ACTION_UP);
        touch(pad, MotionEvent.ACTION_DOWN);
        touch(pad, MotionEvent.ACTION_CANCEL);
        assertEquals(2, saved.size());
        ByteBuffer first = ByteBuffer.wrap(saved.get(0));
        assertEquals(0xff555555, first.getInt());
        assertEquals(1f, first.getFloat(), 0);
        ByteBuffer second = ByteBuffer.wrap(saved.get(1));
        assertEquals(0xffff0000, second.getInt());
        assertEquals(5f, second.getFloat(), 0);
        InkPad reopened = new InkPad(context, bytes -> fail("Restore appended a duplicate"));
        parent.addView(reopened);
        reopened.restore(saved);
        assertTrue(parent.getMinimumHeight() >= 20);
    }

    @Test
    public void strokesSurviveReopenAndAreRemovedWithTheirNote() {
        Context context = RuntimeEnvironment.getApplication();
        Note note = Note.create("Sketch", "");
        byte[] stroke = ByteBuffer.allocate(16).putInt(0xff123456).putFloat(3).putFloat(12).putFloat(24).array();
        try (NotesDatabase db = new NotesDatabase(context)) {
            android.content.ContentValues row = new android.content.ContentValues();
            row.put("id", note.id);
            row.put("title", note.title);
            row.put("body", "");
            row.put("created_at", 0);
            row.put("updated_at", 0);
            db.getWritableDatabase().insertOrThrow("notes", null, row);
            new NotesRepository(db, context).addStroke(note.id, stroke);
        }
        try (NotesDatabase db = new NotesDatabase(context)) {
            NotesRepository repository = new NotesRepository(db, context);
            assertArrayEquals(stroke, repository.strokes(note.id).get(0));
            repository.deletePermanently(note.id);
            assertTrue(repository.strokes(note.id).isEmpty());
        }
    }

    private boolean touch(InkPad pad, int action) {
        MotionEvent event = MotionEvent.obtain(0, 1, action, 10, 20, 0);
        try {
            return pad.onTouchEvent(event);
        } finally {
            event.recycle();
        }
    }
}
