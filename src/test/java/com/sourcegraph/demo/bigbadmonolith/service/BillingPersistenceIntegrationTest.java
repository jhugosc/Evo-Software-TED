package com.sourcegraph.demo.bigbadmonolith.service;

import com.sourcegraph.demo.bigbadmonolith.dao.*;
import com.sourcegraph.demo.bigbadmonolith.entity.*;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.joda.time.LocalDate;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Integra serviço, validação, DAOs e constraints reais do Derby, fora do banco de desenvolvimento. */
class BillingPersistenceIntegrationTest {
    private static final LocalDate TODAY = new LocalDate(2024, 2, 12);
    private static final DateTime CREATED = new DateTime(2024, 2, 9, 15, 30, DateTimeZone.UTC);
    @TempDir static Path derbyHome;
    private static String previousHome;
    private static int fixtureNumber;

    private final BillableHourDAO hours = new BillableHourDAO();
    private final CustomerDAO customers = new CustomerDAO();
    private final UserDAO users = new UserDAO();
    private final BillingCategoryDAO categories = new BillingCategoryDAO();
    private BillingService service;
    private Customer customer;
    private User user;
    private BillingCategory category;

    @BeforeAll
    static void isolateDatabase() throws SQLException {
        previousHome = System.setProperty("derby.system.home", derbyHome.toAbsolutePath().toString());
        assertFalse(LibertyConnectionManager.isLibertyDataSourceAvailable());
        try (var connection = LibertyConnectionManager.getConnection()) {
            assertTrue(connection.isValid(1));
            assertTrue(Files.isRegularFile(derbyHome.resolve("data/bigbadmonolith/service.properties")));
        }
    }

    @AfterAll
    static void shutDownDatabase() {
        try {
            SQLException shutdown = assertThrows(SQLException.class,
                    () -> DriverManager.getConnection("jdbc:derby:;shutdown=true"));
            assertEquals("XJ015", shutdown.getSQLState());
        } finally {
            if (previousHome == null) System.clearProperty("derby.system.home");
            else System.setProperty("derby.system.home", previousHome);
        }
    }

    @BeforeEach
    void createIndependentScenario() throws SQLException {
        int number = ++fixtureNumber;
        customer = customers.save(new Customer("Cliente " + number, "c" + number + "@example.test", "Rua de teste"));
        user = users.save(new User("u" + number + "@example.test", "Usuário " + number));
        category = categories.save(new BillingCategory("Consultoria " + number, "Teste", new BigDecimal("120.00")));
        service = new BillingService(hours, categories, customers, users, () -> TODAY);
    }

    private BillableHour entry() {
        BillableHour hour = new BillableHour(customer.getId(), user.getId(), category.getId(),
                new BigDecimal("2.75"), "Revisão", new LocalDate(2024, 2, 9));
        hour.setCreatedAt(CREATED);
        return hour;
    }

    @Test
    void saveAndFindByIdPreserveEveryAttributeAndGeneratedId() throws SQLException {
        BillableHour hour = entry();
        assertSame(hour, hours.save(hour));
        assertNotNull(hour.getId());
        BillableHour stored = hours.findById(hour.getId());
        assertAll(() -> assertEquals(hour.getId(), stored.getId()),
                () -> assertEquals(customer.getId(), stored.getCustomerId()),
                () -> assertEquals(user.getId(), stored.getUserId()),
                () -> assertEquals(category.getId(), stored.getCategoryId()),
                () -> assertEquals(new BigDecimal("2.75"), stored.getHours()),
                () -> assertEquals("Revisão", stored.getNote()),
                () -> assertEquals(hour.getDateLogged(), stored.getDateLogged()),
                () -> assertEquals(CREATED.getMillis(), stored.getCreatedAt().getMillis()));
    }

    @Test
    void updatePersistsValuesWithoutChangingCreationTime() throws SQLException {
        BillableHour hour = hours.save(entry());
        hour.setHours(new BigDecimal("1.50"));
        hour.setDateLogged(new LocalDate(2024, 2, 8));
        hour.setNote("Atualizado");
        assertTrue(hours.update(hour));
        BillableHour stored = hours.findById(hour.getId());
        assertEquals(new BigDecimal("1.50"), stored.getHours());
        assertEquals(hour.getDateLogged(), stored.getDateLogged());
        assertEquals("Atualizado", stored.getNote());
        assertEquals(CREATED.getMillis(), stored.getCreatedAt().getMillis());
        hour.setId(Long.MAX_VALUE);
        assertFalse(hours.update(hour));
    }

    @Test
    void deleteReportsExistingAndMissingRecords() throws SQLException {
        BillableHour hour = hours.save(entry());
        assertTrue(hours.delete(hour.getId()));
        assertNull(hours.findById(hour.getId()));
        assertFalse(hours.delete(hour.getId()));
    }

    @Test
    void registerPersistsOnceAndFeedsCustomerBill() throws SQLException {
        BillableHour hour = entry();
        ValidationResult result = service.registerBillableHour(hour);
        assertTrue(result.isValid());
        assertTrue(result.warnings().isEmpty());
        assertEquals(List.of(hour.getId()), hours.findByCustomerId(customer.getId())
                .stream().map(BillableHour::getId).toList());
        assertEquals(new BigDecimal("330.0000"), service.generateCustomerBill(customer.getId()).get("totalAmount"));
    }

    @Test
    void weekendWarningDoesNotPreventPersistence() throws SQLException {
        BillableHour hour = entry();
        hour.setDateLogged(new LocalDate(2024, 2, 10));
        ValidationResult result = service.registerBillableHour(hour);
        assertTrue(result.isValid());
        assertEquals(List.of("Warning: Hours logged on weekend."), result.warnings());
        assertNotNull(hours.findById(hour.getId()));
    }

    @Test
    void futureDateDoesNotWriteAnyRecord() throws SQLException {
        BillableHour hour = entry();
        hour.setDateLogged(TODAY.plusDays(1));
        assertEquals(List.of("Date logged cannot be in the future."), service.registerBillableHour(hour).errors());
        assertNull(hour.getId());
        assertTrue(hours.findByCustomerId(customer.getId()).isEmpty());
    }

    @Test
    void exactlyTwentyFourHoursArePersisted() throws SQLException {
        BillableHour hour = entry();
        hour.setHours(new BigDecimal("24.00"));
        assertTrue(service.registerBillableHour(hour).isValid());
        assertEquals(new BigDecimal("24.00"), hours.findById(hour.getId()).getHours());
    }

    @Test
    void hoursAboveTwentyFourDoNotWriteAnyRecord() throws SQLException {
        BillableHour hour = entry();
        hour.setHours(new BigDecimal("24.01"));
        assertEquals(List.of("Hours cannot exceed 24."), service.registerBillableHour(hour).errors());
        assertNull(hour.getId());
        assertTrue(hours.findByCustomerId(customer.getId()).isEmpty());
    }

    @Test
    void zeroHoursAndMissingUserDoNotWriteAnyRecord() throws SQLException {
        BillableHour hour = entry();
        hour.setHours(BigDecimal.ZERO);
        hour.setUserId(Long.MAX_VALUE);
        assertEquals(List.of("Invalid user ID.", "Hours must be greater than zero."),
                service.registerBillableHour(hour).errors());
        assertTrue(hours.findByCustomerId(customer.getId()).isEmpty());
    }

    @Test
    void foreignKeyConstraintRejectsOrphanEvenWhenDaoIsCalledDirectly() throws SQLException {
        BillableHour hour = entry();
        hour.setUserId(Long.MAX_VALUE);
        assertEquals("23503", assertThrows(SQLException.class, () -> hours.save(hour)).getSQLState());
        assertTrue(hours.findByCustomerId(customer.getId()).isEmpty());
    }

    @Test
    void quotedAndHtmlTextAreStoredAsDataWithoutChangingOtherRecords() throws SQLException {
        BillableHour hour = entry();
        String note = "' OR 1=1 -- <script>alert('teste')</script> & revisão";
        hour.setNote(note);
        service.registerBillableHour(hour);
        assertEquals(note, hours.findById(hour.getId()).getNote());
        assertNotNull(customers.findById(customer.getId()));
        assertEquals(1, hours.findByCustomerId(customer.getId()).size());
    }

    @Test
    void databaseWriteFailureIsPropagatedAndLeavesNoPartialRecord() throws SQLException {
        BillableHour hour = entry();
        hour.setNote("x".repeat(1001));
        assertThrows(SQLException.class, () -> service.registerBillableHour(hour));
        assertNull(hour.getId());
        assertTrue(hours.findByCustomerId(customer.getId()).isEmpty());
    }
}
