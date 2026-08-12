# Lakebase Java SDK

A small, focused Java SDK for **Databricks Lakebase** (managed Postgres OLTP) that
fuses two building blocks into one cohesive library:

- the **[Databricks SDK for Java](https://github.com/databricks/databricks-sdk-java)** —
  for managing Lakebase database instances and minting short‑lived OAuth database
  credentials, and
- the **[PostgreSQL JDBC driver](https://jdbc.postgresql.org/)** —
  for actually talking to the instance over the Postgres wire protocol.

The result is a JDBC `DataSource` whose password is a Databricks OAuth token that is
**generated and rotated automatically**, so your application never handles a static
database password and never has to think about token expiry.

> Lakebase authenticates Databricks identities to Postgres with OAuth tokens that
> live for ~60 minutes (expiry is enforced only at login). The recommended pattern
> for external apps is a connection pool that mints a fresh token every time it opens
> a new physical connection — which is exactly what this SDK does for you.

---

## How it fits together

```mermaid
flowchart LR
    App["Your Java app"] --> Client["LakebaseClient"]

    subgraph SDK["Lakebase Java SDK"]
        Client --> Provider["DatabricksCredentialProvider<br/>(caches &amp; refreshes token)"]
        Client --> DS["LakebaseDataSource<br/>(javax.sql.DataSource)"]
        Pool["HikariCP pool"] -->|"getConnection()"| DS
        DS -->|"token as password"| Provider
    end

    Provider -->|"generateDatabaseCredential()"| DBX["Databricks SDK for Java<br/>(control plane)"]
    DS -->|"JDBC + TLS"| PG["PostgreSQL JDBC driver"]
    DBX --> Lakebase[("Lakebase instance")]
    PG --> Lakebase
```

- **Control plane** (Databricks SDK): create/get/list/delete instances, resolve the
  read‑write / read‑only DNS endpoint, and generate OAuth database credentials.
- **Data plane** (Postgres JDBC): open TLS connections and run SQL, using the OAuth
  token as the password.
- **Rotation**: because the pool calls `getConnection()` for every new physical
  connection and the `DataSource` asks the credential provider for a token each time,
  pooled connections always authenticate with a currently‑valid token. The provider
  caches a token and only refreshes when it is within a safety margin of expiry.

---

## Features

- 🔑 **Automatic OAuth token rotation** — tokens are cached and refreshed transparently.
- 🧵 **Thread‑safe** credential provider designed to be shared by a connection pool.
- 🏊 **HikariCP integration** (optional) with connection recycling below the token TTL.
- 🛠️ **Instance management** — create (and wait), get, list, delete Lakebase instances.
- 🧭 **Auto‑resolution** of the Postgres host (from the instance) and role (from the
  caller identity), so a bare instance name is enough to get connected.
- 🪶 **Tiny query helper** (`LakebaseTemplate`) for ergonomic reads/writes, plus full
  access to raw JDBC when you need it.
- 🔌 Works with any Databricks auth the Databricks SDK supports (PAT, OAuth U2M, OAuth
  M2M service principal, config profiles).

---

## Requirements

- Java 17+
- A Databricks workspace with a Lakebase database instance
- Databricks authentication configured (see [Authentication](#authentication))

Runtime dependencies (managed transitively by the build):

| Dependency | Version | Scope |
|---|---|---|
| `com.databricks:databricks-sdk-java` | 0.144.0 | compile |
| `org.postgresql:postgresql` | 42.7.13 | compile |
| `org.slf4j:slf4j-api` | 2.0.13 | compile |
| `com.zaxxer:HikariCP` | 5.1.0 | **optional** (needed only for the pooled `DataSource`) |

---

## Installation

This SDK is not published to a public repository; build and install it into your local
Maven repository:

```bash
cd lakebase-java-sdk
mvn clean install
```

Then depend on it:

**Maven**

```xml
<dependency>
    <groupId>io.github.honnuanand.lakebase</groupId>
    <artifactId>lakebase-java-sdk</artifactId>
    <version>0.1.0</version>
</dependency>

<!-- Only if you use the HikariCP pooled DataSource (optional dependency): -->
<dependency>
    <groupId>com.zaxxer</groupId>
    <artifactId>HikariCP</artifactId>
    <version>5.1.0</version>
</dependency>
```

**Gradle**

```kotlin
implementation("io.github.honnuanand.lakebase:lakebase-java-sdk:0.1.0")
implementation("com.zaxxer:HikariCP:5.1.0") // only if you use the pooled DataSource
```

---

## Authentication

There are two distinct identities involved:

1. **Workspace authentication** — how the Databricks SDK authenticates to the control
   plane to call `generateDatabaseCredential`. This is standard Databricks SDK
   configuration; you don't set it in this SDK. The most common option for a backend
   service is an **OAuth machine‑to‑machine service principal**:

   ```bash
   export DATABRICKS_HOST=https://your-workspace.cloud.databricks.com
   export DATABRICKS_CLIENT_ID=<service-principal-application-id>
   export DATABRICKS_CLIENT_SECRET=<oauth-secret>
   ```

   A personal access token (`DATABRICKS_TOKEN`) or a `~/.databrickscfg` profile work too.

2. **The Postgres role** (`user`) — the Databricks identity mapped to a Postgres role:
   - a **user**: their email (e.g. `me@example.com`)
   - a **service principal**: its **application (client) id**

   If you don't set `user`, `LakebaseClient` resolves it from the current identity via
   `currentUser().me()`. Setting it explicitly is recommended for service principals.

---

## Quick start (pooled)

```java
import com.zaxxer.hikari.HikariDataSource;
import io.github.honnuanand.lakebase.LakebaseClient;
import io.github.honnuanand.lakebase.LakebaseConfig;
import io.github.honnuanand.lakebase.jdbc.LakebaseTemplate;

LakebaseConfig config = LakebaseConfig.builder()
        .instanceName("my-lakebase")     // the only required field
        .user("me@example.com")          // service principals use the application id
        .build();

try (LakebaseClient client = LakebaseClient.create(config);
     HikariDataSource pool = client.pooledDataSource(h -> h.setMaximumPoolSize(10))) {

    LakebaseTemplate db = new LakebaseTemplate(pool);

    // Read
    var names = db.query("SELECT name FROM users WHERE active = ?", rs -> rs.getString("name"), true);

    // Write
    int updated = db.update("UPDATE users SET last_seen = now() WHERE id = ?", 42);

    // Raw JDBC when you need it
    db.withConnection(conn -> {
        try (var ps = conn.prepareStatement("SELECT count(*) FROM users")) {
            var rs = ps.executeQuery();
            rs.next();
            return rs.getLong(1);
        }
    });
}
```

The host and Postgres URL are resolved for you from the instance; call
`client.resolvedConfig().jdbcUrl()` to see them.

## Instance management

```java
import com.databricks.sdk.service.database.DatabaseInstance;

try (LakebaseClient client = LakebaseClient.create(config)) {

    // List
    for (DatabaseInstance i : client.listInstances()) {
        System.out.println(i.getName() + " -> " + i.getState());
    }

    // Create and block until available
    DatabaseInstance created = client.createInstanceAndWait(
            new DatabaseInstance().setName("my-lakebase").setCapacity("CU_1"));

    // Get / delete
    DatabaseInstance info = client.getInstance("my-lakebase");
    client.deleteInstance("my-lakebase");
}
```

## Without a pool (or with your own)

`LakebaseClient.dataSource()` returns a token‑rotating `javax.sql.DataSource` you can
hand to any framework (Spring, another pool, etc.):

```java
LakebaseDataSource ds = client.dataSource();
try (Connection c = ds.getConnection()) {          // fresh token used as the password
    // ...
}
```

Or manage credentials yourself and mint a raw token:

```java
String token = client.generateToken();             // use as PGPASSWORD, etc.
LakebaseCredentials cred = client.generateCredential();
System.out.println("expires at " + cred.expiresAt());
```

---

## Configuration reference

`LakebaseConfig.builder()`:

| Setting | Default | Notes |
|---|---|---|
| `instanceName` | — (required) | Databricks Lakebase instance name. |
| `user` | resolved from caller | Postgres role: user email or SP application id. |
| `host` | resolved from instance | Read‑write (or read‑only) DNS of the instance. |
| `port` | `5432` | Postgres port. |
| `database` | `databricks_postgres` | Default Lakebase database. |
| `sslMode` | `require` | TLS is mandatory for Lakebase. |
| `readOnly` | `false` | Use the instance's read‑only replica DNS. |
| `refreshMargin` | `5m` | Refresh a token this long before it expires. |
| `connectTimeout` | driver default | Maps to the JDBC `connectTimeout` (seconds). |
| `applicationName` | — | Sets the Postgres `ApplicationName`. |
| `property(k, v)` | — | Any extra PostgreSQL JDBC property; applied last. |

### Token rotation details

- `DatabricksCredentialProvider` caches one `LakebaseCredentials` and refreshes it under
  a lock when the cached token is within `refreshMargin` of expiry.
- `HikariLakebaseDataSourceFactory` sets `maxLifetime` to **30 minutes** by default —
  comfortably under the ~60‑minute token lifetime — so long‑lived pooled connections are
  proactively recycled and re‑authenticated with a fresh token. Override via the pool
  customizer.

---

## Building & testing

```bash
cd lakebase-java-sdk
mvn clean verify        # compile, run unit tests, and build the jar
```

The unit tests mock the Databricks control plane (via Mockito) and exercise the JDBC
wiring without a live database, so they run anywhere with no credentials.

The runnable examples under
[`examples/`](src/main/java/io/github/honnuanand/lakebase/examples) require real
Databricks credentials and a Lakebase instance.

---

## Project layout

```
lakebase-java-sdk/
├── pom.xml
└── src/
    ├── main/java/io/github/honnuanand/lakebase/
    │   ├── LakebaseClient.java          # facade: instances + credentials + DataSources
    │   ├── LakebaseConfig.java          # immutable connection config (+ builder)
    │   ├── LakebaseException.java
    │   ├── auth/                        # credential providers + LakebaseCredentials
    │   ├── jdbc/                        # LakebaseDataSource, Hikari factory, template
    │   └── examples/                    # runnable usage examples
    └── test/java/...                    # unit tests (Mockito + JUnit 5)
```

---

## Notes & limitations

- Coordinates (`io.github.honnuanand.lakebase`) and version `0.1.0` are for a
  self‑hosted/local build; adjust before publishing anywhere.
- This library is an independent integration and is not an official Databricks product.
- Lakebase API names track the Databricks SDK's `database` service (bindings require
  Databricks SDK for Java **v0.53.0+**).
