package io.github.honnuanand.lakebase.auth;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class LakebaseCredentialsTest {

    @Test
    void freshWhenFarFromExpiry() {
        LakebaseCredentials c = new LakebaseCredentials("tok", Instant.now().plus(Duration.ofMinutes(60)));
        assertTrue(c.isFresh(Duration.ofMinutes(5)));
    }

    @Test
    void staleWhenWithinMargin() {
        LakebaseCredentials c = new LakebaseCredentials("tok", Instant.now().plus(Duration.ofMinutes(2)));
        assertFalse(c.isFresh(Duration.ofMinutes(5)));
    }

    @Test
    void staleWhenExpired() {
        LakebaseCredentials c = new LakebaseCredentials("tok", Instant.now().minus(Duration.ofSeconds(1)));
        assertFalse(c.isFresh(Duration.ZERO));
    }

    @Test
    void rejectsNulls() {
        assertThrows(NullPointerException.class, () -> new LakebaseCredentials(null, Instant.now()));
        assertThrows(NullPointerException.class, () -> new LakebaseCredentials("tok", null));
    }
}
