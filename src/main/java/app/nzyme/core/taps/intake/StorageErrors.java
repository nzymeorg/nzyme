package app.nzyme.core.taps.intake;

import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.JdbiException;

import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientConnectionException;
import java.util.Set;
import java.util.function.Consumer;

/*
 * A tap keeps a report that a node failed to store and sends it again, and its other reports wait behind it. That is
 * right for a database that is away for a moment and wrong for a report with a value the database will never take:
 * the two have to be told apart.
 */
public final class StorageErrors {

    // Connection failures and a server that is out of connections, disk or memory.
    private static final Set<String> PASSING_SQL_STATE_CLASSES = Set.of("08", "53");

    // The server is shutting down or starting up, a statement was cancelled or could not get its lock, and
    // transactions that lost against another one.
    private static final Set<String> PASSING_SQL_STATES = Set.of("57P01", "57P02", "57P03", "57014", "55P03", "40001", "40P01");

    // Values the database cannot store, and ones that are too large for it, like a text that does not fit an index.
    private static final Set<String> UNSTORABLE_SQL_STATE_CLASSES = Set.of("22", "54");

    // A missing value and a value that fails a check. Not a row that exists already or points at a missing one:
    // those can come from two reports stored at the same time, and storing again then works.
    private static final Set<String> UNSTORABLE_SQL_STATES = Set.of("23502", "23514");

    private StorageErrors() { }

    // Storing the same thing again later can work.
    public static boolean willPass(Throwable t) {
        for (Throwable cause = t; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof SQLTransientConnectionException
                    || cause instanceof SQLNonTransientConnectionException
                    || cause instanceof SQLRecoverableException) {
                return true;
            }

            String state = sqlState(cause);
            if (state != null && (PASSING_SQL_STATES.contains(state) || PASSING_SQL_STATE_CLASSES.contains(classOf(state)))) {
                return true;
            }
        }

        return false;
    }

    // Storing the same thing again fails the same way.
    public static boolean isUnstorable(Throwable t) {
        if (willPass(t)) {
            return false;
        }

        for (Throwable cause = t; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            String state = sqlState(cause);
            if (state != null && (UNSTORABLE_SQL_STATES.contains(state) || UNSTORABLE_SQL_STATE_CLASSES.contains(classOf(state)))) {
                return true;
            }
        }

        return false;
    }

    /*
     * A report is stored in one transaction, in which a failed statement fails every statement after it. An error
     * of the database that is caught and logged there is passed on with this, so that the report fails as what it
     * is: one to send again, or one that cannot be stored.
     */
    public static void rethrowIfFromDatabase(Exception e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof SQLException || cause instanceof JdbiException) {
                throw e instanceof RuntimeException unchecked ? unchecked : new RuntimeException(e);
            }
        }
    }

    /*
     * Runs one part of a report within its transaction. If the part fails, what it wrote is undone, the rest of the
     * report is stored without it and `onSkipped` is told. Only a failure that will pass fails the whole report,
     * which the tap then sends again.
     */
    public static void isolated(Handle handle, String savepoint, Runnable part, Consumer<Exception> onSkipped) {
        handle.savepoint(savepoint);

        try {
            part.run();
            handle.releaseSavepoint(savepoint);
        } catch (Exception e) {
            if (willPass(e)) {
                throw e;
            }

            handle.rollbackToSavepoint(savepoint);
            onSkipped.accept(e);
        }
    }

    private static String sqlState(Throwable t) {
        return t instanceof SQLException ? ((SQLException) t).getSQLState() : null;
    }

    private static String classOf(String state) {
        return state.substring(0, Math.min(2, state.length()));
    }

}
