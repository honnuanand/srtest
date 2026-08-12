package io.github.honnuanand.lakebase.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * A {@link LakebaseCredentialProvider} that always returns the same, caller-supplied
 * token.
 *
 * <p>Useful when a token has already been minted elsewhere (for example by the
 * Databricks CLI, {@code databricks auth token}, or a Databricks App's injected
 * {@code PGPASSWORD}), and in unit tests where reaching the Databricks control
 * plane is undesirable. Because the token is never refreshed, this is not
 * appropriate for long-lived connection pools that must survive past the token's
 * ~60 minute lifetime.
 */
public final class StaticCredentialProvider implements LakebaseCredentialProvider {

    private final LakebaseCredentials credentials;

    /**
     * Wraps a token that expires at the given instant.
     */
    public StaticCredentialProvider(String token, Instant expiresAt) {
        this.credentials = new LakebaseCredentials(token, expiresAt);
    }

    /**
     * Wraps a token, assuming the default Lakebase lifetime of 60 minutes from now.
     */
    public StaticCredentialProvider(String token) {
        this(Objects.requireNonNull(token, "token"), Instant.now().plus(Duration.ofMinutes(60)));
    }

    @Override
    public LakebaseCredentials getCredentials() {
        return credentials;
    }
}
