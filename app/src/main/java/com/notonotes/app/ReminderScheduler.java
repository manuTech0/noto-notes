package com.notonotes.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Build;

/** Maintains one system alarm for the earliest pending reminder. Call off the main thread. */
final class ReminderScheduler {
    static final String CHANNEL = "date_reminders";
    static final String ALARM_CHANNEL = "date_alarms";

    static void ensureChannels(Context context) {
        Context localized = AppLocale.wrap(context);
        NotificationManager manager = (NotificationManager) localized.getSystemService(Context.NOTIFICATION_SERVICE);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                localized.getString(R.string.channel_notifications), NotificationManager.IMPORTANCE_DEFAULT));
        NotificationChannel alarm = new NotificationChannel(ALARM_CHANNEL,
                localized.getString(R.string.channel_alarms), NotificationManager.IMPORTANCE_HIGH);
        alarm.setSound(android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI,
                new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        manager.createNotificationChannel(alarm);
    }

    static void schedule(Context context, SQLiteDatabase db) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pending = PendingIntent.getBroadcast(context, 0,
                new Intent(context, ReminderReceiver.class).setAction(ReminderReceiver.ALARM),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        alarms.cancel(pending);
        try (Cursor c = db.rawQuery("SELECT MIN(scheduled_at) FROM scheduler_entries WHERE enabled=1 AND triggered=0", null)) {
            if (c.moveToFirst() && !c.isNull(0)) {
                long trigger = Math.max(System.currentTimeMillis(), c.getLong(0));
                try {
                    if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
                        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending);
                    } else {
                        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending);
                    }
                } catch (SecurityException revoked) {
                    // Permission can be revoked between the check and scheduling.
                    alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending);
                }
            }
        }
    }

    static void deliver(Context context, SQLiteDatabase db) {
        ensureChannels(context);
        Context localized = AppLocale.wrap(context);
        NotificationManager manager = (NotificationManager) localized.getSystemService(Context.NOTIFICATION_SERVICE);
        long now = System.currentTimeMillis();
        try (Cursor c = db.rawQuery("SELECT s.id, s.description, n.title, s.reminder_type FROM scheduler_entries s JOIN notes n ON n.id=s.note_id WHERE s.enabled=1 AND s.triggered=0 AND s.scheduled_at<=? AND n.is_trashed=0", new String[]{Long.toString(now)})) {
            while (c.moveToNext()) {
                String id = c.getString(0);
                String description = c.getString(1);
                Intent open = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                PendingIntent content = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                Notification notification = new Notification.Builder(localized, "alarm".equals(c.getString(3)) ? ALARM_CHANNEL : CHANNEL)
                        .setSmallIcon(R.drawable.ic_calendar_month)
                        .setContentTitle(c.getString(2).isEmpty() ? localized.getString(R.string.reminder) : c.getString(2))
                        .setContentText(description).setStyle(new Notification.BigTextStyle().bigText(description))
                        .setAutoCancel(true).setContentIntent(content).build();
                if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    manager.notify(id, 0, notification);
                }
                db.execSQL("UPDATE scheduler_entries SET triggered=1 WHERE id=?", new Object[]{id});
            }
        }
        schedule(context, db);
    }

    private ReminderScheduler() { }
}
