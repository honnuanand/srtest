package io.github.honnuanand.lakebase.auth;

/**
 * Supplies (and transparently refreshes) Lakebase database credentials.
 *
 * <p>Implementations are expected to be thread-safe: a JDBC connection pool will
 * call {@link #getToken()} from many threads whenever it opens a new physical
 * connection, and each of those calls must return a currently-valid token,
 * refreshing under the hood when the cached credential is close to expiry.
 *
 * @see DatabricksCredentialProvider the production implementation backed by the
 *     Databricks SDK
 * @see StaticCredentialProvider a fixed-token implementation for tests or
 *     pre-minted tokens
 */
public interface LakebaseCredentialProvider {

    /**
     * Returns a currently-valid credential, refreshing it if the cached one is
     * missing or near expiry.
     *
     * @throws io.github.honnuanand.lakebase.LakebaseException if a fresh
     *     credential cannot be obtained
     */
    LakebaseCredentials getCredentials();

    /**
     * Convenience shortcut for {@code getCredentials().token()} — the value to
     * use as the PostgreSQL password.
     */
    default String getToken() {
        return getCredentials().token();
    }
}
