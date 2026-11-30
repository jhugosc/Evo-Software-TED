package com.sourcegraph.demo.bigbadmonolith.util;

import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.junit.jupiter.api.Test;
import java.util.TimeZone;
import static org.junit.jupiter.api.Assertions.*;

/** Contratos da versão corrigida; separados da caracterização comum executada no legado. */
class DateTimeUtilsRegressionTest {
    @Test
    void displayFormatUsesApplicationZoneInsteadOfInputZone() {
        inDefaultZone(DateTimeZone.forID("America/Sao_Paulo"), () -> {
            DateTime otherZone = new DateTime(2026, 11, 29, 0, 30, DateTimeZone.forOffsetHours(14));
            assertEquals("11/28/2026", DateTimeUtils.formatForDisplay(otherZone));
        });
    }

    @Test
    void displayFormatPreservesTheNextDayWhenDefaultZoneIsAhead() {
        inDefaultZone(DateTimeZone.UTC, () -> {
            DateTime otherZone = new DateTime(2026, 11, 28, 23, 30, DateTimeZone.forOffsetHours(-3));
            assertEquals("11/29/2026", DateTimeUtils.formatForDisplay(otherZone));
        });
    }

    @Test
    void verboseFormatHasExplicitIllegalArgumentContractForNull() {
        IllegalArgumentException error = assertThrowsExactly(IllegalArgumentException.class,
                () -> DateTimeUtils.formatDateTimeVerbose(null));
        assertEquals("DateTime cannot be null", error.getMessage());
    }

    private void inDefaultZone(DateTimeZone zone, Runnable assertions) {
        TimeZone previousJava = TimeZone.getDefault();
        DateTimeZone previousJoda = DateTimeZone.getDefault();
        try {
            TimeZone.setDefault(zone.toTimeZone());
            DateTimeZone.setDefault(zone);
            assertions.run();
        } finally {
            TimeZone.setDefault(previousJava);
            DateTimeZone.setDefault(previousJoda);
        }
    }
}
