package com.incidentplatform;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PostgresMigrationIT {
    @Test
    void v4UpgradeRetainsIncidentsAndProtectsEmergencyJournal() {
        try (var postgres = new PostgreSQLContainer("postgres:18.4-alpine")) {
            postgres.start();
            var source = new DriverManagerDataSource(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            Flyway.configure().dataSource(source).target("4").load().migrate();
            new ResourceDatabasePopulator(new ClassPathResource("fixtures/current.sql")).execute(source);
            var latest = Flyway.configure().dataSource(source).load();
            latest.migrate();
            assertEquals(0, latest.migrate().migrationsExecuted);
            var sql = new JdbcTemplate(source);
            assertEquals(2, sql.queryForObject("select count(*) from incidents", Integer.class));
            String insert = """
                    insert into emergency_grants(id,actor_id,generation,target_type,target_id,action,
                        source_status,service_id,issued_at,expires_at,changed_at,state)
                    values (gen_random_uuid(),103,0,?,401,'CLOSE','OPEN',301,now(),now()+interval '5 min',now(),'ISSUED')
                    """;
            assertThrows(DataIntegrityViolationException.class, () -> sql.update(insert, "SERVICE"));
            sql.update(insert, "INCIDENT");
            sql.update("""
                    insert into emergency_audit_events(grant_id,actor_id,target_type,target_id,action,occurred_at,event,reason)
                    select id,actor_id,target_type,target_id,action,issued_at,'ISSUED','Lead unavailable' from emergency_grants
                    """);
            for (String command : List.of("update emergency_audit_events set reason='revised'",
                    "delete from emergency_audit_events", "truncate emergency_audit_events")) {
                assertThrows(DataIntegrityViolationException.class, () -> sql.execute(command));
            }
        }
    }

    @Test
    void v3UpgradePreservesStatusAndIncidentsAndProtectsServiceTeams() {
        try (var postgres = new PostgreSQLContainer("postgres:18.4-alpine")) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            Flyway.configure().dataSource(dataSource).target("3").load().migrate();
            new ResourceDatabasePopulator(new ClassPathResource("fixtures/current.sql")).execute(dataSource);
            var sql = new JdbcTemplate(dataSource);
            var before = sql.queryForList("select id, title, description, status, created_at from services order by id");
            var latest = Flyway.configure().dataSource(dataSource).load();
            latest.migrate();
            assertEquals(0, latest.migrate().migrationsExecuted);
            assertEquals(before, sql.queryForList("select id, title, description, status, created_at from services order by id"));
            assertEquals(2, sql.queryForObject("select count(*) from services where owner_team_id is null", Integer.class));
            assertEquals(301L, sql.queryForObject("select service_id from incidents where id=401", Long.class));
            assertEquals(0, sql.queryForObject("select count(*) from service_support_teams", Integer.class));

            sql.update("update services set owner_team_id=201 where id=302");
            sql.update("insert into service_support_teams values (302,202), (302,203)");
            for (String command : List.of(
                    "insert into service_support_teams values (302,202)",
                    "insert into service_support_teams values (302,999)",
                    "insert into service_support_teams values (999,201)",
                    "update services set owner_team_id=999 where id=301",
                    "delete from teams where id=201",
                    "delete from teams where id=202")) {
                assertThrows(DataIntegrityViolationException.class, () -> sql.update(command));
            }
            sql.update("delete from services where id=302");
            assertEquals(0, sql.queryForObject("select count(*) from service_support_teams", Integer.class));
            assertEquals(3, sql.queryForObject("select count(*) from teams", Integer.class));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void populatedSchemasUpgradeWithoutLosingLegacyRows(int version) {
        try (var postgres = new PostgreSQLContainer("postgres:18.4-alpine")) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            var previous = Flyway.configure().dataSource(dataSource).target(Integer.toString(version)).load();
            assertEquals(version, previous.migrate().migrationsExecuted);
            new ResourceDatabasePopulator(new ClassPathResource("fixtures/v1.sql")).execute(dataSource);

            var sql = new JdbcTemplate(dataSource);
            if (version == 2) {
                sql.update("UPDATE users SET account_state='INACTIVE', session_generation=4 WHERE id=105");
            }
            var pairs = sql.queryForList("SELECT user_id, team_id FROM user_teams ORDER BY user_id, team_id");
            assertEquals(5, pairs.size());
            var latest = Flyway.configure().dataSource(dataSource).load();
            latest.migrate();
            latest.validate();
            assertEquals(0, latest.info().pending().length);
            assertEquals(0, latest.migrate().migrationsExecuted);

            assertEquals(pairs, sql.queryForList("SELECT user_id, team_id FROM user_teams ORDER BY user_id, team_id"));
            assertEquals(5, sql.queryForObject("SELECT count(*) FROM user_teams WHERE team_role='OBSERVER' "
                    + "AND changed_at IS NOT NULL AND changed_by IS NULL", Integer.class));
            assertEquals(List.of(103L), sql.queryForList("SELECT id FROM users WHERE platform_role='ADMIN'", Long.class));
            assertEquals(5, sql.queryForObject("SELECT count(*) FROM users WHERE platform_role='USER'", Integer.class));
            if (version == 2) {
                assertEquals(1, sql.queryForObject("SELECT count(*) FROM users WHERE id=105 "
                        + "AND account_state='INACTIVE' AND session_generation=4", Integer.class));
            }
            for (String command : List.of(
                    "INSERT INTO user_teams(user_id,team_id,team_role) VALUES (102,201,'RESPONDER')",
                    "INSERT INTO user_teams(user_id,team_id,team_role) VALUES (999,201,'OBSERVER')",
                    "INSERT INTO user_teams(user_id,team_id,team_role) VALUES (102,999,'OBSERVER')",
                    "INSERT INTO user_teams(user_id,team_id) VALUES (101,201)",
                    "UPDATE user_teams SET team_role='ADMIN'",
                    "UPDATE users SET platform_role='TEAM_LEAD'")) {
                assertThrows(DataIntegrityViolationException.class, () -> sql.update(command));
            }
            assertEquals(version == 1 ? 6 : 5, sql.queryForObject(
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
