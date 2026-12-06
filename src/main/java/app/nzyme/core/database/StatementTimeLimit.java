package app.nzyme.core.database;

import app.nzyme.plugin.Database;
import org.jdbi.v3.core.HandleCallback;
import org.jdbi.v3.core.statement.UnableToExecuteStatementException;

import java.sql.SQLException;

public class StatementTimeLimit {

    private static final String QUERY_CANCELED = "57014";

    public static <T> T run(Database database, int timeoutMs, HandleCallback<T, RuntimeException> callback) {
        try {
            return database.inTransaction(handle -> {
                handle.execute("SET LOCAL statement_timeout = " + timeoutMs);
                return callback.withHandle(handle);
            });
        } catch (UnableToExecuteStatementException e) {
            if (e.getCause() instanceof SQLException sql && QUERY_CANCELED.equals(sql.getSQLState())) {
                throw new TooMuchDataException();
            }

            throw e;
        }
    }

}
