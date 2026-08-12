package io.github.honnuanand.lakebase.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.zaxxer.hikari.HikariDataSource;
import io.github.honnuanand.lakebase.LakebaseConfig;
import io.github.honnuanand.lakebase.auth.StaticCredentialProvider;
import org.junit.jupiter.api.Test;

class HikariLakebaseDataSourceFactoryTest {

    private static LakebaseConfig resolvedConfig() {
        return LakebaseConfig.builder()
                .instanceName("inst")
                .host("host.db.databricks.com")
                .user("me@example.com")
                .build();
    }

    // Keep the pool from eagerly opening a (real) connection during construction.
    private static void noEagerConnect(com.zaxxer.hikari.HikariConfig h) {
        h.setInitializationFailTimeout(-1);
        h.setMinimumIdle(0);
        h.setConnectionTimeout(250);
    }

    @Test
    void createsPoolWithSensibleDefaults() {
        try (HikariDataSource pool = HikariLakebaseDataSourceFactory.create(
                resolvedConfig(), new StaticCredentialProvider("tok"),
                HikariLakebaseDataSourceFactoryTest::noEagerConnect)) {

            assertEquals("lakebase-inst", pool.getPoolName());
            assertEquals(HikariLakebaseDataSourceFactory.DEFAULT_MAX_LIFETIME.toMillis(), pool.getMaxLifetime());
        }
    }

    @Test
    void customizerCanOverridePoolSettings() {
        try (HikariDataSource pool = HikariLakebaseDataSourceFactory.create(
                resolvedConfig(), new StaticCredentialProvider("tok"), h -> {
                    noEagerConnect(h);
                    h.setMaxLifetime(60_000);
                    h.setMaximumPoolSize(3);
                })) {

            assertEquals(60_000, pool.getMaxLifetime());
            assertEquals(3, pool.getMaximumPoolSize());
        }
    }
}
