package com.notonotes.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class ReminderReceiver extends BroadcastReceiver {
    static final String ALARM = "com.notonotes.app.REMINDER";

    @Override public void onReceive(Context context, Intent intent) {
        PendingResult result = goAsync();
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try (NotesDatabase database = new NotesDatabase(app)) {
                synchronized (ReminderScheduler.class) {
                    if (ALARM.equals(intent.getAction())) ReminderScheduler.deliver(app, database.getWritableDatabase());
                    else if (Intent.ACTION_TIMEZONE_CHANGED.equals(intent.getAction())) new NotesRepository(database, app).rebuildReminders();
                    else ReminderScheduler.schedule(app, database.getReadableDatabase());
                }
            } finally {
                result.finish();
            }
        }, "date-reminders").start();
    }
}
