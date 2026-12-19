package com.notonotes.app;

import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public final class DateTextTest {
    @Test
    public void formatsDateAndTimeWithSeconds() {
        assertEquals("2026-12-18 14:05:09",
                DateText.format(LocalDateTime.of(2026, 12, 18, 14, 5, 9)));
    }

    @Test
    public void parsesNewDateTimeAndOldDateOnlyValues() {
        assertEquals(LocalDateTime.of(2026, 12, 18, 14, 5, 9),
                DateText.parse("2026-12-18 14:05:09"));
        assertEquals(LocalDateTime.of(2026, 12, 18, 0, 0, 0),
                DateText.parse("2026-12-18"));
        assertEquals(LocalDate.of(2026, 12, 18).atStartOfDay(),
                DateText.parse("2026-12-18"));
    }

    @Test
    public void returnsNullForEmptyOrInvalidValues() {
        assertNull(DateText.parse(""));
        assertNull(DateText.parse("not a date"));
    }
}
