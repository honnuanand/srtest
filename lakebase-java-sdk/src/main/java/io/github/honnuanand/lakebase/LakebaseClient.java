package io.github.honnuanand.lakebase;

import com.databricks.sdk.WorkspaceClient;
import com.databricks.sdk.service.database.CreateDatabaseInstanceRequest;
import com.databricks.sdk.service.database.DatabaseAPI;
import com.databricks.sdk.service.database.DatabaseInstance;
import com.databricks.sdk.service.database.ListDatabaseInstancesRequest;
import com.databricks.sdk.service.iam.MeRequest;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.honnuanand.lakebase.auth.DatabricksCredentialProvider;
import io.github.honnuanand.lakebase.auth.LakebaseCredentialProvider;
import io.github.honnuanand.lakebase.auth.LakebaseCredentials;
import io.github.honnuanand.lakebase.jdbc.HikariLakebaseDataSourceFactory;
import io.github.honnuanand.lakebase.jdbc.LakebaseDataSource;
import io.github.honnuanand.lakebase.jdbc.LakebaseTemplate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The main entry point of the Lakebase Java SDK: a high-level facade that unifies the
 * Databricks SDK (instance management + OAuth database credentials) and the PostgreSQL
 * JDBC driver behind one object.
 *
 * <p>Typical use:
 * <pre>{@code
 * LakebaseConfig config = LakebaseConfig.builder()
 *         .instanceName("my-lakebase")
 *         .user("me@example.com")
 *         .build();
 *
 * try (LakebaseClient client = LakebaseClient.create(config);
 *      HikariDataSource pool = client.pooledDataSource()) {
 *
 *     LakebaseTemplate db = new LakebaseTemplate(pool);
 *     List<String> names = db.query("SELECT name FROM users", rs -> rs.getString(1));
 * }
 * }</pre>
 *
 * <p>Workspace authentication is delegated entirely to the underlying
 * {@link WorkspaceClient}: {@link #create(LakebaseConfig)} builds a default client that
 * reads the standard Databricks configuration (environment variables, {@code .databrickscfg}
 * profile, or OAuth), while {@link #create(WorkspaceClient, LakebaseConfig)} lets you pass a
 * pre-configured client (for example an M2M service-principal client for a backend service).
 *
 * <p>Instances of this class are thread-safe. {@link #close()} shuts down any connection
 * pools this client created via {@link #pooledDataSource()}.
 */
public final class LakebaseClient implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(LakebaseClient.class);

    private final WorkspaceClient workspaceClient;
    private final DatabaseAPI databaseApi;
    private final LakebaseConfig config;

    private final Object resolveLock = new Object();
    private volatile LakebaseConfig resolvedConfig;
    private volatile DatabricksCredentialProvider credentialProvider;

    private final List<HikariDataSource> managedPools = new CopyOnWriteArrayList<>();

    private LakebaseClient(WorkspaceClient workspaceClient, LakebaseConfig config) {
        this.workspaceClient = Objects.requireNonNull(workspaceClient, "workspaceClient");
        this.databaseApi = workspaceClient.database();
        this.config = Objects.requireNonNull(config, "config");
    }

    /** Creates a client using a default {@link WorkspaceClient} (standard Databricks auth). */
    public static LakebaseClient create(LakebaseConfig config) {
        return new LakebaseClient(new WorkspaceClient(), config);
    }

    /** Creates a client using a caller-supplied, pre-authenticated {@link WorkspaceClient}. */
    public static LakebaseClient create(WorkspaceClient workspaceClient, LakebaseConfig config) {
        return new LakebaseClient(workspaceClient, config);
    }

    // --- Instance management -------------------------------------------------

    /** Fetches the configured instance's metadata. */
    public DatabaseInstance getInstance() {
        return getInstance(config.instanceName());
    }

    /** Fetches a named instance's metadata. */
    public DatabaseInstance getInstance(String name) {
        try {
            return databaseApi.getDatabaseInstance(name);
        } catch (RuntimeException e) {
            throw new LakebaseException("Failed to get Lakebase instance '" + name + "'", e);
        }
    }

    /** Lists all Lakebase instances in the workspace. */
    public List<DatabaseInstance> listInstances() {
        try {
            List<DatabaseInstance> all = new ArrayList<>();
            for (DatabaseInstance instance : databaseApi.listDatabaseInstances(new ListDatabaseInstancesRequest())) {
                all.add(instance);
            }
            return all;
        } catch (RuntimeException e) {
            throw new LakebaseException("Failed to list Lakebase instances", e);
        }
    }

    /**
     * Creates a new instance and returns immediately with the server's initial
     * response (the instance will typically still be provisioning). Use
     * {@link #createInstanceAndWait} to block until it is available.
     */
    public DatabaseInstance createInstance(DatabaseInstance spec) {
        Objects.requireNonNull(spec, "spec");
        try {
            return databaseApi
                    .createDatabaseInstance(new CreateDatabaseInstanceRequest().setDatabaseInstance(spec))
                    .getResponse();
        } catch (RuntimeException e) {
            throw new LakebaseException("Failed to create Lakebase instance '" + spec.getName() + "'", e);
        }
    }

    /** Convenience: creates an instance from a name and capacity (e.g. {@code "CU_1"}). */
    public DatabaseInstance createInstance(String name, String capacity) {
        return createInstance(new DatabaseInstance().setName(name).setCapacity(capacity));
    }

    /** Creates a new instance and blocks until it reports available (default timeout). */
    public DatabaseInstance createInstanceAndWait(DatabaseInstance spec) {
        Objects.requireNonNull(spec, "spec");
        try {
            return databaseApi
                    .createDatabaseInstance(new CreateDatabaseInstanceRequest().setDatabaseInstance(spec))
                    .get();
        } catch (TimeoutException e) {
            throw new LakebaseException("Timed out waiting for Lakebase instance '" + spec.getName()
                    + "' to become available", e);
        } catch (RuntimeException e) {
            throw new LakebaseException("Failed to create Lakebase instance '" + spec.getName() + "'", e);
        }
    }

    /** Creates a new instance and blocks up to {@code timeout} for it to become available. */
    public DatabaseInstance createInstanceAndWait(DatabaseInstance spec, Duration timeout) {
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(timeout, "timeout");
        try {
            return databaseApi
                    .createDatabaseInstance(new CreateDatabaseInstanceRequest().setDatabaseInstance(spec))
                    .get(timeout);
        } catch (TimeoutException e) {
            throw new LakebaseException("Timed out waiting for Lakebase instance '" + spec.getName()
                    + "' to become available", e);
        } catch (RuntimeException e) {
            throw new LakebaseException("Failed to create Lakebase instance '" + spec.getName() + "'", e);
        }
    }

    /** Blocks until an existing instance reports available. */
    public DatabaseInstance waitForAvailable(String name) {
        try {
            return databaseApi.waitGetDatabaseInstanceDatabaseAvailable(name);
        } catch (TimeoutException e) {
            throw new LakebaseException("Timed out waiting for Lakebase instance '" + name
                    + "' to become available", e);
        } catch (RuntimeException e) {
            throw new LakebaseException("Failed waiting for Lakebase instance '" + name + "'", e);
        }
    }

    /** Deletes the named instance. */
    public void deleteInstance(String name) {
        try {
            databaseApi.deleteDatabaseInstance(name);
        } catch (RuntimeException e) {
            throw new LakebaseException("Failed to delete Lakebase instance '" + name + "'", e);
        }
    }

    // --- Credentials ---------------------------------------------------------

    /** The shared, caching credential provider for the configured instance. */
    public LakebaseCredentialProvider credentialProvider() {
        DatabricksCredentialProvider provider = credentialProvider;
        if (provider == null) {
            synchronized (resolveLock) {
                provider = credentialProvider;
                if (provider == null) {
                    provider = new DatabricksCredentialProvider(
                            databaseApi, config.instanceName(), config.refreshMargin());
                    credentialProvider = provider;
                }
            }
        }
        return provider;
    }

    /** Mints (or returns a cached) OAuth token to use as the Postgres password. */
    public String generateToken() {
        return credentialProvider().getToken();
    }

    /** Mints (or returns a cached) credential including its expiry. */
    public LakebaseCredentials generateCredential() {
        return credentialProvider().getCredentials();
    }

    // --- DataSources ---------------------------------------------------------

    /**
     * Builds an unpooled, token-rotating {@link LakebaseDataSource} for the configured
     * instance, resolving the host and user from the control plane if they were not set
     * on the config. Each {@code getConnection()} opens a new physical connection; wrap
     * it in a pool ({@link #pooledDataSource()}) for anything beyond light use.
     */
    public LakebaseDataSource dataSource() {
        return new LakebaseDataSource(resolvedConfig(), credentialProvider());
    }

    /**
     * Builds a HikariCP pool over a token-rotating {@link LakebaseDataSource}. The pool is
     * tracked and closed by {@link #close()}. Requires HikariCP (an optional dependency)
     * on the runtime classpath.
     */
    public HikariDataSource pooledDataSource() {
        return pooledDataSource(null);
    }

    /**
     * Builds a HikariCP pool over a token-rotating {@link LakebaseDataSource}, applying
     * {@code customizer} to the {@link HikariConfig}. The pool is tracked and closed by
     * {@link #close()}.
     */
    public HikariDataSource pooledDataSource(Consumer<HikariConfig> customizer) {
        HikariDataSource pool = HikariLakebaseDataSourceFactory.create(
                resolvedConfig(), credentialProvider(), customizer);
        managedPools.add(pool);
        return pool;
    }

    /** A {@link LakebaseTemplate} over a fresh unpooled {@link #dataSource()}. */
    public LakebaseTemplate template() {
        return new LakebaseTemplate(dataSource());
    }

    // --- Resolution ----------------------------------------------------------

    /**
     * Returns the config with its host and user resolved (fetched from the control
     * plane on first use and cached thereafter).
     */
    public LakebaseConfig resolvedConfig() {
        LakebaseConfig resolved = resolvedConfig;
        if (resolved != null) {
            return resolved;
        }
        synchronized (resolveLock) {
            if (resolvedConfig != null) {
                return resolvedConfig;
            }
            LakebaseConfig result = config;
            if (!result.hasHost()) {
                result = result.withHost(resolveHost());
            }
            if (result.user() == null) {
                result = result.withUser(resolveUser());
            }
            resolvedConfig = result;
            return result;
        }
    }

    private String resolveHost() {
        DatabaseInstance instance = getInstance();
        String dns = config.readOnly() ? instance.getReadOnlyDns() : instance.getReadWriteDns();
        if (dns == null || dns.isBlank()) {
            // Fall back to read/write DNS if a read-only replica endpoint is unavailable.
            dns = instance.getReadWriteDns();
        }
        if (dns == null || dns.isBlank()) {
            throw new LakebaseException("Lakebase instance '" + config.instanceName()
                    + "' has no DNS endpoint yet (state=" + instance.getState() + "). "
                    + "Wait for it to become available or set the host explicitly.");
        }
        log.debug("Resolved host for instance '{}': {}", config.instanceName(), dns);
        return dns;
    }

    private String resolveUser() {
        try {
            String userName = workspaceClient.currentUser().me(new MeRequest()).getUserName();
            if (userName == null || userName.isBlank()) {
                throw new LakebaseException("Could not resolve the current Databricks user; "
                        + "set the Postgres role explicitly via LakebaseConfig.builder().user(...).");
            }
            log.debug("Resolved Postgres role from current Databricks identity: {}", userName);
            return userName;
        } catch (LakebaseException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new LakebaseException("Could not resolve the current Databricks user; "
                    + "set the Postgres role explicitly via LakebaseConfig.builder().user(...).", e);
        }
    }

    // --- Accessors / lifecycle ----------------------------------------------

    public WorkspaceClient getWorkspaceClient() {
        return workspaceClient;
    }

    public DatabaseAPI getDatabaseApi() {
        return databaseApi;
    }

    public LakebaseConfig getConfig() {
        return config;
    }

    /** Closes all connection pools created by this client via {@link #pooledDataSource()}. */
    @Override
    public void close() {
        for (HikariDataSource pool : managedPools) {
            try {
                pool.close();
            } catch (RuntimeException e) {
                log.warn("Error closing Lakebase connection pool '{}': {}", pool.getPoolName(), e.getMessage());
            }
        }
        managedPools.clear();
    }
}
