package io.github.honnuanand.lakebase.examples;

import com.zaxxer.hikari.HikariDataSource;
import io.github.honnuanand.lakebase.LakebaseClient;
import io.github.honnuanand.lakebase.LakebaseConfig;
import io.github.honnuanand.lakebase.jdbc.LakebaseTemplate;
import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * End-to-end quick start: build a client, open a pooled (token-rotating) connection,
 * and run a query.
 *
 * <p>Workspace authentication is read from the environment by the Databricks SDK. For a
 * backend service, set:
 * <pre>
 *   export DATABRICKS_HOST=https://your-workspace.cloud.databricks.com
 *   export DATABRICKS_CLIENT_ID=&lt;service-principal-application-id&gt;
 *   export DATABRICKS_CLIENT_SECRET=&lt;oauth-secret&gt;
 * </pre>
 * Then run with the instance name (and, for a service principal, its application id as the
 * Postgres role):
 * <pre>
 *   java ... QuickStartExample &lt;instance-name&gt; [postgres-user]
 * </pre>
 */
public final class QuickStartExample {

    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("Usage: QuickStartExample <instance-name> [postgres-user]");
            System.exit(2);
            return;
        }
        String instanceName = args[0];

        LakebaseConfig.Builder configBuilder = LakebaseConfig.builder()
                .instanceName(instanceName)
                .applicationName("lakebase-java-sdk-quickstart");
        if (args.length >= 2) {
            configBuilder.user(args[1]);
        }
        LakebaseConfig config = configBuilder.build();

        // try-with-resources closes the client (and the pools it created) on exit.
        try (LakebaseClient client = LakebaseClient.create(config);
             HikariDataSource pool = client.pooledDataSource(hikari -> {
                 hikari.setMaximumPoolSize(5);
                 hikari.setMinimumIdle(1);
             })) {

            System.out.println("Connected to: " + client.resolvedConfig().jdbcUrl());

            LakebaseTemplate db = new LakebaseTemplate(pool);

            Optional<OffsetDateTime> now = db.queryForObject(
                    "SELECT now()", rs -> rs.getObject(1, OffsetDateTime.class));
            System.out.println("Server time: " + now.orElseThrow());

            Optional<String> version = db.queryForObject("SHOW server_version", rs -> rs.getString(1));
            System.out.println("Postgres version: " + version.orElse("unknown"));
        }
    }

    private QuickStartExample() {
    }
}
