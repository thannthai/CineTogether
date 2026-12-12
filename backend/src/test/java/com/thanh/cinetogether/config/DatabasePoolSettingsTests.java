package com.thanh.cinetogether.config;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.zaxxer.hikari.HikariDataSource;

/**
 * The pool must fail fast when the database does not answer (a caller waits seconds, not half a minute, and the platform's checks are not
 * kept waiting), and must not keep connections that the hosted database's pooler has cut while they were idle.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class DatabasePoolSettingsTests {

    @Autowired
    private DataSource dataSource;

    @Test
    void aCallerWaitsAtMostAFewSecondsForAConnection() throws Exception {
        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);

        assertThat(pool.getConnectionTimeout()).isBetween(1_000L, 10_000L);
    }

    @Test
    void connectionsAreRenewedAndKeptAliveBeforeAPoolerCouldCutThem() throws Exception {
        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);

        assertThat(pool.getMaxLifetime()).isLessThanOrEqualTo(600_000L);
        assertThat(pool.getKeepaliveTime()).isBetween(30_000L, pool.getMaxLifetime() - 1);
    }

}
