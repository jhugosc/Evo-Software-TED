package com.sourcegraph.demo.bigbadmonolith.service;

import com.sourcegraph.demo.bigbadmonolith.entity.*;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.joda.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RecentHoursServiceTest {
    private static final LocalDate DATE = new LocalDate(2024, 2, 9);
    private static final DateTime CREATED = new DateTime(2024, 2, 10, 10, 0, DateTimeZone.UTC);
    private final List<Customer> customers = List.of(new Customer(1L, "Cliente", "c@example.test", null, CREATED));
    private final List<User> users = List.of(new User(2L, "u@example.test", "Usuário"));
    private final List<BillingCategory> categories = List.of(
            new BillingCategory(3L, "Consultoria", null, new BigDecimal("10.15")));
    private Locale previousLocale;

    @BeforeEach
    void fixedLocale() {
        previousLocale = Locale.getDefault();
        Locale.setDefault(Locale.US);
    }

    @AfterEach
    void restoreLocale() {
        Locale.setDefault(previousLocale);
    }

    private BillableHour entry(String note, LocalDate date, DateTime created) {
        return new BillableHour(10L, 1L, 2L, 3L, new BigDecimal("1.25"), note, date, created);
    }

    private List<Map<String, Object>> rows(List<BillableHour> hours) {
        return RecentHoursService.prepareRows(hours, customers, users, categories);
    }

    @Test
    void emptyInputProducesEmptyTable() {
        assertTrue(rows(List.of()).isEmpty());
    }

    @Test
    void preparesEveryFieldAndRoundsOnlyForDisplay() {
        BillableHour hour = entry("Revisão", DATE, CREATED);
        assertEquals(Map.of("date", "2024-02-09", "customerName", "Cliente", "userName", "Usuário",
                "categoryName", "Consultoria", "hours", new BigDecimal("1.25"),
                "rate", "10.15", "total", "12.69", "note", "Revisão"), rows(List.of(hour)).getFirst());
        assertEquals(new BigDecimal("1.25"), hour.getHours());
    }

    @Test
    void sortsByDateThenCreationTimeDescending() {
        List<BillableHour> entries = List.of(entry("antigo", DATE.minusDays(1), CREATED.plusDays(3)),
                entry("segundo", DATE, CREATED), entry("primeiro", DATE, CREATED.plusHours(1)));
        assertEquals(List.of("primeiro", "segundo", "antigo"),
                rows(entries).stream().map(row -> row.get("note")).toList());
    }

    @Test
    void limitsTableToTwentyMostRecentValidEntries() {
        List<BillableHour> entries = new ArrayList<>();
        for (int day = 0; day < 25; day++) {
            entries.add(entry("registro " + day, DATE.minusDays(day), CREATED));
        }
        List<Map<String, Object>> result = rows(entries);
        assertEquals(20, result.size());
        assertEquals("registro 0", result.getFirst().get("note"));
        assertEquals("registro 19", result.getLast().get("note"));
    }

    @Test
    void skipsEachMissingRelationship() {
        BillableHour missingCustomer = entry("cliente ausente", DATE, CREATED);
        missingCustomer.setCustomerId(99L);
        BillableHour missingUser = entry("usuário ausente", DATE, CREATED);
        missingUser.setUserId(99L);
        BillableHour missingCategory = entry("categoria ausente", DATE, CREATED);
        missingCategory.setCategoryId(99L);
        assertEquals(List.of("válido"),
                rows(List.of(missingCustomer, missingUser, missingCategory, entry("válido", DATE, CREATED)))
                        .stream().map(row -> row.get("note")).toList());
    }

    @Test
    void skippedEntriesDoNotConsumeTheTwentyRowLimit() {
        List<BillableHour> entries = new ArrayList<>();
        for (int day = 0; day < 21; day++) {
            BillableHour missing = entry("ausente", DATE.plusDays(day + 1), CREATED);
            missing.setCustomerId(99L);
            entries.add(missing);
        }
        entries.add(entry("válido", DATE, CREATED));
        assertEquals("válido", rows(entries).getFirst().get("note"));
    }

    @Test
    void preservesInputOrderAndEntityValues() {
        BillableHour older = entry("antigo", DATE.minusDays(1), CREATED);
        BillableHour newer = entry("novo", DATE, CREATED);
        List<BillableHour> entries = new ArrayList<>(List.of(older, newer));
        rows(entries);
        assertEquals(List.of(older, newer), entries);
        assertEquals("antigo", older.getNote());
    }

    @Test
    void convertsNullNoteToEmptyTextAndPreservesOtherText() {
        assertEquals("", rows(List.of(entry(null, DATE, CREATED))).getFirst().get("note"));
        String note = "<script>alert('teste')</script> & revisão";
        assertEquals(note, rows(List.of(entry(note, DATE, CREATED))).getFirst().get("note"));
        // O escape HTML continua sob responsabilidade de c:out na JSP.
    }

    @Test
    void preservesDefaultLocaleFormatting() {
        Locale.setDefault(Locale.forLanguageTag("pt-BR"));
        Map<String, Object> row = rows(List.of(entry(null, DATE, CREATED))).getFirst();
        assertEquals("10,15", row.get("rate"));
        assertEquals("12,69", row.get("total"));
    }
}
