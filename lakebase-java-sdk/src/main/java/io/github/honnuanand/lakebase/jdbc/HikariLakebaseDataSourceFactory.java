package io.github.honnuanand.lakebase.jdbc;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.honnuanand.lakebase.LakebaseConfig;
import io.github.honnuanand.lakebase.auth.LakebaseCredentialProvider;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Builds a HikariCP {@link HikariDataSource} that pools Lakebase connections while
 * keeping the OAuth token rotation of {@link LakebaseDataSource}.
 *
 * <p>The trick is simple: Hikari is configured with a {@link LakebaseDataSource} as
 * its underlying {@code dataSource}, and Hikari calls {@code getConnection()} on it
 * every time it needs to open a new physical connection. Each of those calls fetches
 * a current token, so pooled connections always authenticate with a valid credential
 * without the pool knowing anything about OAuth.
 *
 * <p>{@link #DEFAULT_MAX_LIFETIME} is set below the ~60 minute token lifetime so that
 * long-lived pooled connections are proactively recycled (and re-authenticated with a
 * fresh token) well before their credential would expire. Override it, and any other
 * pool setting, through the {@code customizer}.
 *
 * <p>This class references HikariCP, which is an <em>optional</em> dependency of the
 * SDK. Add {@code com.zaxxer:HikariCP} to your own build to use it.
 */
public final class HikariLakebaseDataSourceFactory {

    /** Recycle pooled connections after this long — comfortably under the token TTL. */
    public static final Duration DEFAULT_MAX_LIFETIME = Duration.ofMinutes(30);

    private HikariLakebaseDataSourceFactory() {
    }

    /**
     * Creates a pool for the given config and credential provider using default
     * pool settings.
     */
    public static HikariDataSource create(LakebaseConfig config, LakebaseCredentialProvider provider) {
        return create(config, provider, null);
    }

    /**
     * Creates a pool for the given config and credential provider, applying
     * {@code customizer} to the {@link HikariConfig} before the pool is started.
     */
    public static HikariDataSource create(
            LakebaseConfig config, LakebaseCredentialProvider provider, Consumer<HikariConfig> customizer) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(provider, "provider");
        return create(new LakebaseDataSource(config, provider), customizer);
    }

    /**
     * Wraps an existing {@link LakebaseDataSource} in a Hikari pool, applying an
     * optional {@code customizer}.
     */
    public static HikariDataSource create(LakebaseDataSource dataSource, Consumer<HikariConfig> customizer) {
        Objects.requireNonNull(dataSource, "dataSource");
        HikariConfig hikari = new HikariConfig();
        hikari.setPoolName("lakebase-" + dataSource.getConfig().instanceName());
        hikari.setDataSource(dataSource);
        hikari.setMaxLifetime(DEFAULT_MAX_LIFETIME.toMillis());
        if (customizer != null) {
            customizer.accept(hikari);
        }
        return new HikariDataSource(hikari);
    }
}
