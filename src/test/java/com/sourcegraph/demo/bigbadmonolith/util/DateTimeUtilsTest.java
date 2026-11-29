package com.sourcegraph.demo.bigbadmonolith.util;

import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.joda.time.LocalDate;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;

/** Caracteriza os contratos compartilhados pelas versões legada e integrada. */
class DateTimeUtilsTest {
    private final DateTime instant = new DateTime(2024, 2, 29, 3, 4, 5, DateTimeZone.UTC);

    @Test
    void formatsLeapDayWithZeroPadding() {
        assertEquals("2024-02-29", DateTimeUtils.formatDateLegacy(new LocalDate(2024, 2, 29)));
        assertEquals("2024-01-02", DateTimeUtils.formatDateLegacy(new LocalDate(2024, 1, 2)));
    }

    @Test
    void nullDateProducesEmptyText() {
        assertEquals("", DateTimeUtils.formatDateLegacy(null));
    }

    @Test
    void verboseFormatPreservesMinutesAndOmitsSeconds() {
        assertEquals("2024-02-29 03:04", DateTimeUtils.formatDateTimeVerbose(instant));
    }

    @Test
    void verboseFormatRejectsNull() {
        // O subtipo mudou no PR de utilitários; RuntimeException é o contrato comum.
        assertThrows(RuntimeException.class, () -> DateTimeUtils.formatDateTimeVerbose(null));
    }

    @Test
    void javaDatePreservesInstant() {
        assertEquals(instant.getMillis(), DateTimeUtils.convertToJavaUtilDate(instant).getTime());
    }

    @Test
    void javaDateRejectsNull() {
        assertThrows(NullPointerException.class, () -> DateTimeUtils.convertToJavaUtilDate(null));
    }

    @Test
    void timestampPreservesInstant() {
        assertEquals(instant.getMillis(), DateTimeUtils.convertToTimestamp(instant).getTime());
    }

    @Test
    void timestampRejectsNull() {
        assertThrows(NullPointerException.class, () -> DateTimeUtils.convertToTimestamp(null));
    }

    @Test
    void sqlDatePreservesCalendarDateInDefaultZone() {
        LocalDate date = new LocalDate(2024, 2, 29);
        assertEquals("2024-02-29", DateTimeUtils.convertToSqlDate(date).toString());
    }

    @Test
    void sqlDateRejectsNull() {
        assertThrows(NullPointerException.class, () -> DateTimeUtils.convertToSqlDate(null));
    }

    @Test
    void distinguishesEveryWeekdayFromWeekend() {
        LocalDate monday = new LocalDate(2024, 2, 5);
        for (int day = 0; day < 7; day++) {
            assertEquals(day < 5, DateTimeUtils.isWorkingDay(monday.plusDays(day)), "dia " + day);
        }
    }

    @Test
    void workingDayRejectsNull() {
        assertThrows(NullPointerException.class, () -> DateTimeUtils.isWorkingDay(null));
    }

    @Test
    void displayFormatUsesMonthDayYearWhenZonesMatch() {
        TimeZone previousJavaZone = TimeZone.getDefault();
        DateTimeZone previousJodaZone = DateTimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            DateTimeZone.setDefault(DateTimeZone.UTC);
            assertEquals("02/29/2024", DateTimeUtils.formatForDisplay(instant));
        } finally {
            TimeZone.setDefault(previousJavaZone);
            DateTimeZone.setDefault(previousJodaZone);
        }
    }

    @Test
    void displayFormatRejectsNull() {
        assertThrows(NullPointerException.class, () -> DateTimeUtils.formatForDisplay(null));
    }

    @Test
    void currentDateReturnsTodayAndLogsTheReturnedValue() {
        PrintStream previousOutput = System.out;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        LocalDate before = LocalDate.now();
        LocalDate actual;
        try (PrintStream capture = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            System.setOut(capture);
            actual = DateTimeUtils.getCurrentDateAndLog();
        } finally {
            System.setOut(previousOutput);
        }
        LocalDate after = LocalDate.now();
        assertTrue(actual.equals(before) || actual.equals(after));
        assertEquals("Current date requested: " + actual + System.lineSeparator(),
                output.toString(StandardCharsets.UTF_8));
    }
}
