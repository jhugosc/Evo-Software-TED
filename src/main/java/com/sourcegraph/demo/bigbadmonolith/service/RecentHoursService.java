package com.sourcegraph.demo.bigbadmonolith.service;

import com.sourcegraph.demo.bigbadmonolith.entity.BillableHour;
import com.sourcegraph.demo.bigbadmonolith.entity.BillingCategory;
import com.sourcegraph.demo.bigbadmonolith.entity.Customer;
import com.sourcegraph.demo.bigbadmonolith.entity.User;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Prepara a tabela de horas sem HTTP, banco de dados ou alteração das listas recebidas. */
public final class RecentHoursService {
    private static final int MAX_RECENT_HOURS = 20;

    private RecentHoursService() {
    }

    public static List<Map<String, Object>> prepareRows(List<BillableHour> entries,
                                                       List<Customer> customers,
                                                       List<User> users,
                                                       List<BillingCategory> categories) {
        List<BillableHour> hours = new ArrayList<>(entries);
        Map<Long, Customer> customerMap = new HashMap<>();
        Map<Long, User> userMap = new HashMap<>();
        Map<Long, BillingCategory> categoryMap = new HashMap<>();

        for (Customer customer : customers) {
            customerMap.put(customer.getId(), customer);
        }
        for (User user : users) {
            userMap.put(user.getId(), user);
        }
        for (BillingCategory category : categories) {
            categoryMap.put(category.getId(), category);
        }

        hours.sort((first, second) -> {
            int dateCompare = second.getDateLogged().compareTo(first.getDateLogged());
            return dateCompare != 0 ? dateCompare : second.getCreatedAt().compareTo(first.getCreatedAt());
        });

        List<Map<String, Object>> rows = new ArrayList<>();
        for (BillableHour hour : hours) {
            if (rows.size() >= MAX_RECENT_HOURS) {
                break;
            }
            Customer customer = customerMap.get(hour.getCustomerId());
            User user = userMap.get(hour.getUserId());
            BillingCategory category = categoryMap.get(hour.getCategoryId());
            if (customer == null || user == null || category == null) {
                continue;
            }
            BigDecimal total = BillingService.calculateLineAmount(hour, category);
            Map<String, Object> row = new HashMap<>();
            row.put("date", hour.getDateLogged().toString());
            row.put("customerName", customer.getName());
            row.put("userName", user.getName());
            row.put("categoryName", category.getName());
            row.put("hours", hour.getHours());
            row.put("rate", String.format("%.2f", category.getHourlyRate()));
            row.put("total", String.format("%.2f", total));
            row.put("note", hour.getNote() != null ? hour.getNote() : "");
            rows.add(row);
        }
        return rows;
    }
}
