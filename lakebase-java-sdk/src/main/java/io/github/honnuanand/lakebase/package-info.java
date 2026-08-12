/**
 * Lakebase Java SDK — a combined SDK that fuses the Databricks SDK for Java with the
 * PostgreSQL JDBC driver to make Databricks Lakebase (managed Postgres) easy to use from
 * Java services.
 *
 * <p>The two building blocks it unifies are:
 * <ul>
 *   <li><b>Control plane</b> — the Databricks SDK manages Lakebase
 *       {@link com.databricks.sdk.service.database.DatabaseInstance database instances}
 *       and mints short-lived OAuth database credentials.</li>
 *   <li><b>Data plane</b> — the PostgreSQL JDBC driver speaks the Postgres wire protocol to
 *       the instance, using the OAuth token as its password.</li>
 * </ul>
 *
 * <p>Start at {@link io.github.honnuanand.lakebase.LakebaseClient}, configured with a
 * {@link io.github.honnuanand.lakebase.LakebaseConfig}. It hands out token-rotating
 * {@link javax.sql.DataSource}s (see {@link io.github.honnuanand.lakebase.jdbc}) whose
 * credentials are refreshed automatically by an
 * {@link io.github.honnuanand.lakebase.auth.LakebaseCredentialProvider}.
 */
package io.github.honnuanand.lakebase;
