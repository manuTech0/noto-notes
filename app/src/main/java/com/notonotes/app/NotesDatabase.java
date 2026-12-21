package com.notonotes.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

public final class NotesDatabase extends SQLiteOpenHelper {
    private static final String NAME = "noto_notes.sqlite";
    private static final int VERSION = 8;
    private final Context context;

    public NotesDatabase(Context context) {
        super(context, NAME, null, VERSION);
        this.context = context.getApplicationContext();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE notes (id TEXT PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL, styles TEXT NOT NULL DEFAULT '', " +
                "created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, is_archived INTEGER NOT NULL DEFAULT 0, " +
                "is_trashed INTEGER NOT NULL DEFAULT 0, deleted_at INTEGER)");
        db.execSQL("CREATE INDEX notes_updated_idx ON notes(updated_at DESC)");
        db.execSQL("CREATE TABLE scheduler_entries (id TEXT PRIMARY KEY, note_id TEXT NOT NULL, expression TEXT NOT NULL, " +
                "description TEXT NOT NULL, scheduled_at INTEGER NOT NULL, reminder_type TEXT NOT NULL, " +
                "enabled INTEGER NOT NULL DEFAULT 1, triggered INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)");
        createReminderOptions(db);
        createDrawingTable(db);
    }

    private static void createDrawingTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE drawing_strokes (id INTEGER PRIMARY KEY, note_id TEXT NOT NULL, points BLOB NOT NULL)");
        db.execSQL("CREATE INDEX drawing_note_idx ON drawing_strokes(note_id, id)");
    }

    private static void createReminderOptions(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE reminder_options (note_id TEXT NOT NULL, position INTEGER NOT NULL, date_value TEXT NOT NULL, description TEXT NOT NULL, reminder_type TEXT NOT NULL, enabled INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(note_id, position))");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE notes ADD COLUMN is_archived INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE notes ADD COLUMN is_trashed INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE notes ADD COLUMN deleted_at INTEGER");
        }
        if (oldVersion < 3) {
            db.execSQL("CREATE TABLE IF NOT EXISTS scheduler_entries (id TEXT PRIMARY KEY, note_id TEXT NOT NULL, expression TEXT NOT NULL, description TEXT NOT NULL, scheduled_at INTEGER NOT NULL, reminder_type TEXT NOT NULL, enabled INTEGER NOT NULL DEFAULT 1, triggered INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)");
        }
        if (oldVersion < 4) createReminderOptions(db);
        else if (oldVersion < 5) db.execSQL("ALTER TABLE reminder_options ADD COLUMN enabled INTEGER NOT NULL DEFAULT 1");
        if (oldVersion < 6) deduplicateTitles(db);
        if (oldVersion < 7) createDrawingTable(db);
        if (oldVersion < 8) db.execSQL("ALTER TABLE notes ADD COLUMN styles TEXT NOT NULL DEFAULT ''");
    }

    private void deduplicateTitles(SQLiteDatabase db) {
        String untitled = AppLocale.wrap(context).getString(R.string.untitled);
        List<String> ids = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        Set<String> reserved = new HashSet<>();
        try (Cursor rows = db.query("notes", new String[]{"id", "title"}, null, null,
                null, null, "created_at ASC, id ASC")) {
            while (rows.moveToNext()) {
                ids.add(rows.getString(0));
                titles.add(rows.getString(1));
                reserved.add(NoteNames.key(rows.getString(1)));
            }
        }
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < titles.size(); i++) {
            String title = titles.get(i);
            if (!title.trim().isEmpty() && seen.add(NoteNames.key(title))) continue;
            ContentValues update = new ContentValues();
            update.put("title", NoteNames.unique(title, reserved, untitled));
            db.update("notes", update, "id=?", new String[]{ids.get(i)});
        }
    }
}
