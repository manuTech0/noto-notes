package com.notonotes.app;

import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.assertEquals;

public class ReminderOptionsTest {
    @Test public void keepsChoicesWhenDatesAreEditedOrReordered() {
        List<DateReminders.Entry> before = DateReminders.parse("date(2030-01-01) = 'One'\ndate(2030-01-02) = 'Two'");
        List<ReminderOptions.Option> old = Arrays.asList(
                new ReminderOptions.Option(before.get(0).date.toString(), "One", "alarm"),
                new ReminderOptions.Option(before.get(1).date.toString(), "Two", "notification"));
        List<ReminderOptions.Option> reordered = ReminderOptions.reconcile(old, DateReminders.parse("date(2030-01-02) = 'Two'\ndate(2030-01-01) = 'One'"));
        assertEquals("notification", reordered.get(0).type);
        assertEquals("alarm", reordered.get(1).type);
        List<ReminderOptions.Option> edited = ReminderOptions.reconcile(old, DateReminders.parse("date(2030-01-03) = 'One'\ndate(2030-01-02) = 'Two'"));
        assertEquals("alarm", edited.get(0).type);
    }
}
