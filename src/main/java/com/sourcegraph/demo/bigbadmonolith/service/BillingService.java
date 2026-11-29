package com.sourcegraph.demo.bigbadmonolith.service;

import com.sourcegraph.demo.bigbadmonolith.dao.BillableHourDAO;
import com.sourcegraph.demo.bigbadmonolith.dao.BillingCategoryDAO;
import com.sourcegraph.demo.bigbadmonolith.dao.CustomerDAO;
import com.sourcegraph.demo.bigbadmonolith.dao.UserDAO;
import com.sourcegraph.demo.bigbadmonolith.entity.BillableHour;
import com.sourcegraph.demo.bigbadmonolith.entity.BillingCategory;
import com.sourcegraph.demo.bigbadmonolith.entity.Customer;
import org.joda.time.LocalDate;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public class BillingService {
    
    private final BillableHourDAO billableHourDAO;
    private final BillingCategoryDAO categoryDAO;
    private final CustomerDAO customerDAO;
    private final BillableHourValidator validator;
    private final Supplier<LocalDate> today;

    public BillingService() {
        this(new BillableHourDAO(), new BillingCategoryDAO(), new CustomerDAO());
    }

    public BillingService(BillableHourDAO billableHourDAO, BillingCategoryDAO categoryDAO, CustomerDAO customerDAO) {
        this(billableHourDAO, categoryDAO, customerDAO, new UserDAO(), LocalDate::now);
    }

    public BillingService(BillableHourDAO billableHourDAO, BillingCategoryDAO categoryDAO, CustomerDAO customerDAO,
                          UserDAO userDAO, Supplier<LocalDate> today) {
        this.billableHourDAO = billableHourDAO;
        this.categoryDAO = categoryDAO;
        this.customerDAO = customerDAO;
        this.today = today;
        this.validator = new BillableHourValidator(customerDAO, categoryDAO, userDAO, today);
    }
    
    public Map<String, Object> generateCustomerBill(Long customerId) throws SQLException {
        Customer customer = customerDAO.findById(customerId);
        if (customer == null) {
            throw new RuntimeException("Customer not found");
        }
        
        List<BillableHour> hours = billableHourDAO.findByCustomerId(customerId);
        
        BigDecimal totalAmount = BigDecimal.ZERO;
        BigDecimal totalHours = BigDecimal.ZERO;
        Map<Long, BillingCategory> categories = new HashMap<>();
        
        for (BillableHour hour : hours) {
            BillingCategory category = findCategory(hour.getCategoryId(), categories);
            if (category != null) {
                BigDecimal lineAmount = calculateLineAmount(hour, category);
                totalAmount = totalAmount.add(lineAmount);
                totalHours = totalHours.add(hour.getHours());
            }
        }
        
        Map<String, Object> bill = new HashMap<>();
        bill.put("customer", customer);
        bill.put("billableHours", hours);
        bill.put("totalHours", totalHours);
        bill.put("totalAmount", totalAmount);
        LocalDate generatedDate = today.get();
        System.out.println("Current date requested: " + generatedDate);
        bill.put("generatedDate", generatedDate);
        
        return bill;
    }
    
    public Map<String, Object> generateMonthlyReport(int year, int month) throws SQLException {
        if (month < 1 || month > 12) {
            throw new IllegalArgumentException("Month must be between 1 and 12.");
        }
        List<BillableHour> allHours = billableHourDAO.findAll();
        
        BigDecimal totalRevenue = BigDecimal.ZERO;
        BigDecimal totalHours = BigDecimal.ZERO;
        Map<String, BigDecimal> revenueByCategory = new HashMap<>();
        Map<Long, BillingCategory> categories = new HashMap<>();
        
        for (BillableHour hour : allHours) {
            LocalDate dateLogged = hour.getDateLogged();
            if (dateLogged.getYear() == year && dateLogged.getMonthOfYear() == month) {
                BillingCategory category = findCategory(hour.getCategoryId(), categories);
                if (category != null) {
                    BigDecimal lineAmount = calculateLineAmount(hour, category);
                    totalRevenue = totalRevenue.add(lineAmount);
                    totalHours = totalHours.add(hour.getHours());
                    
                    String categoryName = category.getName();
                    BigDecimal categoryRevenue = revenueByCategory.getOrDefault(categoryName, BigDecimal.ZERO);
                    revenueByCategory.put(categoryName, categoryRevenue.add(lineAmount));
                }
            }
        }
        
        Map<String, Object> report = new HashMap<>();
        report.put("year", year);
        report.put("month", month);
        report.put("totalRevenue", totalRevenue);
        report.put("totalHours", totalHours);
        report.put("revenueByCategory", revenueByCategory);
        report.put("generatedDate", today.get());
        
        return report;
    }
    

    private BillingCategory findCategory(Long id, Map<Long, BillingCategory> categories) throws SQLException {
        if (!categories.containsKey(id)) {
            categories.put(id, categoryDAO.findById(id));
        }
        return categories.get(id);
    }

    private static BigDecimal calculateLineAmount(BillableHour hour, BillingCategory category) {
        return hour.getHours().multiply(category.getHourlyRate());
    }

    /**
     * Validates the entry and saves it once if there are no errors. Warnings allow registration.
     * @param hour the entry to register, or null to receive a validation error
     * @return errors and warnings; a valid result means the DAO completed the save
     * @throws SQLException if the DAO reports a persistence failure
     */
    public ValidationResult registerBillableHour(BillableHour hour) throws SQLException {
        ValidationResult result = validateBillableHourResult(hour);
        if (result.isValid()) {
            billableHourDAO.save(hour);
        }
        return result;
    }

    public String validateBillableHour(BillableHour hour) {
        return validateBillableHourResult(hour).asText();
    }

    public ValidationResult validateBillableHourResult(BillableHour hour) {
        return validator.validate(hour);
    }
}
