package com.sourcegraph.demo.bigbadmonolith.service;

import com.sourcegraph.demo.bigbadmonolith.dao.BillingCategoryDAO;
import com.sourcegraph.demo.bigbadmonolith.dao.CustomerDAO;
import com.sourcegraph.demo.bigbadmonolith.dao.UserDAO;
import com.sourcegraph.demo.bigbadmonolith.entity.BillableHour;
import com.sourcegraph.demo.bigbadmonolith.util.DateTimeUtils;
import org.joda.time.LocalDate;

import java.sql.SQLException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

final class BillableHourValidator {
    private static final BigDecimal MAX_HOURS_PER_ENTRY = new BigDecimal("24");
    private final CustomerDAO customerDAO;
    private final BillingCategoryDAO categoryDAO;
    private final UserDAO userDAO;
    private final Supplier<LocalDate> today;

    BillableHourValidator(CustomerDAO customerDAO, BillingCategoryDAO categoryDAO, UserDAO userDAO,
                          Supplier<LocalDate> today) {
        this.customerDAO = customerDAO;
        this.categoryDAO = categoryDAO;
        this.userDAO = userDAO;
        this.today = today;
    }

    ValidationResult validate(BillableHour hour) {
        if (hour == null) {
            return new ValidationResult(List.of("Billable hour is required."), List.of());
        }

        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        validateCustomer(hour.getCustomerId(), errors);
        validateCategory(hour.getCategoryId(), errors);
        validateUser(hour.getUserId(), errors);

        if (hour.getHours() == null || hour.getHours().signum() <= 0) {
            errors.add("Hours must be greater than zero.");
        } else if (hour.getHours().compareTo(MAX_HOURS_PER_ENTRY) > 0) {
            errors.add("Hours cannot exceed 24.");
        }

        LocalDate date = hour.getDateLogged();
        if (date == null) {
            errors.add("Date logged is required.");
        } else if (date.isAfter(today.get())) {
            errors.add("Date logged cannot be in the future.");
        } else if (!DateTimeUtils.isWorkingDay(date)) {
            warnings.add("Warning: Hours logged on weekend.");
        }
        return new ValidationResult(errors, warnings);
    }

    private void validateCustomer(Long id, List<String> errors) {
        try {
            if (id == null || customerDAO.findById(id) == null) {
                errors.add("Invalid customer ID.");
            }
        } catch (SQLException e) {
            errors.add("Database error checking customer.");
        }
    }

    private void validateCategory(Long id, List<String> errors) {
        try {
            if (id == null || categoryDAO.findById(id) == null) {
                errors.add("Invalid category ID.");
            }
        } catch (SQLException e) {
            errors.add("Database error checking category.");
        }
    }

    private void validateUser(Long id, List<String> errors) {
        try {
            if (id == null || userDAO.findById(id) == null) {
                errors.add("Invalid user ID.");
            }
        } catch (RuntimeException e) {
            if (!(e.getCause() instanceof SQLException)) {
                throw e;
            }
            errors.add("Database error checking user.");
        }
    }
}
