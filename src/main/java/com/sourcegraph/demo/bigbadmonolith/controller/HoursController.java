package com.sourcegraph.demo.bigbadmonolith.controller;

import com.sourcegraph.demo.bigbadmonolith.dao.*;
import com.sourcegraph.demo.bigbadmonolith.entity.*;
import com.sourcegraph.demo.bigbadmonolith.service.BillingService;
import com.sourcegraph.demo.bigbadmonolith.service.ValidationResult;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.joda.time.LocalDate;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.*;

@WebServlet(urlPatterns = { "/hours", "/hours.jsp" })
public class HoursController extends HttpServlet {

    private static final String VIEW = "/WEB-INF/views/hours.jsp";

    private static final int MAX_RECENT_HOURS = 20;

    @Override
    protected void doGet(
            HttpServletRequest request,
            HttpServletResponse response) throws ServletException, IOException {

        loadPageData(request);

        request.getRequestDispatcher(VIEW)
                .forward(request, response);
    }

    @Override
    protected void doPost(
            HttpServletRequest request,
            HttpServletResponse response) throws ServletException, IOException {

        request.setCharacterEncoding("UTF-8");

        if ("log".equals(request.getParameter("action"))) {
            registerHours(request);
        }

        doGet(request, response);
    }

    private void registerHours(HttpServletRequest request) {

        try {
            String customerId = request.getParameter("customerId");
            String userId = request.getParameter("userId");
            String categoryId = request.getParameter("categoryId");
            String hours = request.getParameter("hours");
            String note = request.getParameter("note");
            String date = request.getParameter("date");

            BillableHour hour = new BillableHour(
                    parseId(customerId),
                    parseId(userId),
                    parseId(categoryId),
                    parseHours(hours),
                    note,
                    date == null || date.isBlank()
                            ? LocalDate.now()
                            : LocalDate.parse(date));
            BillingService billingService = new BillingService();

            ValidationResult result = billingService.registerBillableHour(hour);

            if (result.isValid()) {
                request.setAttribute(
                        "message",
                        "Hours logged successfully!");

                request.setAttribute("messageType", "success");

            } else {
                request.setAttribute(
                        "message",
                        "Validation errors: "
                                + String.join(" ", result.errors()));

                request.setAttribute("messageType", "error");
            }

            request.setAttribute("warnings", result.warnings());

        } catch (IllegalArgumentException e) {

            request.setAttribute(
                    "message",
                    "Error logging hours: Invalid input.");

            request.setAttribute("messageType", "error");

        } catch (Exception e) {

            getServletContext().log("Error logging hours", e);

            request.setAttribute(
                    "message",
                    "Error logging hours.");

            request.setAttribute("messageType", "error");
        }
    }

    private Long parseId(String value) {
        return value == null || value.isBlank()
                ? null
                : Long.valueOf(value);
    }

    private BigDecimal parseHours(String value) {
        return value == null || value.isBlank()
                ? null
                : new BigDecimal(value);
    }

    private void loadPageData(HttpServletRequest request) {

        request.setAttribute(
                "currentDate",
                LocalDate.now().toString());

        CustomerDAO customerDAO = new CustomerDAO();
        UserDAO userDAO = new UserDAO();
        BillingCategoryDAO categoryDAO = new BillingCategoryDAO();

        List<Customer> customers = new ArrayList<>();
        List<User> users = new ArrayList<>();
        List<BillingCategory> categories = new ArrayList<>();

        try {
            customers = customerDAO.findAll();
        } catch (Exception e) {
            getServletContext().log("Error loading customers", e);
            request.setAttribute("customerError", true);
        }

        try {
            users = userDAO.findAll();
        } catch (Exception e) {
            getServletContext().log("Error loading users", e);
            request.setAttribute("userError", true);
        }

        try {
            categories = categoryDAO.findAll();
        } catch (Exception e) {
            getServletContext().log("Error loading categories", e);
            request.setAttribute("categoryError", true);
        }

        request.setAttribute("customers", customers);
        request.setAttribute("users", users);
        request.setAttribute("categories", categories);

        try {
            request.setAttribute(
                    "recentHours",
                    loadRecentHours(customers, users, categories));

        } catch (Exception e) {

            getServletContext().log("Error loading recent hours", e);

            request.setAttribute("recentHours", Collections.emptyList());

            request.setAttribute(
                    "tableError",
                    "Error loading recent hours.");
        }
    }

    private List<Map<String, Object>> loadRecentHours(
            List<Customer> customers,
            List<User> users,
            List<BillingCategory> categories) throws Exception {

        BillableHourDAO billableHourDAO = new BillableHourDAO();

        List<BillableHour> hours = new ArrayList<>(billableHourDAO.findAll());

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

        hours.sort((h1, h2) -> {

            int dateCompare = h2.getDateLogged().compareTo(h1.getDateLogged());

            if (dateCompare != 0) {
                return dateCompare;
            }

            return h2.getCreatedAt().compareTo(h1.getCreatedAt());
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

            row.put(
                    "rate",
                    String.format("%.2f", category.getHourlyRate()));

            row.put(
                    "total",
                    String.format("%.2f", total));

            row.put(
                    "note",
                    hour.getNote() != null ? hour.getNote() : "");

            rows.add(row);
        }

        return rows;
    }
}