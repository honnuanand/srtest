package io.github.honnuanand.lakebase;

/**
 * Unchecked exception for all Lakebase SDK failures.
 *
 * <p>Wraps lower-level failures such as Databricks API errors, credential
 * generation failures, and JDBC {@link java.sql.SQLException}s so callers can
 * handle a single exception type without sprinkling checked-exception handling
 * throughout their code. The original cause is always preserved.
 */
public class LakebaseException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public LakebaseException(String message) {
        super(message);
    }

    public LakebaseException(String message, Throwable cause) {
        super(message, cause);
    }
}
