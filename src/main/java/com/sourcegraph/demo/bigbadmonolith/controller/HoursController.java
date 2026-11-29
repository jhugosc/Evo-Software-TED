package com.sourcegraph.demo.bigbadmonolith.controller;

import com.sourcegraph.demo.bigbadmonolith.dao.*;
import com.sourcegraph.demo.bigbadmonolith.entity.*;
import com.sourcegraph.demo.bigbadmonolith.service.BillingService;
import com.sourcegraph.demo.bigbadmonolith.service.RecentHoursService;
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
import java.util.function.Supplier;

@WebServlet(urlPatterns = { "/hours", "/hours.jsp" })
public class HoursController extends HttpServlet {

    private static final String VIEW = "/WEB-INF/views/hours.jsp";

    private final BillingService billingService;
    private final CustomerDAO customerDAO;
    private final UserDAO userDAO;
    private final BillingCategoryDAO categoryDAO;
    private final BillableHourDAO billableHourDAO;
    private final Supplier<LocalDate> today;

    public HoursController() {
        this(new BillingService(), new CustomerDAO(), new UserDAO(),
                new BillingCategoryDAO(), new BillableHourDAO(), LocalDate::now);
    }

    HoursController(BillingService billingService, CustomerDAO customerDAO, UserDAO userDAO,
                    BillingCategoryDAO categoryDAO, BillableHourDAO billableHourDAO,
                    Supplier<LocalDate> today) {
        this.billingService = Objects.requireNonNull(billingService);
        this.customerDAO = Objects.requireNonNull(customerDAO);
        this.userDAO = Objects.requireNonNull(userDAO);
        this.categoryDAO = Objects.requireNonNull(categoryDAO);
        this.billableHourDAO = Objects.requireNonNull(billableHourDAO);
        this.today = Objects.requireNonNull(today);
    }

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
                            ? today.get()
                            : LocalDate.parse(date));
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
                today.get().toString());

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
                    RecentHoursService.prepareRows(billableHourDAO.findAll(), customers, users, categories));

        } catch (Exception e) {

            getServletContext().log("Error loading recent hours", e);

            request.setAttribute("recentHours", Collections.emptyList());

            request.setAttribute(
                    "tableError",
                    "Error loading recent hours.");
        }
    }

}
