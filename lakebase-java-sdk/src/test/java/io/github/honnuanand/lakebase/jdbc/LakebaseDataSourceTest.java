package io.github.honnuanand.lakebase.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.honnuanand.lakebase.LakebaseConfig;
import io.github.honnuanand.lakebase.LakebaseException;
import io.github.honnuanand.lakebase.auth.StaticCredentialProvider;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Properties;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class LakebaseDataSourceTest {

    private static LakebaseConfig resolvedConfig() {
        return LakebaseConfig.builder()
                .instanceName("inst")
                .host("host.db.databricks.com")
                .user("me@example.com")
                .applicationName("my-app")
                .connectTimeout(java.time.Duration.ofSeconds(7))
                .property("options", "-c statement_timeout=1000")
                .build();
    }

    @Test
    void buildsJdbcUrlAndBaseProperties() {
        LakebaseDataSource ds = new LakebaseDataSource(resolvedConfig(), new StaticCredentialProvider("tok"));

        assertEquals("jdbc:postgresql://host.db.databricks.com:5432/databricks_postgres", ds.getJdbcUrl());

        Properties p = ds.copyOfBaseProperties();
        assertEquals("me@example.com", p.getProperty("user"));
        assertEquals("require", p.getProperty("sslmode"));
        assertEquals("my-app", p.getProperty("ApplicationName"));
        assertEquals("7", p.getProperty("connectTimeout"));
        assertEquals("-c statement_timeout=1000", p.getProperty("options"));
        // The password is injected per-connection, never stored in the base properties.
        assertNull(p.getProperty("password"));
    }

    @Test
    void requiresResolvedHost() {
        LakebaseConfig noHost = LakebaseConfig.builder().instanceName("inst").user("u").build();
        assertThrows(LakebaseException.class,
                () -> new LakebaseDataSource(noHost, new StaticCredentialProvider("t")));
    }

    @Test
    void requiresUser() {
        LakebaseConfig noUser = LakebaseConfig.builder().instanceName("inst").host("h").build();
        assertThrows(LakebaseException.class,
                () -> new LakebaseDataSource(noUser, new StaticCredentialProvider("t")));
    }

    @Test
    void unwrapDelegatesByType() throws SQLException {
        LakebaseDataSource ds = new LakebaseDataSource(resolvedConfig(), new StaticCredentialProvider("t"));
        assertTrue(ds.isWrapperFor(DataSource.class));
        assertSame(ds, ds.unwrap(LakebaseDataSource.class));
        assertThrows(SQLException.class, () -> ds.unwrap(String.class));
    }

    @Test
    void parentLoggerIsUnsupported() {
        LakebaseDataSource ds = new LakebaseDataSource(resolvedConfig(), new StaticCredentialProvider("t"));
        assertThrows(SQLFeatureNotSupportedException.class, ds::getParentLogger);
    }
}
