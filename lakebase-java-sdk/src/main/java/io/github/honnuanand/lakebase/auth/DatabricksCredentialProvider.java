package io.github.honnuanand.lakebase.auth;

import com.databricks.sdk.WorkspaceClient;
import com.databricks.sdk.service.database.DatabaseAPI;
import com.databricks.sdk.service.database.DatabaseCredential;
import com.databricks.sdk.service.database.GenerateDatabaseCredentialRequest;
import io.github.honnuanand.lakebase.LakebaseException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Production {@link LakebaseCredentialProvider} backed by the Databricks SDK for Java.
 *
 * <p>Each refresh calls {@code WorkspaceClient.database().generateDatabaseCredential(...)},
 * which mints a short-lived (~60 minute) OAuth token scoped to a Lakebase instance.
 * The workspace-level authentication used to make that call is whatever the supplied
 * {@link WorkspaceClient} / {@link DatabaseAPI} is configured with (PAT, OAuth
 * user-to-machine, or OAuth machine-to-machine service principal), so this class
 * does not concern itself with workspace credentials — only with turning them into
 * a Postgres password.
 *
 * <p>Tokens are cached and reused until they are within {@code refreshMargin} of
 * expiry, at which point the next caller triggers a single synchronized refresh.
 * The class is thread-safe and is designed to be shared by a connection pool.
 */
public final class DatabricksCredentialProvider implements LakebaseCredentialProvider {

    private static final Logger log = LoggerFactory.getLogger(DatabricksCredentialProvider.class);

    /** Refresh once the cached token is within this long of expiring. */
    public static final Duration DEFAULT_REFRESH_MARGIN = Duration.ofMinutes(5);

    /** Fallback lifetime assumed when the server does not return a parseable expiry. */
    private static final Duration ASSUMED_TTL = Duration.ofMinutes(60);

    private final DatabaseAPI databaseApi;
    private final String instanceName;
    private final Duration refreshMargin;

    private final Object lock = new Object();
    private volatile LakebaseCredentials cached;

    public DatabricksCredentialProvider(DatabaseAPI databaseApi, String instanceName, Duration refreshMargin) {
        this.databaseApi = Objects.requireNonNull(databaseApi, "databaseApi");
        this.instanceName = requireText(instanceName, "instanceName");
        this.refreshMargin = refreshMargin == null ? DEFAULT_REFRESH_MARGIN : refreshMargin;
    }

    public DatabricksCredentialProvider(DatabaseAPI databaseApi, String instanceName) {
        this(databaseApi, instanceName, DEFAULT_REFRESH_MARGIN);
    }

    public DatabricksCredentialProvider(WorkspaceClient workspaceClient, String instanceName) {
        this(Objects.requireNonNull(workspaceClient, "workspaceClient").database(), instanceName);
    }

    @Override
    public LakebaseCredentials getCredentials() {
        LakebaseCredentials current = cached;
        if (current != null && current.isFresh(refreshMargin)) {
            return current;
        }
        synchronized (lock) {
            // Re-check: another thread may have refreshed while we waited on the lock.
            if (cached != null && cached.isFresh(refreshMargin)) {
                return cached;
            }
            cached = generate();
            return cached;
        }
    }

    /**
     * Forces a fresh credential to be minted, ignoring any cached value. Rarely
     * needed directly — {@link #getCredentials()} refreshes on its own — but useful
     * to proactively rotate after an authentication error.
     */
    public LakebaseCredentials refresh() {
        synchronized (lock) {
            cached = generate();
            return cached;
        }
    }

    private LakebaseCredentials generate() {
        String requestId = UUID.randomUUID().toString();
        try {
            DatabaseCredential credential = databaseApi.generateDatabaseCredential(
                    new GenerateDatabaseCredentialRequest()
                            .setRequestId(requestId)
                            .setInstanceNames(List.of(instanceName)));
            String token = credential.getToken();
            if (token == null || token.isEmpty()) {
                throw new LakebaseException(
                        "Databricks returned an empty database credential for instance '" + instanceName + "'");
            }
            Instant expiresAt = parseExpiration(credential.getExpirationTime());
            log.debug("Generated Lakebase credential for instance '{}' (expires {})", instanceName, expiresAt);
            return new LakebaseCredentials(token, expiresAt);
        } catch (LakebaseException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new LakebaseException(
                    "Failed to generate Lakebase database credential for instance '" + instanceName + "'", e);
        }
    }

    /**
     * Parses the RFC 3339 / ISO-8601 expiry string returned by the API. Tolerates a
     * plain {@code Z} instant or an explicit offset, and degrades gracefully to an
     * assumed 60 minute lifetime if the value is missing or unparseable.
     */
    static Instant parseExpiration(String value) {
        if (value == null || value.isBlank()) {
            return Instant.now().plus(ASSUMED_TTL);
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            // Not a plain instant; try an offset date-time below.
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ignored) {
            log.warn("Could not parse Lakebase credential expiration '{}'; assuming {} minutes",
                    value, ASSUMED_TTL.toMinutes());
            return Instant.now().plus(ASSUMED_TTL);
        }
    }

    public String getInstanceName() {
        return instanceName;
    }

    public Duration getRefreshMargin() {
        return refreshMargin;
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be null or blank");
        }
        return value;
    }
}
