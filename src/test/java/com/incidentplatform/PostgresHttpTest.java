package com.incidentplatform;

import com.incidentplatform.incident.storage.FileStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;

@Testcontainers
@SpringBootTest(properties = {"spring.jpa.properties.hibernate.generate_statistics=true",
        "logging.level.org.hibernate.stat=OFF", "logging.level.org.hibernate.orm.stat=OFF"},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DirtiesContext
@Sql(statements = "TRUNCATE users, teams, services, sla_rules RESTART IDENTITY CASCADE")
@Sql({"/fixtures/current.sql", "/fixtures/sla-rules.sql"})
abstract class PostgresHttpTest {
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final String COOKIE = "jwtCookie";

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.4-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.url", postgres::getJdbcUrl);
        registry.add("spring.flyway.user", postgres::getUsername);
        registry.add("spring.flyway.password", postgres::getPassword);
    }

    @MockitoBean FileStorageService storage;
    @Autowired JdbcTemplate sql;
    private RestTestClient client;

    @BeforeEach
    void setup(@LocalServerPort int port, @Autowired PasswordEncoder encoder) {
        sql.update("update users set password = ?", encoder.encode(PASSWORD));
        client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port + "/api").build();
    }

    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;

    // Hold the target row until PostgreSQL confirms both HTTP requests are waiting, in order.
    List<Integer> queueOnTeam(int teamId, Callable<Integer> first, Callable<Integer> second) throws Exception {
        return queueOnRow("select id from teams where id=? for update", teamId, first, second);
    }

    List<Integer> queueOnRow(String lockSql, long id, Callable<Integer> first, Callable<Integer> second) throws Exception {
        try (var pool = Executors.newFixedThreadPool(2);
             var connection = sql.getDataSource().getConnection();
             var lock = connection.prepareStatement(lockSql)) {
            connection.setAutoCommit(false);
            lock.setLong(1, id);
            lock.execute();
            var a = pool.submit(first);
            waitForBlockedTransactions(1);
            var b = pool.submit(second);
            waitForBlockedTransactions(2);
            connection.commit();
            return List.of(a.get(25, TimeUnit.SECONDS), b.get(25, TimeUnit.SECONDS));
        }
    }

    private void waitForBlockedTransactions(int count) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (number("select count(*) from pg_stat_activity where datname=current_database() and wait_event_type='Lock'") < count) {
            if (System.nanoTime() > deadline) {
                fail("Expected " + count + " requests waiting on the target row");
            }
            Thread.sleep(25);
        }
    }

    int number(String query) {
        return sql.queryForObject(query, Integer.class);
    }

    int status(RestTestClient.ResponseSpec response) {
        return response.returnResult().getStatus().value();
    }

    private RestTestClient.ResponseSpec signIn(String username) {
        return client.post().uri("/auth/login").contentType(APPLICATION_JSON)
                .body(Map.of("email", username + "@example.test", "password", PASSWORD)).exchange();
    }

    RestTestClient login(String username) {
        return authenticated(signIn(username).expectStatus().isOk());
    }

    private String sessionCookie(RestTestClient.ResponseSpec response) {
        var cookie = response.returnResult().getResponseCookies().getFirst(COOKIE);
        assertNotNull(cookie);
        return cookie.getValue();
    }

    private RestTestClient authenticated(RestTestClient.ResponseSpec response) {
        return client.mutate().defaultCookie(COOKIE, sessionCookie(response)).build();
    }
}
