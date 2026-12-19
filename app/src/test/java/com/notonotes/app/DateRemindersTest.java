package com.notonotes.app;

import org.junit.Test;
import java.time.LocalDateTime;
import java.util.List;
import static org.junit.Assert.*;

public class DateRemindersTest {
    @Test public void extractsOnlyValidExplicitAssignments() {
        List<DateReminders.Entry> entries = DateReminders.parse("date(2030-01-02 14:30:45) = \"Meeting\"\ndate() = \"Empty\"\ndate(bad) = 'Invalid'\ndate(2031-02-03) = 'Birthday'\n{{ date() }}");
        assertEquals(2, entries.size());
        assertEquals(LocalDateTime.of(2030, 1, 2, 14, 30, 45), entries.get(0).date);
        assertEquals("Meeting", entries.get(0).description);
        assertEquals(LocalDateTime.of(2031, 2, 3, 0, 0), entries.get(1).date);
    }
}
