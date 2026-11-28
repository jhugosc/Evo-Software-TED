package com.sourcegraph.demo.bigbadmonolith.service;

import com.sourcegraph.demo.bigbadmonolith.dao.BillingCategoryDAO;
import com.sourcegraph.demo.bigbadmonolith.dao.CustomerDAO;
import com.sourcegraph.demo.bigbadmonolith.entity.BillableHour;
import com.sourcegraph.demo.bigbadmonolith.util.DateTimeUtils;
import org.joda.time.LocalDate;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

final class BillableHourValidator {
    private final CustomerDAO customerDAO;
    private final BillingCategoryDAO categoryDAO;

    BillableHourValidator(CustomerDAO customerDAO, BillingCategoryDAO categoryDAO) {
        this.customerDAO = customerDAO;
        this.categoryDAO = categoryDAO;
    }

    ValidationResult validate(BillableHour hour) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        validateCustomer(hour.getCustomerId(), errors);
        validateCategory(hour.getCategoryId(), errors);

        if (hour.getHours() == null || hour.getHours().signum() <= 0) {
            errors.add("Hours must be greater than zero.");
        }

        LocalDate date = hour.getDateLogged();
        if (date == null) {
            errors.add("Date logged is required.");
        } else if (date.isAfter(LocalDate.now())) {
            errors.add("Date logged cannot be in the future.");
        } else if (!DateTimeUtils.isWorkingDay(date)) {
            warnings.add("Warning: Hours logged on weekend.");
        }
        return new ValidationResult(errors, warnings);
    }

    private void validateCustomer(Long id, List<String> errors) {
        try {
            if (customerDAO.findById(id) == null) {
                errors.add("Invalid customer ID.");
            }
        } catch (SQLException e) {
            errors.add("Database error checking customer.");
        }
    }

    private void validateCategory(Long id, List<String> errors) {
        try {
            if (categoryDAO.findById(id) == null) {
                errors.add("Invalid category ID.");
            }
        } catch (SQLException e) {
            errors.add("Database error checking category.");
        }
    }
}
