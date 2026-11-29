package com.sourcegraph.demo.bigbadmonolith.service;

import com.sourcegraph.demo.bigbadmonolith.dao.BillableHourDAO;
import com.sourcegraph.demo.bigbadmonolith.dao.BillingCategoryDAO;
import com.sourcegraph.demo.bigbadmonolith.dao.CustomerDAO;
import com.sourcegraph.demo.bigbadmonolith.entity.BillableHour;
import com.sourcegraph.demo.bigbadmonolith.entity.BillingCategory;
import com.sourcegraph.demo.bigbadmonolith.entity.Customer;
import org.joda.time.LocalDate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BillingServiceReportTest {
    private static final LocalDate FEBRUARY = new LocalDate(2024, 2, 1);
    private final Customer customer = new Customer(1L, "Acme", "acme@example.com", null, null);
    private final Map<Long, BillingCategory> categories = Map.of(
            10L, new BillingCategory(10L, "Support", null, new BigDecimal("10.15")),
            20L, new BillingCategory(20L, "Development", null, new BigDecimal("20.40")));

    private BillingService serviceWith(BillableHour... entries) {
        List<BillableHour> hours = List.of(entries);
        BillableHourDAO hourDAO = new BillableHourDAO() {
            @Override
            public List<BillableHour> findByCustomerId(Long id) {
                return hours.stream().filter(hour -> id.equals(hour.getCustomerId())).toList();
            }

            @Override
            public List<BillableHour> findAll() {
                return hours;
            }
        };
        BillingCategoryDAO categoryDAO = new BillingCategoryDAO() {
            @Override
            public BillingCategory findById(Long id) {
                return categories.get(id);
            }
        };
        CustomerDAO customerDAO = new CustomerDAO() {
            @Override
            public Customer findById(Long id) {
                return customer.getId().equals(id) ? customer : null;
            }
        };
        return new BillingService(hourDAO, categoryDAO, customerDAO);
    }

    private BillableHour entry(long customerId, long categoryId, String hours, LocalDate date) {
        return new BillableHour(customerId, 1L, categoryId, new BigDecimal(hours), null, date);
    }

    @Test
    void billTotalsCustomerEntriesAcrossCategoriesAndPeriods() throws SQLException {
        BillableHour support = entry(1, 10, "1.25", FEBRUARY);
        BillableHour development = entry(1, 20, "0.50", FEBRUARY.minusMonths(1));
        BillingService service = serviceWith(support, development, entry(2, 10, "8", FEBRUARY));

        Map<String, Object> bill = service.generateCustomerBill(1L);

        assertEquals(customer, bill.get("customer"));
        assertEquals(List.of(support, development), bill.get("billableHours"));
        assertEquals(new BigDecimal("1.75"), bill.get("totalHours"));
        assertEquals(new BigDecimal("22.8875"), bill.get("totalAmount"));
    }

    @Test
    void customerWithoutEntriesGetsEmptyBill() throws SQLException {
        Map<String, Object> bill = serviceWith(entry(2, 10, "8", FEBRUARY)).generateCustomerBill(1L);

        assertEquals(customer, bill.get("customer"));
        assertEquals(List.of(), bill.get("billableHours"));
        assertEquals(BigDecimal.ZERO, bill.get("totalHours"));
        assertEquals(BigDecimal.ZERO, bill.get("totalAmount"));
    }

    @Test
    void billForMissingCustomerThrows() {
        BillingService service = serviceWith();
        RuntimeException error = assertThrows(RuntimeException.class, () -> service.generateCustomerBill(99L));
        assertEquals("Customer not found", error.getMessage());
    }

    @Test
    void billKeepsEntryWithMissingCategoryButOmitsItFromBothTotals() throws SQLException {
        BillableHour known = entry(1, 10, "1.25", FEBRUARY);
        BillableHour unknown = entry(1, 99, "5", FEBRUARY);

        Map<String, Object> bill = serviceWith(known, unknown).generateCustomerBill(1L);

        assertEquals(List.of(known, unknown), bill.get("billableHours"));
        assertEquals(new BigDecimal("1.25"), bill.get("totalHours"));
        assertEquals(new BigDecimal("12.6875"), bill.get("totalAmount"));
    }

    @Test
    void monthlyReportTotalsOnlySelectedPeriodAndGroupsRevenueByCategoryName() throws SQLException {
        BillingService service = serviceWith(
                entry(1, 10, "1.25", FEBRUARY),
                entry(2, 10, "0.75", FEBRUARY.plusDays(28)),
                entry(2, 20, "0.50", FEBRUARY),
                entry(1, 10, "8", FEBRUARY.minusDays(1)),
                entry(1, 20, "8", FEBRUARY.plusMonths(1)),
                entry(2, 10, "8", FEBRUARY.minusYears(1)));

        Map<String, Object> report = service.generateMonthlyReport(2024, 2);

        assertEquals(2024, report.get("year"));
        assertEquals(2, report.get("month"));
        assertEquals(new BigDecimal("2.50"), report.get("totalHours"));
        assertEquals(new BigDecimal("30.5000"), report.get("totalRevenue"));
        assertEquals(Map.of("Support", new BigDecimal("20.3000"), "Development", new BigDecimal("10.2000")),
                report.get("revenueByCategory"));
    }

    @Test
    void monthWithoutEntriesReturnsEmptyReport() throws SQLException {
        assertEmptyReportForMonth(3);
    }

    @Test
    void invalidMonthReturnsEmptyReportWithRequestedMonth() throws SQLException {
        assertEmptyReportForMonth(13);
    }

    private void assertEmptyReportForMonth(int month) throws SQLException {
        Map<String, Object> report = serviceWith(entry(1, 10, "2", FEBRUARY)).generateMonthlyReport(2024, month);

        assertEquals(2024, report.get("year"));
        assertEquals(month, report.get("month"));
        assertEquals(BigDecimal.ZERO, report.get("totalHours"));
        assertEquals(BigDecimal.ZERO, report.get("totalRevenue"));
        assertEquals(Map.of(), report.get("revenueByCategory"));
    }
}
