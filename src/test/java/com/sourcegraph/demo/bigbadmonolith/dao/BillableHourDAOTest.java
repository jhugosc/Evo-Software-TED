package com.sourcegraph.demo.bigbadmonolith.dao;

import com.sourcegraph.demo.bigbadmonolith.entity.BillableHour;
import org.joda.time.LocalDate;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BillableHourDAOTest {
    private static final String DERBY_HOME = "derby.system.home";
    private static final LocalDate SHARED_DATE = new LocalDate(2024, 2, 5);
    private static final Instant CREATED_AT = Instant.parse("2024-02-06T15:45:30Z");
    private static final BigDecimal SHARED_HOURS = new BigDecimal("2.75");
    private static final String SHARED_NOTE = "Planejamento da entrega";

    @TempDir
    static Path derbyHome;

    private static String previousDerbyHome;
    private static Path databasePath;
    private static long customerId;
    private static long userId;
    private static long categoryId;
    private static long customerWithoutHours;
    private static long userWithoutHours;
    private static long customerOnlyHourId;
    private static long userOnlyHourId;
    private static long sharedHourId;

    private final BillableHourDAO dao = new BillableHourDAO();

    @BeforeAll
    static void createDatabaseAndFixtures() throws SQLException {
        // Na contingência, o Derby resolve o caminho relativo da URL JDBC a partir deste diretório.
        previousDerbyHome = System.setProperty(DERBY_HOME, derbyHome.toAbsolutePath().toString());
        databasePath = derbyHome.resolve("data").resolve("bigbadmonolith").toAbsolutePath();

        assertFalse(LibertyConnectionManager.isLibertyDataSourceAvailable(),
                "O teste deve usar a contingência local, fora do DataSource do Liberty");

        try (Connection conn = LibertyConnectionManager.getConnection()) {
            assertTrue(Files.isRegularFile(databasePath.resolve("service.properties")),
                    "O Derby deve criar o banco dentro do diretório temporário antes da carga");
            System.out.println("Banco Derby de teste em " + databasePath);

            customerId = insertCustomer(conn, "Cliente principal", "principal@example.test");
            long otherCustomerId = insertCustomer(conn, "Outro cliente", "outro@example.test");
            customerWithoutHours = insertCustomer(conn, "Cliente sem horas", "sem-horas@example.test");

            long otherUserId = insertUser(conn, "outro-usuario@example.test", "Outro usuário");
            userId = insertUser(conn, "principal-usuario@example.test", "Usuário principal");
            userWithoutHours = insertUser(conn, "usuario-sem-horas@example.test", "Usuário sem horas");

            categoryId = insert(conn, "INSERT INTO billing_categories (name, hourly_rate) VALUES (?, ?)",
                    "Consultoria", new BigDecimal("120.00"));

            // Cada busca tem um lançamento mais antigo inserido primeiro para distinguir a ordenação por data da ordem de inserção.
            customerOnlyHourId = insertHour(conn, customerId, otherUserId,
                    new LocalDate(2024, 1, 10), new BigDecimal("1.50"), "Revisão");
            userOnlyHourId = insertHour(conn, otherCustomerId, userId,
                    new LocalDate(2024, 1, 20), new BigDecimal("3.25"), "Análise");
            sharedHourId = insertHour(conn, customerId, userId, SHARED_DATE, SHARED_HOURS, SHARED_NOTE);
            insertHour(conn, otherCustomerId, otherUserId,
                    new LocalDate(2024, 3, 1), new BigDecimal("4.00"), "Outro lançamento");
        }
    }

    @AfterAll
    static void shutDownTestDatabase() {
        try {
            if (databasePath != null && Files.isRegularFile(databasePath.resolve("service.properties"))) {
                // Encerra o Derby no processo de testes para liberar derby.log no Windows.
                SQLException shutdown = assertThrows(SQLException.class,
                        () -> DriverManager.getConnection("jdbc:derby:;shutdown=true"));
                assertEquals("XJ015", shutdown.getSQLState(), "Encerramento do Derby no processo de testes");
            }
        } finally {
            if (previousDerbyHome == null) {
                System.clearProperty(DERBY_HOME);
            } else {
                System.setProperty(DERBY_HOME, previousDerbyHome);
            }
        }
    }

    @Test
    void findsOnlyHoursForCustomerInDescendingDateOrder() throws SQLException {
        List<BillableHour> result = dao.findByCustomerId(customerId);

        assertEquals(List.of(sharedHourId, customerOnlyHourId), result.stream().map(BillableHour::getId).toList());
    }

    @Test
    void findsOnlyHoursForUserInDescendingDateOrder() throws SQLException {
        List<BillableHour> result = dao.findByUserId(userId);

        assertEquals(List.of(sharedHourId, userOnlyHourId), result.stream().map(BillableHour::getId).toList());
    }

    @Test
    void returnsEmptyListForCustomerWithoutHours() throws SQLException {
        assertTrue(dao.findByCustomerId(customerWithoutHours).isEmpty());
    }

    @Test
    void returnsEmptyListForUserWithoutHours() throws SQLException {
        assertTrue(dao.findByUserId(userWithoutHours).isEmpty());
    }

    @Test
    void mapsAllBillableHourAttributes() throws SQLException {
        BillableHour hour = dao.findByUserId(userId).stream()
                .filter(result -> result.getId().equals(sharedHourId))
                .findFirst()
                .orElseThrow();

        assertAll(
                () -> assertEquals(sharedHourId, hour.getId(), "id"),
                () -> assertEquals(customerId, hour.getCustomerId(), "customer_id"),
                () -> assertEquals(userId, hour.getUserId(), "user_id"),
                () -> assertEquals(categoryId, hour.getCategoryId(), "category_id"),
                () -> assertEquals(SHARED_HOURS, hour.getHours(), "hours"),
                () -> assertEquals(SHARED_NOTE, hour.getNote(), "note"),
                () -> assertEquals(SHARED_DATE, hour.getDateLogged(), "date_logged"),
                () -> assertEquals(CREATED_AT.toEpochMilli(), hour.getCreatedAt().getMillis(), "created_at")
        );
    }

    private static long insertCustomer(Connection conn, String name, String email) throws SQLException {
        return insert(conn, "INSERT INTO customers (name, email, created_at) VALUES (?, ?, ?)",
                name, email, Timestamp.from(CREATED_AT));
    }

    private static long insertUser(Connection conn, String email, String name) throws SQLException {
        return insert(conn, "INSERT INTO users (email, name) VALUES (?, ?)", email, name);
    }

    private static long insertHour(Connection conn, long customer, long user, LocalDate date,
                                   BigDecimal hours, String note) throws SQLException {
        return insert(conn, """
                INSERT INTO billable_hours (customer_id, user_id, category_id, hours, note, date_logged, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, customer, user, categoryId, hours, note, Date.valueOf(date.toString()), Timestamp.from(CREATED_AT));
    }

    private static long insert(Connection conn, String sql, Object... values) throws SQLException {
        try (var stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            for (int index = 0; index < values.length; index++) {
                stmt.setObject(index + 1, values[index]);
            }
            assertEquals(1, stmt.executeUpdate());
            try (ResultSet keys = stmt.getGeneratedKeys()) {
                assertTrue(keys.next(), "O Derby deve gerar um ID para o registro de teste");
                return keys.getLong(1);
            }
        }
    }
}
