package app.nzyme.core.assets;

import app.nzyme.core.util.filters.FilterOperator;

import static app.nzyme.core.util.filters.FilterSql.stringMatch;

public final class AssetMdnsFilterSql {

    private AssetMdnsFilterSql() { }

    private static final String TXT_STRINGS = "jsonb_array_elements_text(CASE WHEN jsonb_typeof(mdns.txt) = 'array' " +
            "THEN mdns.txt ELSE '[]'::jsonb END) AS txt(value)";

    private static String services(String assetAlias) {
        return "SELECT 1 FROM assets_mdns_services AS mdns " +
                "WHERE mdns.organization_id = " + assetAlias + ".organization_id " +
                "AND mdns.tenant_id = " + assetAlias + ".tenant_id AND mdns.mac = " + assetAlias + ".mac";
    }

    public static String service(String bindId, String assetAlias, FilterOperator operator) {
        String services = services(assetAlias);

        return match(services, services, operator, positive -> textMatch(bindId, "mdns.service_type", positive));
    }

    public static String instance(String bindId, String assetAlias, FilterOperator operator) {
        String instances = services(assetAlias) + " AND mdns.instance <> ''";

        return match(instances, instances, operator, positive -> textMatch(bindId, "mdns.instance", positive));
    }

    public static String txt(String bindId, String assetAlias, FilterOperator operator) {
        String services = services(assetAlias);
        String withStrings = services + " AND jsonb_typeof(mdns.txt) = 'array' AND mdns.txt <> '[]'::jsonb";

        return match(services, withStrings, operator, positive -> {
            String anyString = "EXISTS (SELECT 1 FROM " + TXT_STRINGS + " WHERE " +
                    textMatch(bindId, "txt.value", positive) + ")";

            return switch (positive) {
                case EQUALS, CONTAINS, STARTS_WITH, ENDS_WITH -> inRecordText(bindId) + " AND " + anyString;
                default -> anyString;
            };
        });
    }

    /*
     * Taking a record apart into its strings is what costs. The text of the whole record, in which a quote and a
     * backslash are written with a backslash in front, rules out most records before that.
     */
    public static String inRecordText(String bindId) {
        return "strpos(lower(mdns.txt::text), replace(replace(lower(:" + bindId + "), chr(92), chr(92) || chr(92)), " +
                "chr(34), chr(92) || chr(34))) > 0";
    }

    private interface Condition {
        String of(FilterOperator positive);
    }

    // A negated operator holds when no entry of the asset matches, also when it has none at all.
    private static String match(String base, String withValue, FilterOperator operator, Condition condition) {
        return switch (operator) {
            case EQUALS, CONTAINS, REGEX_MATCH, STARTS_WITH, ENDS_WITH, LENGTH_EQUALS, LENGTH_GREATER_THAN,
                 LENGTH_SMALLER_THAN -> "EXISTS (" + base + " AND " + condition.of(operator) + ")";
            case NOT_EQUALS -> "NOT EXISTS (" + base + " AND " + condition.of(FilterOperator.EQUALS) + ")";
            case NOT_CONTAINS -> "NOT EXISTS (" + base + " AND " + condition.of(FilterOperator.CONTAINS) + ")";
            case NOT_REGEX_MATCH -> "NOT EXISTS (" + base + " AND " + condition.of(FilterOperator.REGEX_MATCH) + ")";
            case IS_EMPTY, IS_NULL -> "NOT EXISTS (" + withValue + ")";
            case IS_NOT_EMPTY, IS_NOT_NULL -> "EXISTS (" + withValue + ")";
            default -> throw new RuntimeException("Invalid operator [" + operator + "] for mDNS data of an asset.");
        };
    }

    private static String textMatch(String bindId, String field, FilterOperator positive) {
        String column = "lower(" + field + ")";
        String value = "lower(:" + bindId + ")";

        return switch (positive) {
            case EQUALS -> column + " = " + value;
            case CONTAINS -> "strpos(" + column + ", " + value + ") > 0";
            case STARTS_WITH -> "left(" + column + ", char_length(:" + bindId + ")) = " + value;
            case ENDS_WITH -> "right(" + column + ", char_length(:" + bindId + ")) = " + value;
            case REGEX_MATCH -> field + " ~* :" + bindId;
            default -> stringMatch(bindId, field, positive);
        };
    }

}
