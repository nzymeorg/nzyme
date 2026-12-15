package app.nzyme.core.assets.recognition;

import app.nzyme.core.util.filters.FilterOperator;

import static app.nzyme.core.util.filters.FilterSql.booleanMatch;
import static app.nzyme.core.util.filters.FilterSql.stringMatch;

public final class RecognitionFilterSql {

    private RecognitionFilterSql() { }

    private static String recognitions(String assetAlias) {
        return "SELECT 1 FROM assets_recognitions AS rec WHERE rec.organization_id = " + assetAlias + ".organization_id " +
                "AND rec.tenant_id = " + assetAlias + ".tenant_id AND rec.mac = " + assetAlias + ".mac " +
                "AND rec.ended_at IS NULL";
    }

    public static String device(String bindId, String assetAlias, FilterOperator operator) {
        return match(assetAlias, operator, positive ->
                "(" + stringMatch(bindId, "rec.definition_name", positive) + " OR EXISTS (SELECT 1 FROM " +
                        "jsonb_array_elements_text(rec.ancestor_names) AS ancestor(name) WHERE " +
                        stringMatch(bindId, "ancestor.name", positive) + "))");
    }

    public static String category(String bindId, String assetAlias, FilterOperator operator) {
        return match(assetAlias, operator, positive -> stringMatch(bindId, "rec.category_name", positive));
    }

    public static String vendor(String bindId, String assetAlias, FilterOperator operator) {
        return match(assetAlias, operator, positive -> stringMatch(bindId, "rec.vendor", positive));
    }

    public static String vampire(String bindId, String assetAlias, FilterOperator operator) {
        return booleanMatch(bindId, "EXISTS (" + recognitions(assetAlias) + " AND rec.vampire)", operator);
    }

    public static String conflicting(String bindId, String assetAlias, FilterOperator operator) {
        return booleanMatch(bindId, "EXISTS (" + recognitions(assetAlias) + " AND rec.conflicting)", operator);
    }

    private interface Condition {
        String of(FilterOperator positive);
    }

    // A negated operator holds when no recognition of the asset matches, also when it has none at all.
    private static String match(String assetAlias, FilterOperator operator, Condition condition) {
        String base = recognitions(assetAlias);

        return switch (operator) {
            case EQUALS, CONTAINS, REGEX_MATCH, STARTS_WITH, ENDS_WITH, LENGTH_EQUALS, LENGTH_GREATER_THAN,
                 LENGTH_SMALLER_THAN -> "EXISTS (" + base + " AND " + condition.of(operator) + ")";
            case NOT_EQUALS -> "NOT EXISTS (" + base + " AND " + condition.of(FilterOperator.EQUALS) + ")";
            case NOT_CONTAINS -> "NOT EXISTS (" + base + " AND " + condition.of(FilterOperator.CONTAINS) + ")";
            case NOT_REGEX_MATCH -> "NOT EXISTS (" + base + " AND " + condition.of(FilterOperator.REGEX_MATCH) + ")";
            case IS_EMPTY, IS_NULL -> "NOT EXISTS (" + base + ")";
            case IS_NOT_EMPTY, IS_NOT_NULL -> "EXISTS (" + base + ")";
            default -> throw new RuntimeException("Invalid operator [" + operator + "] for a recognized device.");
        };
    }

}
