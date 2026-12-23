package app.nzyme.core.database;

import app.nzyme.plugin.Database;
import org.jdbi.v3.core.HandleCallback;
import org.jdbi.v3.core.statement.UnableToExecuteStatementException;

import java.sql.SQLException;

public class StatementTimeLimit {

    private static final String QUERY_CANCELED = "57014";

    public static <T> T run(Database database, int timeoutMs, HandleCallback<T, RuntimeException> callback) {
        return run(database, timeoutMs, false, callback);
    }

    /*
     * A statement that ran a few times on a connection is moved to a plan made without its values. For statements
     * over a time range and a list of taps that plan expects a handful of rows, whatever the range holds.
     */
    public static <T> T runPlannedForItsValues(Database database,
                                               int timeoutMs,
                                               HandleCallback<T, RuntimeException> callback) {
        return run(database, timeoutMs, true, callback);
    }

    private static <T> T run(Database database,
                             int timeoutMs,
                             boolean customPlans,
                             HandleCallback<T, RuntimeException> callback) {
        try {
            return database.inTransaction(handle -> {
                handle.execute("SET LOCAL statement_timeout = " + timeoutMs);
                if (customPlans) {
                    handle.execute("SET LOCAL plan_cache_mode = force_custom_plan");
                }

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
