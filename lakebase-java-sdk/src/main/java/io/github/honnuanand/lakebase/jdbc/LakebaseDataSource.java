package io.github.honnuanand.lakebase.jdbc;

import io.github.honnuanand.lakebase.LakebaseConfig;
import io.github.honnuanand.lakebase.LakebaseException;
import io.github.honnuanand.lakebase.auth.LakebaseCredentialProvider;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Objects;
import java.util.Properties;
import java.util.logging.Logger;
import javax.sql.DataSource;

/**
 * A {@link DataSource} for a Lakebase instance whose password is a Databricks OAuth
 * token that is fetched fresh — and rotated automatically — on every new physical
 * connection.
 *
 * <p>This is the integration point between the two SDKs: the PostgreSQL JDBC driver
 * opens the wire connection, while a {@link LakebaseCredentialProvider} (backed by
 * the Databricks SDK) supplies the per-connection password. Because
 * {@link #getConnection()} asks the provider for a token every time, this class
 * composes naturally with a pooling {@code DataSource} such as HikariCP: point the
 * pool at an instance of this class and every new pooled connection authenticates
 * with a current token. See
 * {@link io.github.honnuanand.lakebase.jdbc.HikariLakebaseDataSourceFactory}.
 *
 * <p>The instance is thread-safe. The {@link LakebaseConfig} it is built from must
 * already have a resolved {@link LakebaseConfig#host() host} and
 * {@link LakebaseConfig#user() user}; {@code LakebaseClient} takes care of resolving
 * those from the Databricks control plane.
 */
public final class LakebaseDataSource implements DataSource {

    private final LakebaseConfig config;
    private final LakebaseCredentialProvider credentialProvider;
    private final org.postgresql.Driver driver;
    private final String jdbcUrl;
    private final Properties baseProperties;

    private volatile PrintWriter logWriter;
    private volatile int loginTimeoutSeconds;

    /**
     * @param config             connection configuration; must have a resolved host and user
     * @param credentialProvider supplies (and rotates) the OAuth token used as the password
     */
    public LakebaseDataSource(LakebaseConfig config, LakebaseCredentialProvider credentialProvider) {
        this.config = Objects.requireNonNull(config, "config");
        this.credentialProvider = Objects.requireNonNull(credentialProvider, "credentialProvider");
        if (!config.hasHost()) {
            throw new LakebaseException("LakebaseConfig has no host; resolve it via LakebaseClient "
                    + "or LakebaseConfig.builder().host(...) before building a DataSource.");
        }
        if (config.user() == null) {
            throw new LakebaseException("LakebaseConfig has no user; set the Databricks identity "
                    + "(email or service principal application id) used as the Postgres role.");
        }
        this.driver = new org.postgresql.Driver();
        this.jdbcUrl = config.jdbcUrl();
        this.baseProperties = buildBaseProperties(config);
    }

    private static Properties buildBaseProperties(LakebaseConfig config) {
        Properties props = new Properties();
        props.setProperty("user", config.user());
        props.setProperty("sslmode", config.sslMode());
        if (config.applicationName() != null) {
            props.setProperty("ApplicationName", config.applicationName());
        }
        if (config.connectTimeout() != null) {
            props.setProperty("connectTimeout", Long.toString(Math.max(0, config.connectTimeout().toSeconds())));
        }
        // Caller-supplied properties win over the defaults above.
        config.extraProperties().forEach(props::setProperty);
        return props;
    }

    @Override
    public Connection getConnection() throws SQLException {
        String token = fetchToken();
        Properties props = effectiveProperties();
        props.setProperty("password", token);
        return open(props);
    }

    /**
     * Opens a connection with an explicit username/password, bypassing the credential
     * provider entirely. Useful for Postgres native-role logins; most callers should
     * use {@link #getConnection()} so tokens are managed for them.
     */
    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        Properties props = effectiveProperties();
        if (username != null) {
            props.setProperty("user", username);
        }
        if (password != null) {
            props.setProperty("password", password);
        }
        return open(props);
    }

    private Connection open(Properties props) throws SQLException {
        Connection connection = driver.connect(jdbcUrl, props);
        if (connection == null) {
            // Should never happen for a jdbc:postgresql:// URL, but the Driver
            // contract allows null when a driver does not accept the URL.
            throw new SQLException("PostgreSQL driver did not accept URL: " + jdbcUrl);
        }
        return connection;
    }

    private String fetchToken() throws SQLException {
        try {
            return credentialProvider.getToken();
        } catch (LakebaseException e) {
            throw new SQLException("Failed to obtain a Lakebase OAuth token for " + jdbcUrl, e);
        }
    }

    private Properties effectiveProperties() {
        Properties props = new Properties();
        props.putAll(baseProperties);
        if (loginTimeoutSeconds > 0 && !props.containsKey("loginTimeout")) {
            props.setProperty("loginTimeout", Integer.toString(loginTimeoutSeconds));
        }
        return props;
    }

    /** The JDBC URL these connections are opened against. */
    public String getJdbcUrl() {
        return jdbcUrl;
    }

    public LakebaseConfig getConfig() {
        return config;
    }

    public LakebaseCredentialProvider getCredentialProvider() {
        return credentialProvider;
    }

    /**
     * Returns a copy of the static connection properties (everything except the
     * per-connection {@code password}). Package-private, for testing.
     */
    Properties copyOfBaseProperties() {
        Properties copy = new Properties();
        copy.putAll(baseProperties);
        return copy;
    }

    // --- javax.sql.DataSource / CommonDataSource boilerplate -----------------

    @Override
    public PrintWriter getLogWriter() {
        return logWriter;
    }

    @Override
    public void setLogWriter(PrintWriter out) {
        this.logWriter = out;
    }

    @Override
    public void setLoginTimeout(int seconds) {
        this.loginTimeoutSeconds = Math.max(0, seconds);
    }

    @Override
    public int getLoginTimeout() {
        return loginTimeoutSeconds;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        throw new SQLFeatureNotSupportedException("java.util.logging is not used; this SDK logs via SLF4J");
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        if (iface.isInstance(this)) {
            return iface.cast(this);
        }
        throw new SQLException(getClass().getName() + " is not a wrapper for " + iface.getName());
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
        return iface.isInstance(this);
    }
}
