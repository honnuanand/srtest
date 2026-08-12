package io.github.honnuanand.lakebase;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable connection configuration for a single Lakebase database.
 *
 * <p>A config identifies <em>which</em> Lakebase instance to talk to
 * ({@link #instanceName()}), <em>how</em> to reach it ({@link #host()},
 * {@link #port()}, {@link #database()}, {@link #sslMode()}) and <em>who</em> is
 * connecting ({@link #user()} — a Databricks identity used as the Postgres role).
 *
 * <p>{@code host} is optional: when it is left unset, {@code LakebaseClient} resolves
 * it from the instance's {@code read_write_dns} (or {@code read_only_dns} when
 * {@link #readOnly()} is true) via the Databricks API. Instances default to the
 * {@code databricks_postgres} database and port {@code 5432}.
 *
 * <p>Build instances with the fluent {@link Builder}:
 * <pre>{@code
 * LakebaseConfig config = LakebaseConfig.builder()
 *         .instanceName("my-lakebase")
 *         .user("me@example.com")          // service principals use the application id
 *         .database("databricks_postgres")
 *         .build();
 * }</pre>
 */
public final class LakebaseConfig {

    /** Default Postgres database provisioned with every Lakebase instance. */
    public static final String DEFAULT_DATABASE = "databricks_postgres";
    /** Default Postgres port. */
    public static final int DEFAULT_PORT = 5432;
    /** Default TLS mode. Lakebase requires TLS. */
    public static final String DEFAULT_SSL_MODE = "require";
    /** Default window kept before a token's expiry when deciding to refresh. */
    public static final Duration DEFAULT_REFRESH_MARGIN = Duration.ofMinutes(5);

    private final String instanceName;
    private final String host;
    private final int port;
    private final String database;
    private final String user;
    private final String sslMode;
    private final boolean readOnly;
    private final Duration refreshMargin;
    private final Duration connectTimeout;
    private final String applicationName;
    private final Map<String, String> extraProperties;

    private LakebaseConfig(Builder b) {
        this.instanceName = requireText(b.instanceName, "instanceName");
        this.host = blankToNull(b.host);
        this.port = b.port;
        this.database = requireText(b.database, "database");
        this.user = blankToNull(b.user);
        this.sslMode = requireText(b.sslMode, "sslMode");
        this.readOnly = b.readOnly;
        this.refreshMargin = b.refreshMargin == null ? DEFAULT_REFRESH_MARGIN : b.refreshMargin;
        this.connectTimeout = b.connectTimeout;
        this.applicationName = blankToNull(b.applicationName);
        this.extraProperties = Collections.unmodifiableMap(new LinkedHashMap<>(b.extraProperties));
        if (this.port < 1 || this.port > 65535) {
            throw new IllegalArgumentException("port must be between 1 and 65535, was " + this.port);
        }
    }

    /** The Databricks Lakebase database instance name. */
    public String instanceName() {
        return instanceName;
    }

    /** The Postgres host (read/write or read-only DNS), or {@code null} if unresolved. */
    public String host() {
        return host;
    }

    public int port() {
        return port;
    }

    public String database() {
        return database;
    }

    /** The Databricks identity used as the Postgres role, or {@code null} if unresolved. */
    public String user() {
        return user;
    }

    public String sslMode() {
        return sslMode;
    }

    public boolean readOnly() {
        return readOnly;
    }

    public Duration refreshMargin() {
        return refreshMargin;
    }

    /** Optional TCP/login connect timeout, or {@code null} for the driver default. */
    public Duration connectTimeout() {
        return connectTimeout;
    }

    /** Optional value for the Postgres {@code ApplicationName} property. */
    public String applicationName() {
        return applicationName;
    }

    /** Additional PostgreSQL JDBC connection properties, applied last. */
    public Map<String, String> extraProperties() {
        return extraProperties;
    }

    /** Whether {@link #host()} has been resolved to a concrete DNS name. */
    public boolean hasHost() {
        return host != null;
    }

    /**
     * The JDBC URL for this config: {@code jdbc:postgresql://host:port/database}.
     * All authentication and TLS settings are supplied as connection properties
     * rather than URL parameters.
     *
     * @throws LakebaseException if the host has not been resolved yet
     */
    public String jdbcUrl() {
        if (host == null) {
            throw new LakebaseException(
                    "host is not set for instance '" + instanceName + "'. Resolve it via LakebaseClient "
                            + "or set it explicitly with LakebaseConfig.builder().host(...).");
        }
        return "jdbc:postgresql://" + host + ":" + port + "/" + database;
    }

    /** Returns a builder pre-populated with this config's values. */
    public Builder toBuilder() {
        return new Builder()
                .instanceName(instanceName)
                .host(host)
                .port(port)
                .database(database)
                .user(user)
                .sslMode(sslMode)
                .readOnly(readOnly)
                .refreshMargin(refreshMargin)
                .connectTimeout(connectTimeout)
                .applicationName(applicationName)
                .extraProperties(extraProperties);
    }

    /** Returns a copy of this config with the host set to {@code resolvedHost}. */
    public LakebaseConfig withHost(String resolvedHost) {
        return toBuilder().host(resolvedHost).build();
    }

    /** Returns a copy of this config with the user set to {@code resolvedUser}. */
    public LakebaseConfig withUser(String resolvedUser) {
        return toBuilder().user(resolvedUser).build();
    }

    public static Builder builder() {
        return new Builder();
    }

    @Override
    public String toString() {
        return "LakebaseConfig{instanceName='" + instanceName + '\''
                + ", host=" + (host == null ? "<unresolved>" : host)
                + ", port=" + port
                + ", database='" + database + '\''
                + ", user=" + (user == null ? "<unresolved>" : user)
                + ", sslMode='" + sslMode + '\''
                + ", readOnly=" + readOnly + '}';
    }

    /** Fluent builder for {@link LakebaseConfig}. */
    public static final class Builder {
        private String instanceName;
        private String host;
        private int port = DEFAULT_PORT;
        private String database = DEFAULT_DATABASE;
        private String user;
        private String sslMode = DEFAULT_SSL_MODE;
        private boolean readOnly = false;
        private Duration refreshMargin = DEFAULT_REFRESH_MARGIN;
        private Duration connectTimeout;
        private String applicationName;
        private final Map<String, String> extraProperties = new LinkedHashMap<>();

        /** Required: the Databricks Lakebase instance name. */
        public Builder instanceName(String instanceName) {
            this.instanceName = instanceName;
            return this;
        }

        /** Optional: the Postgres host. Resolved from the instance if omitted. */
        public Builder host(String host) {
            this.host = host;
            return this;
        }

        public Builder port(int port) {
            this.port = port;
            return this;
        }

        public Builder database(String database) {
            this.database = database;
            return this;
        }

        /**
         * The Databricks identity used as the Postgres role: a user's email, or a
         * service principal's application (client) id. Resolved from the caller
         * identity by {@code LakebaseClient} if omitted.
         */
        public Builder user(String user) {
            this.user = user;
            return this;
        }

        public Builder sslMode(String sslMode) {
            this.sslMode = sslMode;
            return this;
        }

        /** Connect to the read-only replica DNS instead of read/write. */
        public Builder readOnly(boolean readOnly) {
            this.readOnly = readOnly;
            return this;
        }

        public Builder refreshMargin(Duration refreshMargin) {
            this.refreshMargin = refreshMargin;
            return this;
        }

        public Builder connectTimeout(Duration connectTimeout) {
            this.connectTimeout = connectTimeout;
            return this;
        }

        public Builder applicationName(String applicationName) {
            this.applicationName = applicationName;
            return this;
        }

        /** Adds a single extra JDBC connection property. */
        public Builder property(String key, String value) {
            this.extraProperties.put(
                    Objects.requireNonNull(key, "key"),
                    Objects.requireNonNull(value, "value"));
            return this;
        }

        /** Adds all of the given extra JDBC connection properties. */
        public Builder extraProperties(Map<String, String> properties) {
            if (properties != null) {
                properties.forEach(this::property);
            }
            return this;
        }

        public LakebaseConfig build() {
            return new LakebaseConfig(this);
        }
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be null or blank");
        }
        return value;
    }

    private static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value;
    }
}
