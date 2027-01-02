package app.nzyme.core.util.filters;

import app.nzyme.core.database.StatementTimeLimit;
import app.nzyme.core.database.TooMuchDataException;
import app.nzyme.plugin.Database;
import org.jdbi.v3.core.JdbiException;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class FilterValueCheck {

    public static class InvalidValueException extends IllegalArgumentException {

        public InvalidValueException(String message) {
            super(message);
        }

    }

    public static class TimedOutException extends InvalidValueException {

        public TimedOutException() {
            super("A value takes too long to read.");
        }

    }

    private static final Pattern CAST = Pattern.compile(":([A-Za-z0-9_]+)::([a-z0-9_]+)");
    private static final int TIMEOUT_MS = 2_000;
    private static final int MAX_MESSAGE_LENGTH = 200;

    // A value the database cannot read (22), an expression that is too large for it (54) or that it gives up on (XX).
    private static final List<String> REFUSED_VALUE_CLASSES = List.of("22", "54", "XX");

    /*
     * Some values are only read by the database: what a statement casts, and regular expressions. A statement
     * with a value the database refuses fails every time it is run, so filters that are stored to be run later
     * are tried here.
     */
    public static void check(Database database, Filters filters, FilterSqlFragment sql) {
        List<String> expressions = new ArrayList<>();
        Map<String, Object> bindings = new HashMap<>();

        Matcher casts = CAST.matcher(sql.whereSql() + " " + sql.havingSql());
        while (casts.find()) {
            Object value = sql.bindings().get(casts.group(1));
            if (value != null) {
                String id = "v" + bindings.size();
                bindings.put(id, value);
                expressions.add(":" + id + "::" + casts.group(2) + " IS NULL AS " + id);
            }
        }

        collectRegularExpressions(filters.root(), expressions, bindings);

        if (expressions.isEmpty()) {
            return;
        }

        try {
            StatementTimeLimit.run(database, TIMEOUT_MS, handle ->
                    handle.createQuery("SELECT " + String.join(", ", expressions))
                            .bindMap(bindings)
                            .mapToMap()
                            .one());
        } catch (TooMuchDataException e) {
            throw new TimedOutException();
        } catch (JdbiException e) {
            if (e.getCause() instanceof SQLException cause && cause.getSQLState() != null
                    && REFUSED_VALUE_CLASSES.stream().anyMatch(cause.getSQLState()::startsWith)) {
                throw new InvalidValueException(firstLine(cause.getMessage()));
            }

            throw e;
        }
    }

    /*
     * The time a regular expression with a back reference takes depends on the text it is matched against, and
     * can be minutes for one row. An expression is tried here against an empty text only.
     */
    static boolean hasBackReference(String expression) {
        for (int i = 0; i < expression.length() - 1; i++) {
            if (expression.charAt(i) == '\\') {
                char next = expression.charAt(i + 1);
                if (next >= '1' && next <= '9') {
                    return true;
                }

                i++;
            }
        }

        return false;
    }

    private static void collectRegularExpressions(FilterNode node, List<String> expressions,
                                                  Map<String, Object> bindings) {
        if (node instanceof Filter filter) {
            if (filter.operator().isRegularExpression() && filter.value() != null) {
                if (hasBackReference(filter.value().toString())) {
                    throw new InvalidValueException("Regular expressions with back references cannot be stored.");
                }

                String id = "v" + bindings.size();
                bindings.put(id, filter.value().toString());
                expressions.add("'' ~ :" + id + " AS " + id);
            }

            return;
        }

        for (FilterNode item : ((FilterGroup) node).items()) {
            collectRegularExpressions(item, expressions, bindings);
        }
    }

    private static String firstLine(String message) {
        String line = message == null ? "" : message.lines().findFirst().orElse("");
        line = line.startsWith("ERROR: ") ? line.substring(7) : line;

        // The database repeats the value in its message.
        return line.length() > MAX_MESSAGE_LENGTH ? line.substring(0, MAX_MESSAGE_LENGTH) + "..." : line;
    }

}
