package io.github.honnuanand.lakebase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class LakebaseConfigTest {

    @Test
    void appliesDefaults() {
        LakebaseConfig c = LakebaseConfig.builder()
                .instanceName("inst")
                .user("me@example.com")
                .host("host.db.databricks.com")
                .build();

        assertEquals("inst", c.instanceName());
        assertEquals(5432, c.port());
        assertEquals("databricks_postgres", c.database());
        assertEquals("require", c.sslMode());
        assertFalse(c.readOnly());
        assertEquals(Duration.ofMinutes(5), c.refreshMargin());
        assertEquals("jdbc:postgresql://host.db.databricks.com:5432/databricks_postgres", c.jdbcUrl());
    }

    @Test
    void requiresInstanceName() {
        assertThrows(IllegalArgumentException.class, () -> LakebaseConfig.builder().build());
    }

    @Test
    void jdbcUrlRequiresResolvedHost() {
        LakebaseConfig c = LakebaseConfig.builder().instanceName("inst").build();
        assertFalse(c.hasHost());
        assertThrows(LakebaseException.class, c::jdbcUrl);
    }

    @Test
    void withHostAndUserProduceResolvedCopies() {
        LakebaseConfig base = LakebaseConfig.builder().instanceName("inst").build();
        LakebaseConfig resolved = base.withHost("host.db").withUser("me@example.com");

        assertNull(base.host(), "original config must remain unresolved");
        assertNull(base.user());
        assertEquals("host.db", resolved.host());
        assertEquals("me@example.com", resolved.user());
        assertEquals("inst", resolved.instanceName());
    }

    @Test
    void honorsOverrides() {
        LakebaseConfig c = LakebaseConfig.builder()
                .instanceName("inst")
                .user("u")
                .host("h")
                .port(6432)
                .database("app_db")
                .sslMode("verify-full")
                .readOnly(true)
                .refreshMargin(Duration.ofMinutes(2))
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        assertEquals(6432, c.port());
        assertEquals("app_db", c.database());
        assertEquals("verify-full", c.sslMode());
        assertTrue(c.readOnly());
        assertEquals(Duration.ofMinutes(2), c.refreshMargin());
        assertEquals(Duration.ofSeconds(10), c.connectTimeout());
        assertEquals("jdbc:postgresql://h:6432/app_db", c.jdbcUrl());
    }

    @Test
    void extraPropertiesAreImmutable() {
        LakebaseConfig c = LakebaseConfig.builder()
                .instanceName("inst")
                .property("options", "-c statement_timeout=5000")
                .build();

        assertEquals("-c statement_timeout=5000", c.extraProperties().get("options"));
        assertThrows(UnsupportedOperationException.class, () -> c.extraProperties().put("x", "y"));
    }

    @Test
    void rejectsInvalidPort() {
        assertThrows(IllegalArgumentException.class,
                () -> LakebaseConfig.builder().instanceName("inst").port(0).build());
        assertThrows(IllegalArgumentException.class,
                () -> LakebaseConfig.builder().instanceName("inst").port(70000).build());
    }
}
