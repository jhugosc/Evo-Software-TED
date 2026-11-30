package com.sourcegraph.demo.bigbadmonolith.service;

import com.sourcegraph.demo.bigbadmonolith.dao.BillableHourDAO;
import com.sourcegraph.demo.bigbadmonolith.dao.BillingCategoryDAO;
import com.sourcegraph.demo.bigbadmonolith.dao.CustomerDAO;
import com.sourcegraph.demo.bigbadmonolith.dao.UserDAO;
import com.sourcegraph.demo.bigbadmonolith.entity.BillableHour;
import com.sourcegraph.demo.bigbadmonolith.entity.BillingCategory;
import com.sourcegraph.demo.bigbadmonolith.entity.Customer;
import com.sourcegraph.demo.bigbadmonolith.entity.User;
import org.joda.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BillingServiceTest {
    private static final Long CUSTOMER_ID = 10L;
    private static final Long CATEGORY_ID = 20L;
    private static final LocalDate MONDAY = new LocalDate(2020, 1, 6);

    private static final LocalDate TODAY = MONDAY.plusWeeks(1);
    private final UserDAO userDAO = new UserDAO() {
        @Override
        public User findById(Long id) {
            assertNotNull(id);
            return id.equals(1L) ? new User() : null;
        }
    };

    private BillingService service;
    private final List<BillableHour> saveAttempts = new ArrayList<>();
    private SQLException saveFailure;
    private final BillableHour hour = new BillableHour(CUSTOMER_ID, 1L, CATEGORY_ID,
            BigDecimal.ONE, null, MONDAY);

    @BeforeEach
    void setUp() {
        service = createService(userDAO);
    }

    private BillingService createService(UserDAO userDAO) {
        CustomerDAO customerDAO = new CustomerDAO() {
            @Override
            public Customer findById(Long id) {
                assertNotNull(id);
                return CUSTOMER_ID.equals(id) ? new Customer() : null;
            }
        };
        BillingCategoryDAO categoryDAO = new BillingCategoryDAO() {
            @Override
            public BillingCategory findById(Long id) {
                assertNotNull(id);
                return CATEGORY_ID.equals(id) ? new BillingCategory() : null;
            }
        };
        BillableHourDAO hourDAO = new BillableHourDAO() {
            @Override
            public BillableHour save(BillableHour entry) throws SQLException {
                saveAttempts.add(entry);
                if (saveFailure != null) {
                    throw saveFailure;
                }
                return entry;
            }
        };
        return new BillingService(hourDAO, categoryDAO, customerDAO, userDAO, () -> TODAY);
    }

    @Test
    void registersValidEntryOnce() throws SQLException {
        ValidationResult result = service.registerBillableHour(hour);
        assertTrue(result.isValid());
        assertTrue(result.warnings().isEmpty());
        assertEquals(List.of(hour), saveAttempts);
    }

    @Test
    void skipsPersistenceForInvalidEntry() throws SQLException {
        hour.setHours(BigDecimal.ZERO);
        ValidationResult result = service.registerBillableHour(hour);
        assertEquals(List.of("Hours must be greater than zero."), result.errors());
        assertTrue(saveAttempts.isEmpty());
    }

    @Test
    void registersWeekendEntryWithWarning() throws SQLException {
        hour.setDateLogged(MONDAY.plusDays(5));
        ValidationResult result = service.registerBillableHour(hour);
        assertTrue(result.isValid());
        assertEquals(List.of("Warning: Hours logged on weekend."), result.warnings());
        assertEquals(List.of(hour), saveAttempts);
    }

    @Test
    void skipsPersistenceForFutureEntry() throws SQLException {
        hour.setDateLogged(TODAY.plusDays(1));
        ValidationResult result = service.registerBillableHour(hour);
        assertEquals(List.of("Date logged cannot be in the future."), result.errors());
        assertTrue(saveAttempts.isEmpty());
    }

    @Test
    void propagatesPersistenceFailure() {
        saveFailure = new SQLException("Insert failed");
        assertSame(saveFailure, assertThrows(SQLException.class, () -> service.registerBillableHour(hour)));
        assertEquals(List.of(hour), saveAttempts);
    }

    @Test
    void acceptsValidWeekdayEntry() {
        assertEquals("", service.validateBillableHour(hour));
    }

    @Test
    void rejectsZeroHours() {
        hour.setHours(BigDecimal.ZERO);
        assertEquals("Hours must be greater than zero.", service.validateBillableHour(hour));
    }

    @Test
    void rejectsNegativeHours() {
        hour.setHours(BigDecimal.valueOf(-1));
        assertEquals("Hours must be greater than zero.", service.validateBillableHour(hour));
    }

    @Test
    void rejectsNullHours() {
        hour.setHours(null);
        assertEquals("Hours must be greater than zero.", service.validateBillableHour(hour));
    }

    @Test
    void registersExactlyTwentyFourHours() throws SQLException {
        hour.setHours(new BigDecimal("24.00"));
        assertTrue(service.registerBillableHour(hour).isValid());
        assertEquals(List.of(hour), saveAttempts);
    }

    @Test
    void rejectsHoursAboveTwentyFourWithoutPersisting() throws SQLException {
        hour.setHours(new BigDecimal("25"));
        assertEquals(List.of("Hours cannot exceed 24."), service.registerBillableHour(hour).errors());
        assertTrue(saveAttempts.isEmpty());
    }

    @Test
    void rejectsFractionJustAboveTwentyFourBeforeDatabaseRounding() throws SQLException {
        hour.setHours(new BigDecimal("24.0001"));
        assertEquals(List.of("Hours cannot exceed 24."), service.registerBillableHour(hour).errors());
        assertTrue(saveAttempts.isEmpty());
    }

    @Test
    void registersFractionBelowTwentyFour() throws SQLException {
        hour.setHours(new BigDecimal("23.75"));
        assertTrue(service.registerBillableHour(hour).isValid());
        assertEquals(List.of(hour), saveAttempts);
    }

    @Test
    void rejectsFutureDate() {
        hour.setDateLogged(TODAY.plusDays(1));
        assertEquals("Date logged cannot be in the future.", service.validateBillableHour(hour));
    }

    @Test
    void rejectsNullDate() {
        hour.setDateLogged(null);
        assertEquals("Date logged is required.", service.validateBillableHour(hour));
    }

    @Test
    void warnsForWeekendEntry() {
        hour.setDateLogged(MONDAY.plusDays(5));
        assertEquals("Warning: Hours logged on weekend.", service.validateBillableHour(hour));
    }

    @Test
    void rejectsMissingCustomer() {
        hour.setCustomerId(99L);
        assertEquals("Invalid customer ID.", service.validateBillableHour(hour));
    }

    @Test
    void rejectsMissingCategory() {
        hour.setCategoryId(99L);
        assertEquals("Invalid category ID.", service.validateBillableHour(hour));
    }

    @Test
    void accumulatesMessagesInValidationOrder() {
        hour.setCustomerId(99L);
        hour.setCategoryId(99L);
        hour.setHours(BigDecimal.ZERO);
        hour.setDateLogged(null);
        assertEquals("Invalid customer ID. Invalid category ID. Hours must be greater than zero. Date logged is required.",
                service.validateBillableHour(hour));
    }

    @Test
    void validWeekdayHasNoMessages() {
        ValidationResult result = service.validateBillableHourResult(hour);

        assertTrue(result.isValid());
        assertTrue(result.errors().isEmpty());
        assertTrue(result.warnings().isEmpty());
    }

    @Test
    void weekendWarningAloneKeepsEntryValid() {
        hour.setDateLogged(MONDAY.plusDays(5));
        ValidationResult result = service.validateBillableHourResult(hour);

        assertTrue(result.isValid());
        assertTrue(result.errors().isEmpty());
        assertEquals(List.of("Warning: Hours logged on weekend."), result.warnings());
    }

    @Test
    void separatesWeekendWarningFromValidationErrors() {
        hour.setCustomerId(99L);
        hour.setHours(BigDecimal.ZERO);
        hour.setDateLogged(MONDAY.plusDays(5));
        ValidationResult result = service.validateBillableHourResult(hour);

        assertFalse(result.isValid());
        assertEquals(List.of("Invalid customer ID.", "Hours must be greater than zero."), result.errors());
        assertEquals(List.of("Warning: Hours logged on weekend."), result.warnings());
        assertEquals("Invalid customer ID. Hours must be greater than zero. Warning: Hours logged on weekend.",
                service.validateBillableHour(hour));
    }

    @Test
    void databaseFailuresAreErrorsAndValidationContinues() {
        CustomerDAO customerDAO = new CustomerDAO() {
            @Override
            public Customer findById(Long id) throws SQLException {
                throw new SQLException();
            }
        };
        BillingCategoryDAO categoryDAO = new BillingCategoryDAO() {
            @Override
            public BillingCategory findById(Long id) throws SQLException {
                throw new SQLException();
            }
        };
        service = new BillingService(new BillableHourDAO(), categoryDAO, customerDAO, userDAO, () -> TODAY);
        hour.setDateLogged(null);
        ValidationResult result = service.validateBillableHourResult(hour);

        assertFalse(result.isValid());
        assertEquals(List.of("Database error checking customer.", "Database error checking category.",
                "Date logged is required."), result.errors());
        assertTrue(result.warnings().isEmpty());
        assertEquals("Database error checking customer. Database error checking category. Date logged is required.",
                service.validateBillableHour(hour));
    }

    @Test
    void rejectsNullEntry() {
        assertEquals(List.of("Billable hour is required."), service.validateBillableHourResult(null).errors());
    }

    @Test
    void rejectsNullIdsWithoutQueryingDaos() {
        hour.setCustomerId(null);
        hour.setCategoryId(null);
        hour.setUserId(null);
        assertEquals(List.of("Invalid customer ID.", "Invalid category ID.", "Invalid user ID."),
                service.validateBillableHourResult(hour).errors());
    }

    @Test
    void rejectsMissingUser() {
        hour.setUserId(99L);
        assertEquals(List.of("Invalid user ID."), service.validateBillableHourResult(hour).errors());
    }

    @Test
    void acceptsEntryOnCurrentDate() {
        hour.setDateLogged(TODAY);
        assertEquals("", service.validateBillableHour(hour));
    }

    @Test
    void userQueryFailureIsAnErrorAndValidationContinues() {
        service = createService(new UserDAO() {
            @Override
            public User findById(Long id) {
                throw new RuntimeException("Failed to find user by id", new SQLException());
            }
        });
        hour.setDateLogged(MONDAY.plusDays(5));
        ValidationResult result = service.validateBillableHourResult(hour);

        assertFalse(result.isValid());
        assertEquals(List.of("Database error checking user."), result.errors());
        assertEquals(List.of("Warning: Hours logged on weekend."), result.warnings());
    }
}
