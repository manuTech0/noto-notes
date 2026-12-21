package com.notonotes.app;

import java.util.UUID;

public final class Note {
    public final String id;
    public final String title;
    public final String body;
    final String styles;
    public final long createdAt;
    public final long updatedAt;
    public final boolean archived;
    public final boolean trashed;

    public Note(String id, String title, String body, long createdAt, long updatedAt,
                boolean archived, boolean trashed) {
        this(id, title, body, createdAt, updatedAt, archived, trashed, "");
    }

    Note(String id, String title, String body, long createdAt, long updatedAt,
         boolean archived, boolean trashed, String styles) {
        this.styles = styles;
        this.id = id;
        this.title = title;
        this.body = body;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.archived = archived;
        this.trashed = trashed;
    }

    public static Note create(String title, String body) {
        long now = System.currentTimeMillis();
        return new Note(UUID.randomUUID().toString(), title, body, now, now, false, false);
    }

    public Note saved(String nextTitle, String nextBody) {
        return saved(nextTitle, nextBody, nextBody.equals(body) ? styles : "");
    }

    Note saved(String nextTitle, String nextBody, String styles) {
        return new Note(id, nextTitle, nextBody, createdAt, System.currentTimeMillis(), archived, trashed, styles);
    }
}
