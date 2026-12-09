package com.example.homework.notification.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

class DispatchMigrationIntegrationTest {

    @Test
    void migratesAnEmptyDatabase() throws Exception {
        var dataSource = newDatabase();
        try (var connection = dataSource.getConnection()) {
            Flyway flyway = Flyway.configure().dataSource(dataSource).load();
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(2);
            var repository = new DispatchRepository(new JdbcTemplate(dataSource));

            assertThat(repository.getHistory()).isEmpty();
            assertThat(repository.getFailureCount()).isZero();
            long id = repository.openDispatch("SMS", "recipient", "hello", repository.getFailureCount());
            assertThat(id).isEqualTo(1);
            assertThat(repository.findById(id).dispatchCount()).isEqualTo(1);
        }
    }

    @Test
    void baselinesLegacyHistoryAndContinuesFromExistingCounters() throws Exception {
        var dataSource = newDatabase();
        try (var connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection,
                    new ClassPathResource("db/migration/V1__create_notification_history.sql"));
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            jdbc.update("""
                    insert into ntf_tx (id, tp, tgt, pld, st, fc, dc, bl, lm, crt, upd)
                    values
                        (10, 'SMS', 'recipient', 'old payload', 'S', 0, 40, 'N', 'SENT',
                            timestamp '2026-01-01 10:00:00', timestamp '2026-01-01 10:00:01'),
                        (25, 'EMAIL', 'other recipient', 'failed payload', 'E', 2, 39, 'N', 'SMTP Timeout',
                            timestamp '2026-01-01 10:00:02', timestamp '2026-01-01 10:00:03')
                    """);
            String readHistory = """
                    select id, tp, tgt, cast(pld as varchar) as payload, st, fc, dc, bl, lm, crt, upd
                    from ntf_tx order by id
                    """;
            var originalRows = jdbc.queryForList(readHistory);
            Flyway flyway = Flyway.configure().dataSource(dataSource).baselineVersion("1").load();

            assertThatThrownBy(flyway::migrate).isInstanceOf(FlywayException.class);
            flyway.baseline();
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(jdbc.queryForList(readHistory)).isEqualTo(originalRows);
            assertThat(jdbc.queryForList("""
                    select column_name from information_schema.index_columns
                    where table_name = 'NTF_TX' and index_name = 'IX_NTF_TX_TGT_CRT'
                    order by ordinal_position
                    """, String.class)).containsExactly("TGT", "CRT");

            var repository = new DispatchRepository(jdbc);
            assertThat(repository.getFailureCount()).isEqualTo(2);
            long id = repository.openDispatch("PUSH", "new recipient", "hello", repository.getFailureCount());
            assertThat(id).isEqualTo(26);
            assertThat(repository.findById(id).dispatchCount()).isEqualTo(41);
            assertThat(repository.findById(id).failureCount()).isEqualTo(2);
            assertThat(flyway.migrate().migrationsExecuted).isZero();
        }
    }

    private DriverManagerDataSource newDatabase() {
        return new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL", "sa", "");
    }
}
