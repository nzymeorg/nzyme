package app.nzyme.core.util.filters;

import app.nzyme.plugin.Database;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.JdbiException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

// A row matches if the SQL of FilterSql would select it: a negative operator also matches a row without a value.
public final class FilterMatcher {

    public enum Type {
        STRING, BOOLEAN, NUMBER
    }

    private static final int REGEX_TIMEOUT_MS = 2_000;

    private final FilterGroup root;
    private final Map<String, Type> fields;
    private final List<Filter> regularExpressions = new ArrayList<>();
    private final Map<Filter, Set<String>> matched = new IdentityHashMap<>();

    private FilterMatcher(FilterGroup root, Map<String, Type> fields) {
        this.root = root;
        this.fields = fields;
    }

    public static FilterMatcher of(Filters filters, Map<String, Type> fields) {
        FilterMatcher matcher = new FilterMatcher(filters.root(), fields);
        matcher.check(filters.root());

        return matcher;
    }

    /*
     * Has to be called with all values the filtered fields can take before rows are matched. Regular expressions
     * are evaluated by the database: it speaks the dialect of FilterSql, and it ends an expression that takes
     * too long, which cannot be done to one that runs here.
     */
    public void prepare(Database database, Function<String, Collection<String>> valuesOfField) {
        for (Filter filter : regularExpressions) {
            List<String> values = valuesOfField.apply(filter.field()).stream()
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();

            try {
                matched.put(filter, database.inTransaction(handle -> {
                    handle.execute("SET LOCAL statement_timeout = " + REGEX_TIMEOUT_MS);

                    return new HashSet<>(handle.createQuery("SELECT v FROM unnest(:values) AS v WHERE v ~ :expression")
                            .bindArray("values", String.class, values)
                            .bind("expression", filter.value().toString())
                            .mapTo(String.class)
                            .list());
                }));
            } catch (JdbiException e) {
                throw new IllegalArgumentException("Invalid filter on field [" + filter.field() + "].", e);
            }
        }
    }

    public boolean matches(Function<String, Object> row) {
        Boolean result = evaluate(root, row);
        return result == null || result;
    }

    private void check(FilterNode node) {
        if (node instanceof Filter filter) {
            Type type = fields.get(filter.field());
            if (type == null) {
                throw new IllegalArgumentException("Invalid filter on field [" + filter.field() + "].");
            }

            boolean fits = switch (filter.operator()) {
                case IS_NULL, IS_NOT_NULL -> true;
                case EQUALS, NOT_EQUALS, REGEX_MATCH, NOT_REGEX_MATCH, CONTAINS, NOT_CONTAINS, STARTS_WITH, ENDS_WITH,
                     LENGTH_EQUALS, LENGTH_GREATER_THAN, LENGTH_SMALLER_THAN -> type == Type.STRING;
                case BOOLEAN -> type == Type.BOOLEAN;
                case EQUALS_NUMERIC, NOT_EQUALS_NUMERIC, GREATER_THAN, SMALLER_THAN -> type == Type.NUMBER;
                default -> false;
            };
            if (!fits || filter.value() == null && filter.operator() != FilterOperator.IS_NULL
                    && filter.operator() != FilterOperator.IS_NOT_NULL) {
                throw new IllegalArgumentException("Invalid filter on field [" + filter.field() + "].");
            }

            try {
                switch (filter.operator()) {
                    case REGEX_MATCH, NOT_REGEX_MATCH -> regularExpressions.add(filter);
                    case LENGTH_EQUALS, LENGTH_GREATER_THAN, LENGTH_SMALLER_THAN, EQUALS_NUMERIC, NOT_EQUALS_NUMERIC,
                         GREATER_THAN, SMALLER_THAN -> number(filter.value());
                    default -> { }
                }
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid filter on field [" + filter.field() + "].", e);
            }

            return;
        }

        for (FilterNode item : ((FilterGroup) node).items()) {
            check(item);
        }
    }

    // Null for a group without filters, which decides nothing.
    @Nullable
    private Boolean evaluate(FilterNode node, Function<String, Object> row) {
        if (node instanceof Filter filter) {
            return matches(filter, row.apply(filter.field()));
        }

        FilterGroup group = (FilterGroup) node;
        boolean and = group.connector() == FilterGroup.Connector.AND;

        Boolean result = null;
        for (FilterNode item : group.items()) {
            Boolean of = evaluate(item, row);
            if (of == null) {
                continue;
            }

            result = result == null ? of : (and ? result && of : result || of);
        }

        if (result == null) {
            return null;
        }

        return group.negated() ? !result : result;
    }

    private boolean matches(Filter filter, @Nullable Object value) {
        String text = value == null ? null : value.toString();
        String wanted = filter.value() == null ? null : filter.value().toString();

        return switch (filter.operator()) {
            case IS_NULL -> value == null;
            case IS_NOT_NULL -> value != null;
            case EQUALS -> text != null && text.equals(wanted);
            case NOT_EQUALS -> text == null || !text.equals(wanted);
            case REGEX_MATCH -> text != null && find(filter, text);
            case NOT_REGEX_MATCH -> text == null || !find(filter, text);
            case CONTAINS -> text != null && text.contains(wanted);
            case NOT_CONTAINS -> text == null || !text.contains(wanted);
            case STARTS_WITH -> text != null && text.startsWith(wanted);
            case ENDS_WITH -> text != null && text.endsWith(wanted);
            case LENGTH_EQUALS -> text != null && length(text) == number(filter.value());
            case LENGTH_GREATER_THAN -> text != null && length(text) > number(filter.value());
            case LENGTH_SMALLER_THAN -> text != null && length(text) < number(filter.value());
            case BOOLEAN -> value != null && value.equals(Boolean.parseBoolean(wanted));
            case EQUALS_NUMERIC -> value != null && number(value) == number(filter.value());
            case NOT_EQUALS_NUMERIC -> value == null || number(value) != number(filter.value());
            case GREATER_THAN -> value != null && number(value) > number(filter.value());
            case SMALLER_THAN -> value != null && number(value) < number(filter.value());
            default -> throw new IllegalArgumentException("Invalid filter on field [" + filter.field() + "].");
        };
    }

    private boolean find(Filter filter, String text) {
        Set<String> values = matched.get(filter);
        if (values == null) {
            throw new IllegalStateException("Regular expressions were not prepared.");
        }

        return values.contains(text);
    }

    // Characters, like char_length() of FilterSql, and not the units a String is made of.
    private static int length(String text) {
        return text.codePointCount(0, text.length());
    }

    private static long number(Object value) {
        return value instanceof Number n ? n.longValue() : Long.parseLong(value.toString().trim());
    }

}
