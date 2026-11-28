package com.sourcegraph.demo.bigbadmonolith.service;

import com.sourcegraph.demo.bigbadmonolith.dao.BillingCategoryDAO;
import com.sourcegraph.demo.bigbadmonolith.dao.CustomerDAO;
import com.sourcegraph.demo.bigbadmonolith.entity.BillableHour;
import com.sourcegraph.demo.bigbadmonolith.entity.BillingCategory;
import com.sourcegraph.demo.bigbadmonolith.entity.Customer;
import org.joda.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BillingServiceTest {
    private static final Long CUSTOMER_ID = 10L;
    private static final Long CATEGORY_ID = 20L;
    private static final LocalDate MONDAY = new LocalDate(2020, 1, 6);

    private final BillingService service = new BillingService();
    private final BillableHour hour = new BillableHour(CUSTOMER_ID, 1L, CATEGORY_ID,
            BigDecimal.ONE, null, MONDAY);

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        replaceDao("customerDAO", new CustomerDAO() {
            @Override
            public Customer findById(Long id) {
                return CUSTOMER_ID.equals(id) ? new Customer() : null;
            }
        });
        replaceDao("categoryDAO", new BillingCategoryDAO() {
            @Override
            public BillingCategory findById(Long id) {
                return CATEGORY_ID.equals(id) ? new BillingCategory() : null;
            }
        });
    }

    private void replaceDao(String name, Object dao) throws ReflectiveOperationException {
        Field field = BillingService.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, dao);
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
    void rejectsFutureDate() {
        hour.setDateLogged(LocalDate.now().plusDays(7));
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
}
