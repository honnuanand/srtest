package io.github.honnuanand.lakebase.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * An immutable Lakebase database credential: a short-lived OAuth token plus its
 * expiry.
 *
 * <p>The {@code token} is used directly as the PostgreSQL password when opening a
 * JDBC connection to a Lakebase instance. Lakebase OAuth tokens are valid for
 * roughly 60 minutes and expiry is enforced only at login time, so a connection
 * that authenticated successfully keeps working even after the token expires.
 *
 * @param token     the OAuth token to use as the Postgres password
 * @param expiresAt the instant at which the token stops being accepted at login
 */
public record LakebaseCredentials(String token, Instant expiresAt) {

    public LakebaseCredentials {
        Objects.requireNonNull(token, "token");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }

    /**
     * Returns {@code true} if the token is still safely usable for a new login,
     * i.e. it will not expire within {@code margin} of now.
     *
     * @param margin safety window kept before the real expiry (e.g. 5 minutes)
     */
    public boolean isFresh(Duration margin) {
        Objects.requireNonNull(margin, "margin");
        return Instant.now().isBefore(expiresAt.minus(margin));
    }
}
