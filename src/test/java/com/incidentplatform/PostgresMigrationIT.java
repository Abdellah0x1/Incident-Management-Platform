package com.incidentplatform;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.*;

class PostgresMigrationIT {

    @Test
    void populatedV1UpgradesWithoutLosingLegacyRows() {
        try (var postgres = new PostgreSQLContainer("postgres:18.4-alpine")) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            var v1 = Flyway.configure().dataSource(dataSource).target("1").load();
            assertEquals(1, v1.migrate().migrationsExecuted);
            new ResourceDatabasePopulator(new ClassPathResource("fixtures/v1.sql")).execute(dataSource);

            // Keep this fixture at V1 as later PRs add migrations.
            var latest = Flyway.configure().dataSource(dataSource).load();
            latest.migrate();
            latest.validate();
            assertEquals(0, latest.info().pending().length);
            assertEquals(0, latest.migrate().migrationsExecuted);

            var sql = new JdbcTemplate(dataSource);
            assertEquals(6, sql.queryForObject("SELECT count(*) FROM users", Integer.class));
            assertEquals(6, sql.queryForObject(
                    "SELECT count(*) FROM users WHERE account_state = 'ACTIVE' AND session_generation = 0", Integer.class));
            assertThrows(DataIntegrityViolationException.class, () ->
                    sql.update("UPDATE users SET account_state = 'UNKNOWN' WHERE id = 101"));
            assertThrows(DataIntegrityViolationException.class, () ->
                    sql.update("UPDATE users SET session_generation = -1 WHERE id = 101"));
            assertEquals(2, sql.queryForObject("SELECT count(*) FROM user_teams WHERE user_id = 102", Integer.class));
            assertEquals(0, sql.queryForObject("SELECT count(*) FROM user_teams WHERE user_id = 104", Integer.class));
            assertNull(sql.queryForObject("SELECT service_id FROM incidents WHERE id = 402", Long.class));
            assertEquals("Private investigation note", sql.queryForObject(
                    "SELECT content FROM comments WHERE incident_id = 401 AND author_id = 102", String.class));
            assertEquals("fixtures/trace", sql.queryForObject(
                    "SELECT file_url FROM attachments WHERE incident_id = 401 AND uploaded_by = 102", String.class));
        }
    }
}
