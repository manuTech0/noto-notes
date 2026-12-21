package com.notonotes.app;

import android.content.ContentValues;
import android.content.Context;
import java.time.ZoneId;
import java.util.UUID;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

public final class NotesRepository {
    private final NotesDatabase database;
    private final Context context;
    private final String untitledTitle;

    public NotesRepository(NotesDatabase database, Context context) {
        this.database = database;
        this.context = context.getApplicationContext();
        this.untitledTitle = AppLocale.wrap(this.context).getString(R.string.untitled);
    }

    public void rebuildReminders() {
        synchronized (ReminderScheduler.class) {
            SQLiteDatabase db = database.getWritableDatabase();
            db.beginTransaction();
            try {
                db.delete("scheduler_entries", null, null);
                try (Cursor cursor = db.query("notes", null, "is_trashed=0", null, null, null, null)) {
                    while (cursor.moveToNext()) replaceReminders(db, read(cursor));
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            ReminderScheduler.schedule(context, db);
        }
    }

    public List<Note> list(String query, boolean archived, boolean trashed) {
        SQLiteDatabase db = database.getReadableDatabase();
        String filter = archived ? "is_archived=1 AND is_trashed=0" : trashed ? "is_trashed=1" : "is_archived=0 AND is_trashed=0";
        String[] args = query == null || query.trim().isEmpty() ? null : new String[]{"%" + query.trim() + "%", "%" + query.trim() + "%"};
        String where = args == null ? filter : filter + " AND (title LIKE ? OR body LIKE ? )";
        List<Note> notes = new ArrayList<>();
        try (Cursor cursor = db.query("notes", null, where, args, null, null, "updated_at DESC")) {
            while (cursor.moveToNext()) notes.add(read(cursor));
        }
        return notes;
    }

    public Note get(String id) {
        try (Cursor cursor = database.getReadableDatabase().query("notes", null, "id=?", new String[]{id}, null, null, null)) {
            return cursor.moveToFirst() ? read(cursor) : null;
        }
    }

    public List<Note> exportableNotes() {
        List<Note> notes = new ArrayList<>();
        try (Cursor cursor = database.getReadableDatabase().query("notes", null,
                "is_trashed=0", null, null, null, "created_at ASC, id ASC")) {
            while (cursor.moveToNext()) notes.add(read(cursor));
        }
        return notes;
    }

    public void importNotes(List<Note> notes) {
        synchronized (ReminderScheduler.class) {
            SQLiteDatabase db = database.getWritableDatabase();
            db.beginTransaction();
            try {
                Set<String> used = usedNames(db, null);
                for (Note note : notes) saveNote(db, note, used);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            ReminderScheduler.schedule(context, db);
        }
    }

    public String save(Note note) {
        synchronized (ReminderScheduler.class) {
            SQLiteDatabase db = database.getWritableDatabase();
            String title;
            db.beginTransaction();
            try {
                title = saveNote(db, note, usedNames(db, note.id));
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            ReminderScheduler.schedule(context, db);
            return title;
        }
    }

    private String saveNote(SQLiteDatabase db, Note note, Set<String> used) {
        String title = NoteNames.unique(note.title, used, untitledTitle);
        ContentValues record = values(note);
        record.put("title", title);
        db.replaceOrThrow("notes", null, record);
        replaceReminders(db, note);
        return title;
    }

    private Set<String> usedNames(SQLiteDatabase db, String excludeId) {
        Set<String> used = new HashSet<>();
        try (Cursor cursor = db.query("notes", new String[]{"title"}, excludeId == null ? null : "id<>?",
                excludeId == null ? null : new String[]{excludeId}, null, null, null)) {
            while (cursor.moveToNext()) used.add(NoteNames.key(cursor.getString(0)));
        }
        return used;
    }

    private void replaceReminders(SQLiteDatabase db, Note note) {
        db.delete("scheduler_entries", "note_id=?", new String[]{note.id});
        if (note.trashed) return;
        List<DateReminders.Entry> entries = DateReminders.parse(note.body);
        List<ReminderOptions.Option> options = ReminderOptions.reconcile(readOptions(db, note.id), entries);
        db.delete("reminder_options", "note_id=?", new String[]{note.id});
        for (int i = 0; i < options.size(); i++) {
            ReminderOptions.Option option = options.get(i);
            ContentValues choice = new ContentValues();
            choice.put("note_id", note.id);
            choice.put("position", i);
            choice.put("enabled", option.enabled);
            choice.put("date_value", option.date);
            choice.put("description", option.description);
            choice.put("reminder_type", option.type);
            db.insertOrThrow("reminder_options", null, choice);
        }
        long now = System.currentTimeMillis();
        for (int i = 0; i < entries.size(); i++) {
            DateReminders.Entry entry = entries.get(i);
            long at = entry.date.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            if (at <= now) continue;
            ContentValues values = new ContentValues();
            values.put("id", UUID.randomUUID().toString());
            values.put("note_id", note.id);
            values.put("expression", entry.date.toString());
            values.put("description", entry.description);
            values.put("scheduled_at", at);
            values.put("reminder_type", options.get(i).type);
            values.put("enabled", options.get(i).enabled);
            values.put("created_at", now);
            values.put("updated_at", now);
            db.insertOrThrow("scheduler_entries", null, values);
        }
    }

    private List<ReminderOptions.Option> readOptions(SQLiteDatabase db, String noteId) {
        List<ReminderOptions.Option> options = new ArrayList<>();
        try (Cursor c = db.query("reminder_options", new String[]{"date_value", "description", "reminder_type", "enabled"},
                "note_id=?", new String[]{noteId}, null, null, "position")) {
            while (c.moveToNext()) options.add(new ReminderOptions.Option(c.getString(0), c.getString(1), c.getString(2), c.getInt(3) != 0));
        }
        return options;
    }

    public List<ReminderOptions.Option> reminderOptions(String noteId) {
        Note note = get(noteId);
        if (note == null) return new ArrayList<>();
        return ReminderOptions.reconcile(readOptions(database.getReadableDatabase(), noteId), DateReminders.parse(note.body));
    }

    public void setReminderType(String noteId, int position, String type, boolean enabled) {
        if (!type.equals("alarm") && !type.equals("notification")) throw new IllegalArgumentException("Invalid reminder type");
        synchronized (ReminderScheduler.class) {
            SQLiteDatabase db = database.getWritableDatabase();
            db.beginTransaction();
            try {
            Note note = get(noteId);
            if (note == null) return;
            if (readOptions(db, noteId).isEmpty()) replaceReminders(db, note);
            ContentValues value = new ContentValues();
            value.put("enabled", enabled);
            value.put("reminder_type", type);
            db.update("reminder_options", value, "note_id=? AND position=?", new String[]{noteId, Integer.toString(position)});
            replaceReminders(db, note);
            db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            ReminderScheduler.schedule(context, db);
        }
    }

    public void moveToTrash(String id) {
        synchronized (ReminderScheduler.class) {
            ContentValues values = new ContentValues();
            values.put("is_trashed", 1);
            values.put("deleted_at", System.currentTimeMillis());
            SQLiteDatabase db = database.getWritableDatabase();
            db.update("notes", values, "id=?", new String[]{id});
            db.delete("scheduler_entries", "note_id=?", new String[]{id});
            ReminderScheduler.schedule(context, db);
        }
    }

    public void archive(String id, boolean value) {
        ContentValues values = new ContentValues();
        values.put("is_archived", value ? 1 : 0);
        database.getWritableDatabase().update("notes", values, "id=?", new String[]{id});
    }

    public void restore(String id) {
        synchronized (ReminderScheduler.class) {
            ContentValues values = new ContentValues();
            values.put("is_trashed", 0);
            values.putNull("deleted_at");
            SQLiteDatabase db = database.getWritableDatabase();
            db.update("notes", values, "id=?", new String[]{id});
            Note note = get(id);
            if (note != null) replaceReminders(db, note);
            ReminderScheduler.schedule(context, db);
        }
    }

    public void addStroke(String noteId, byte[] points) {
        ContentValues values = new ContentValues();
        values.put("note_id", noteId);
        values.put("points", points);
        database.getWritableDatabase().insertOrThrow("drawing_strokes", null, values);
    }

    public List<byte[]> strokes(String noteId) {
        List<byte[]> strokes = new ArrayList<>();
        try (Cursor cursor = database.getReadableDatabase().query("drawing_strokes", new String[]{"points"},
                "note_id=?", new String[]{noteId}, null, null, "id")) {
            while (cursor.moveToNext()) strokes.add(cursor.getBlob(0));
        }
        return strokes;
    }

    public void deletePermanently(String id) {
        synchronized (ReminderScheduler.class) {
            SQLiteDatabase db = database.getWritableDatabase();
            db.delete("scheduler_entries", "note_id=?", new String[]{id});
            db.delete("drawing_strokes", "note_id=?", new String[]{id});
            db.delete("notes", "id=?", new String[]{id});
            db.delete("reminder_options", "note_id=?", new String[]{id});
            ReminderScheduler.schedule(context, db);
        }
    }

    public void deleteAllTrashed() {
        synchronized (ReminderScheduler.class) {
            SQLiteDatabase db = database.getWritableDatabase();
            db.execSQL("DELETE FROM scheduler_entries WHERE note_id IN (SELECT id FROM notes WHERE is_trashed=1)");
            db.execSQL("DELETE FROM reminder_options WHERE note_id IN (SELECT id FROM notes WHERE is_trashed=1)");
            db.execSQL("DELETE FROM drawing_strokes WHERE note_id IN (SELECT id FROM notes WHERE is_trashed=1)");
            db.delete("notes", "is_trashed=1", null);
            ReminderScheduler.schedule(context, db);
        }
    }

    private static ContentValues values(Note note) {
        ContentValues values = new ContentValues();
        values.put("id", note.id);
        values.put("title", note.title);
        values.put("body", note.body);
        values.put("styles", note.styles);
        values.put("created_at", note.createdAt);
        values.put("updated_at", note.updatedAt);
        values.put("is_archived", note.archived ? 1 : 0);
        values.put("is_trashed", note.trashed ? 1 : 0);
        return values;
    }

    private static Note read(Cursor cursor) {
        return new Note(cursor.getString(cursor.getColumnIndexOrThrow("id")),
                cursor.getString(cursor.getColumnIndexOrThrow("title")),
                cursor.getString(cursor.getColumnIndexOrThrow("body")),
                cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
                cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")),
                cursor.getInt(cursor.getColumnIndexOrThrow("is_archived")) != 0,
                cursor.getInt(cursor.getColumnIndexOrThrow("is_trashed")) != 0,
                cursor.getString(cursor.getColumnIndexOrThrow("styles")));
    }
}
