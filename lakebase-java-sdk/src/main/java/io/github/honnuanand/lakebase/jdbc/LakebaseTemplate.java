package io.github.honnuanand.lakebase.jdbc;

import io.github.honnuanand.lakebase.LakebaseException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * A minimal, dependency-free JDBC convenience layer over any {@link DataSource}
 * (typically a {@link LakebaseDataSource} or a Hikari pool wrapping one).
 *
 * <p>It exists so that simple reads and writes do not require hand-rolling
 * try-with-resources and checked-exception handling on every call. Checked
 * {@link SQLException}s are rethrown as unchecked {@link LakebaseException}s.
 * For anything beyond basic parameterized statements, use {@link #withConnection}
 * or the {@link DataSource} directly.
 */
public class LakebaseTemplate {

    /** Maps a single {@link ResultSet} row (already positioned) to a value. */
    @FunctionalInterface
    public interface RowMapper<T> {
        T map(ResultSet rs) throws SQLException;
    }

    /** A unit of work performed with a borrowed {@link Connection}. */
    @FunctionalInterface
    public interface ConnectionCallback<T> {
        T doInConnection(Connection connection) throws SQLException;
    }

    private final DataSource dataSource;

    public LakebaseTemplate(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    /** Runs a query and maps every row, returning them in order. */
    public <T> List<T> query(String sql, RowMapper<T> mapper, Object... params) {
        Objects.requireNonNull(mapper, "mapper");
        return withConnection(connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                bind(ps, params);
                try (ResultSet rs = ps.executeQuery()) {
                    List<T> results = new ArrayList<>();
                    while (rs.next()) {
                        results.add(mapper.map(rs));
                    }
                    return results;
                }
            }
        });
    }

    /**
     * Runs a query expected to yield at most one row. Returns {@link Optional#empty()}
     * for no rows and throws {@link LakebaseException} if more than one row is returned.
     */
    public <T> Optional<T> queryForObject(String sql, RowMapper<T> mapper, Object... params) {
        List<T> results = query(sql, mapper, params);
        if (results.isEmpty()) {
            return Optional.empty();
        }
        if (results.size() > 1) {
            throw new LakebaseException("Expected at most 1 row but got " + results.size());
        }
        return Optional.ofNullable(results.get(0));
    }

    /** Executes an INSERT/UPDATE/DELETE (or DDL) and returns the affected row count. */
    public int update(String sql, Object... params) {
        return withConnection(connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                bind(ps, params);
                return ps.executeUpdate();
            }
        });
    }

    /** Executes a statement with no parameters and no result (typically DDL). */
    public void execute(String sql) {
        withConnection(connection -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
                return null;
            }
        });
    }

    /** Borrows a connection, runs {@code callback}, and always returns it to the pool. */
    public <T> T withConnection(ConnectionCallback<T> callback) {
        Objects.requireNonNull(callback, "callback");
        try (Connection connection = dataSource.getConnection()) {
            return callback.doInConnection(connection);
        } catch (SQLException e) {
            throw new LakebaseException("Lakebase query failed: " + e.getMessage(), e);
        }
    }

    private static void bind(PreparedStatement ps, Object... params) throws SQLException {
        if (params == null) {
            return;
        }
        for (int i = 0; i < params.length; i++) {
            ps.setObject(i + 1, params[i]);
        }
    }
}
