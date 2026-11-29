package com.sourcegraph.demo.bigbadmonolith.controller;

import com.sourcegraph.demo.bigbadmonolith.dao.*;
import com.sourcegraph.demo.bigbadmonolith.entity.*;
import com.sourcegraph.demo.bigbadmonolith.service.BillingService;
import com.sourcegraph.demo.bigbadmonolith.service.ValidationResult;
import jakarta.servlet.*;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.joda.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class HoursControllerTest {
    private static final LocalDate TODAY = new LocalDate(2024, 2, 12);
    private final Map<String, String> parameters = new HashMap<>();
    private final Map<String, Object> attributes = new HashMap<>();
    private final List<Throwable> loggedErrors = new ArrayList<>();
    private final List<BillableHour> registrations = new ArrayList<>();
    private ValidationResult validation = new ValidationResult(List.of(), List.of());
    private SQLException persistenceFailure;
    private boolean failCustomers, failUsers, failCategories, failHours;
    private String forwardedPath, encoding;
    private int forwards;
    private HoursController controller;

    private final HttpServletRequest request = proxy(HttpServletRequest.class, (method, args) -> {
        return switch (method) {
            case "getParameter" -> parameters.get((String) args[0]);
            case "getAttribute" -> attributes.get((String) args[0]);
            case "setAttribute" -> { attributes.put((String) args[0], args[1]); yield null; }
            case "setCharacterEncoding" -> { encoding = (String) args[0]; yield null; }
            case "getRequestDispatcher" -> dispatcher((String) args[0]);
            default -> throw new AssertionError("Requisição inesperada: " + method);
        };
    });
    private final HttpServletResponse response = proxy(HttpServletResponse.class, (method, args) -> {
        throw new AssertionError("Resposta inesperada: " + method);
    });

    @BeforeEach
    void setUp() throws ServletException {
        BillingService billing = new BillingService() {
            @Override
            public ValidationResult registerBillableHour(BillableHour hour) throws SQLException {
                registrations.add(hour);
                if (persistenceFailure != null) throw persistenceFailure;
                return validation;
            }
        };
        CustomerDAO customers = new CustomerDAO() {
            @Override public List<Customer> findAll() throws SQLException {
                if (failCustomers) throw new SQLException("Falha técnica confidencial");
                return List.of(new Customer(1L, "Cliente", "c@example.test", null, null));
            }
        };
        UserDAO users = new UserDAO() {
            @Override public List<User> findAll() {
                if (failUsers) throw new RuntimeException("Falha técnica confidencial");
                return List.of(new User(2L, "u@example.test", "Usuário"));
            }
        };
        BillingCategoryDAO categories = new BillingCategoryDAO() {
            @Override public List<BillingCategory> findAll() throws SQLException {
                if (failCategories) throw new SQLException("Falha técnica confidencial");
                return List.of(new BillingCategory(3L, "Consultoria", null, new BigDecimal("120.00")));
            }
        };
        BillableHourDAO hours = new BillableHourDAO() {
            @Override public List<BillableHour> findAll() throws SQLException {
                if (failHours) throw new SQLException("Falha técnica confidencial");
                return List.of();
            }
        };
        controller = new HoursController(billing, customers, users, categories, hours, () -> TODAY);
        ServletContext context = proxy(ServletContext.class, (method, args) -> {
            if (method.equals("log")) { loggedErrors.add((Throwable) args[1]); return null; }
            throw new AssertionError("Contexto inesperado: " + method);
        });
        controller.init(new ServletConfig() {
            public String getServletName() { return "hours"; }
            public ServletContext getServletContext() { return context; }
            public String getInitParameter(String name) { return null; }
            public Enumeration<String> getInitParameterNames() { return Collections.emptyEnumeration(); }
        });
        parameters.putAll(Map.of("action", "log", "customerId", "1", "userId", "2",
                "categoryId", "3", "hours", "1.25", "date", "2024-02-09", "note", "Revisão"));
    }

    @Test
    void preservesBothPublicRoutesAndContainerConstructor() {
        assertEquals(Set.of("/hours", "/hours.jsp"),
                Set.of(HoursController.class.getAnnotation(WebServlet.class).urlPatterns()));
        assertNotNull(new HoursController());
    }

    @Test
    void getLoadsPageDataAndForwardsToProtectedView() throws Exception {
        controller.doGet(request, response);
        assertEquals("2024-02-12", attributes.get("currentDate"));
        assertEquals(1, ((List<?>) attributes.get("customers")).size());
        assertEquals(1, ((List<?>) attributes.get("users")).size());
        assertEquals(1, ((List<?>) attributes.get("categories")).size());
        assertEquals(List.of(), attributes.get("recentHours"));
        assertEquals("/WEB-INF/views/hours.jsp", forwardedPath);
        assertEquals(1, forwards);
        assertTrue(registrations.isEmpty());
    }

    @Test
    void postDelegatesParsedEntryExactlyOnce() throws Exception {
        controller.doPost(request, response);
        BillableHour hour = registrations.getFirst();
        assertEquals(1, registrations.size());
        assertEquals(1L, hour.getCustomerId());
        assertEquals(2L, hour.getUserId());
        assertEquals(3L, hour.getCategoryId());
        assertEquals(new BigDecimal("1.25"), hour.getHours());
        assertEquals(new LocalDate(2024, 2, 9), hour.getDateLogged());
        assertEquals("Revisão", hour.getNote());
        assertEquals("success", attributes.get("messageType"));
        assertEquals("UTF-8", encoding);
        assertEquals(1, forwards);
    }

    @Test
    void missingAndBlankDateUseInjectedToday() throws Exception {
        parameters.remove("date");
        controller.doPost(request, response);
        parameters.put("date", " ");
        controller.doPost(request, response);
        assertEquals(List.of(TODAY, TODAY), registrations.stream().map(BillableHour::getDateLogged).toList());
    }

    @Test
    void blankIdsAndHoursReachDomainValidationAsNull() throws Exception {
        parameters.put("customerId", "");
        parameters.remove("userId");
        parameters.put("categoryId", " ");
        parameters.remove("hours");
        controller.doPost(request, response);
        BillableHour hour = registrations.getFirst();
        assertNull(hour.getCustomerId());
        assertNull(hour.getUserId());
        assertNull(hour.getCategoryId());
        assertNull(hour.getHours());
    }

    @Test
    void blankHoursReachDomainValidationAsNull() throws Exception {
        parameters.put("hours", " ");
        controller.doPost(request, response);
        assertNull(registrations.getFirst().getHours());
    }

    @Test
    void weekendWarningIsDisplayedAlongsideSuccess() throws Exception {
        validation = new ValidationResult(List.of(), List.of("Warning: Hours logged on weekend."));
        controller.doPost(request, response);
        assertEquals("success", attributes.get("messageType"));
        assertEquals(validation.warnings(), attributes.get("warnings"));
    }

    @Test
    void validationErrorsAreDisplayedWithoutSuccess() throws Exception {
        validation = new ValidationResult(List.of("Invalid user ID.", "Hours must be greater than zero."), List.of());
        controller.doPost(request, response);
        assertEquals("error", attributes.get("messageType"));
        assertEquals("Validation errors: Invalid user ID. Hours must be greater than zero.", attributes.get("message"));
    }

    @Test
    void malformedIdIsRejectedBeforeServiceCall() throws Exception {
        parameters.put("customerId", "1 OR 1=1");
        assertInvalidInput();
    }

    @Test
    void malformedHoursAreRejectedBeforeServiceCall() throws Exception {
        parameters.put("hours", "abc");
        assertInvalidInput();
    }

    @Test
    void malformedDateIsRejectedBeforeServiceCall() throws Exception {
        parameters.put("date", "2024-02-31");
        assertInvalidInput();
    }

    private void assertInvalidInput() throws Exception {
        controller.doPost(request, response);
        assertEquals("Error logging hours: Invalid input.", attributes.get("message"));
        assertTrue(registrations.isEmpty());
        assertEquals(1, forwards);
    }

    @Test
    void persistenceFailureIsLoggedWithoutExposingTechnicalDetails() throws Exception {
        persistenceFailure = new SQLException("senha e SQL internos");
        controller.doPost(request, response);
        assertEquals("Error logging hours.", attributes.get("message"));
        assertEquals(List.of(persistenceFailure), loggedErrors);
    }

    @Test
    void unknownActionOnlyReloadsPage() throws Exception {
        parameters.put("action", "delete");
        controller.doPost(request, response);
        assertTrue(registrations.isEmpty());
        assertEquals(1, forwards);
    }

    @Test
    void independentLoadingFailuresKeepPageRenderable() throws Exception {
        failCustomers = failUsers = failCategories = failHours = true;
        controller.doGet(request, response);
        assertEquals(true, attributes.get("customerError"));
        assertEquals(true, attributes.get("userError"));
        assertEquals(true, attributes.get("categoryError"));
        assertEquals(List.of(), attributes.get("customers"));
        assertEquals(List.of(), attributes.get("users"));
        assertEquals(List.of(), attributes.get("categories"));
        assertEquals(List.of(), attributes.get("recentHours"));
        assertEquals("Error loading recent hours.", attributes.get("tableError"));
        assertEquals(4, loggedErrors.size());
        assertEquals(1, forwards);
    }

    private RequestDispatcher dispatcher(String path) {
        return new RequestDispatcher() {
            public void forward(ServletRequest req, ServletResponse resp) {
                assertSame(request, req);
                assertSame(response, resp);
                forwardedPath = path;
                forwards++;
            }
            public void include(ServletRequest req, ServletResponse resp) { fail("include inesperado"); }
        };
    }

    @FunctionalInterface
    private interface Invocation { Object invoke(String method, Object[] args); }

    private static <T> T proxy(Class<T> type, Invocation invocation) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> invocation.invoke(method.getName(), args)));
    }
}
