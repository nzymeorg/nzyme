package app.nzyme.core.util.filters;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public class FilterSql {

    private static final String ASSET_TAG_SCOPE_ORGANIZATION = "asset_tag_scope_organization";
    private static final String ASSET_TAG_SCOPE_TENANT = "asset_tag_scope_tenant";

    public static FilterSqlFragment generate(Filters filters, SqlFilterProvider filterProvider) {
        Map<String, Object> bindings = Maps.newHashMap();
        List<String> where = Lists.newArrayList();
        List<String> having = Lists.newArrayList();

        for (FilterNode conjunct : conjuncts(filters.root())) {
            Rendered rendered = render(conjunct, filterProvider, bindings);
            if (rendered != null) {
                (rendered.aggregated() ? having : where).add(rendered.sql());
            }
        }

        String whereSql = where.isEmpty() ? " " : " AND (" + String.join(" AND ", where) + ") ";
        String havingSql = having.isEmpty() ? " " : " AND (" + String.join(" AND ", having) + ") ";

        if (whereSql.contains(ASSET_TAG_SCOPE_ORGANIZATION) || havingSql.contains(ASSET_TAG_SCOPE_ORGANIZATION)) {
            bindings.put(ASSET_TAG_SCOPE_ORGANIZATION, filters.scope().organizationId());
            bindings.put(ASSET_TAG_SCOPE_TENANT, filters.scope().tenantId());
        }

        bindings.putAll(filterProvider.bindings());

        return FilterSqlFragment.create(whereSql, havingSql, bindings);
    }

    // What has to hold together can be split between WHERE and HAVING. Everything else stays in one piece.
    private static List<FilterNode> conjuncts(FilterNode node) {
        if (node instanceof FilterGroup group && group.connector() == FilterGroup.Connector.AND && !group.negated()) {
            List<FilterNode> conjuncts = Lists.newArrayList();
            for (FilterNode item : group.items()) {
                conjuncts.addAll(conjuncts(item));
            }

            return conjuncts;
        }

        return List.of(node);
    }

    @Nullable
    private static Rendered render(FilterNode node, SqlFilterProvider filterProvider, Map<String, Object> bindings) {
        if (node instanceof Filter filter) {
            String bindId = UUID.randomUUID().toString().replace("-", "_");
            bindings.put(bindId, filter.value());

            GeneratedSql generatedSql = buildSql(filterProvider, bindId, filter.field(), filter.operator(),
                    filter.value());
            boolean aggregated = generatedSql.where().isEmpty();

            return new Rendered("(" + (aggregated ? generatedSql.having() : generatedSql.where()) + ")", aggregated);
        }

        FilterGroup group = (FilterGroup) node;

        // Written out, two negations would keep an index from being used.
        if (group.negated() && group.items().size() == 1
                && group.items().getFirst() instanceof FilterGroup inner && inner.negated()) {
            return render(new FilterGroup(inner.connector(), false, inner.items()), filterProvider, bindings);
        }

        List<Rendered> items = Lists.newArrayList();
        for (FilterNode item : group.items()) {
            Rendered rendered = render(item, filterProvider, bindings);
            if (rendered != null) {
                items.add(rendered);
            }
        }

        if (items.isEmpty()) {
            return null;
        }

        boolean aggregated = items.getFirst().aggregated();
        if (items.stream().anyMatch(item -> item.aggregated() != aggregated)) {
            throw new IllegalArgumentException("Filters on aggregated fields cannot share a group with filters " +
                    "on other fields.");
        }

        String sql = "(" + String.join(group.connector() == FilterGroup.Connector.AND ? " AND " : " OR ",
                items.stream().map(Rendered::sql).toList()) + ")";

        // A row a group cannot decide on, because of a NULL, is not a match of the group and so one of its negation.
        return new Rendered(group.negated() ? "(" + sql + " IS NOT TRUE)" : sql, aggregated);
    }

    private record Rendered(String sql, boolean aggregated) {}

    // Providers reject fields they do not know and operators a field does not take. Both come from the request.
    private static GeneratedSql buildSql(SqlFilterProvider filterProvider, String bindId, String fieldName,
                                         FilterOperator operator, Object value) {
        try {
            return filterProvider.buildSql(bindId, fieldName, operator, value);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid filter on field [" + fieldName + "].", e);
        }
    }

    /*
     * A negative operator matches every row its positive counterpart does not match, also a row that has no value in
     * the field. A plain <> or !~ would leave those rows out, and so would a NOT in front of a comparison.
     */
    public static String notMatching(String positive) {
        return "((" + positive + ") IS NOT TRUE)";
    }

    public static String stringMatch(String bindId, String fieldName, FilterOperator operator) {
        switch (operator) {
            case EQUALS:
                return fieldName + " = :" + bindId;
            case NOT_EQUALS:
                return notMatching(fieldName + " = :" + bindId);
            case REGEX_MATCH:
                return fieldName + " ~ :" + bindId;
            case NOT_REGEX_MATCH:
                return notMatching(fieldName + " ~ :" + bindId);
            case CONTAINS:
                return "strpos(" + fieldName + ", :" + bindId + ") > 0";
            case NOT_CONTAINS:
                return "(" + fieldName + " IS NULL OR strpos(" + fieldName + ", :" + bindId + ") = 0)";
            case STARTS_WITH:
                return "left(" + fieldName + ", char_length(:" + bindId + ")) = :" + bindId;
            case ENDS_WITH:
                return "right(" + fieldName + ", char_length(:" + bindId + ")) = :" + bindId;
            case LENGTH_EQUALS:
                return "char_length(" + fieldName + ") = :" + bindId + "::int";
            case LENGTH_GREATER_THAN:
                return "char_length(" + fieldName + ") > :" + bindId + "::int";
            case LENGTH_SMALLER_THAN:
                return "char_length(" + fieldName + ") < :" + bindId + "::int";
            case IS_NULL:
                return fieldName + " IS NULL";
            case IS_NOT_NULL:
                return fieldName + " IS NOT NULL";
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for string field [" + fieldName + "].");
        }
    }

    public static String uuidMatch(String bindId, String fieldName, FilterOperator operator) {
        switch (operator) {
            case EQUALS:
                return fieldName + " = :" + bindId + "::uuid";
            case NOT_EQUALS:
                return notMatching(fieldName + " = :" + bindId + "::uuid");
            case IS_NULL:
                return fieldName + " IS NULL";
            case IS_NOT_NULL:
                return fieldName + " IS NOT NULL";
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for UUID field [" + fieldName + "].");
        }
    }

    public static String jsonbStringMatch(String bindId, String fieldName, FilterOperator operator) {
        switch (operator) {
            case CONTAINS:
                return fieldName + " ?? :" + bindId;
            case NOT_CONTAINS:
                return notMatching(fieldName + " ?? :" + bindId);
            case IS_EMPTY:
                return fieldName + " IS NULL OR " + fieldName + " = '[]'::jsonb";
            case IS_NOT_EMPTY:
                return fieldName + " IS NOT NULL AND " + fieldName + " <> '[]'::jsonb";
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for jsonb string field [" + fieldName + "].");
        }
    }

    public static String jsonbNestedArrayMatchAny(String bindId, String fieldName, String nestedPath, FilterOperator operator) {
        String condition = "elem -> '" + nestedPath + "' ?? :" + bindId;

        switch (operator) {
            case CONTAINS:
                return "EXISTS (SELECT 1 FROM jsonb_array_elements(" + fieldName + ") AS elem WHERE " + condition + ")";
            case NOT_CONTAINS:
                return "NOT EXISTS (SELECT 1 FROM jsonb_array_elements(" + fieldName + ") AS elem WHERE " + condition + ")";
            case IS_EMPTY:
                return fieldName + " IS NULL OR " + fieldName + " = '[]'::jsonb";
            case IS_NOT_EMPTY:
                return fieldName + " IS NOT NULL AND " + fieldName + " <> '[]'::jsonb";
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for jsonb nested array field.");
        }
    }

    public static String jsonbNestedFieldMatchAny(String bindId, String fieldName, String nestedField, FilterOperator operator) {
        String condition = "elem ->> '" + nestedField + "' = :" + bindId;

        switch (operator) {
            case CONTAINS:
                return "EXISTS (SELECT 1 FROM jsonb_array_elements(" + fieldName + ") AS elem WHERE " + condition + ")";
            case NOT_CONTAINS:
                return "NOT EXISTS (SELECT 1 FROM jsonb_array_elements(" + fieldName + ") AS elem WHERE " + condition + ")";
            case IS_EMPTY:
                return "(" + fieldName + " IS NULL OR " + fieldName + " = '[]'::jsonb)";
            case IS_NOT_EMPTY:
                return "(" + fieldName + " IS NOT NULL AND " + fieldName + " <> '[]'::jsonb)";
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for jsonb nested field [" + nestedField + "].");
        }
    }

    public static String jsonbObjectKeyMatch(String bindId, String fieldName, FilterOperator operator) {
        switch (operator) {
            case CONTAINS:
                return fieldName + " ?? :" + bindId;
            case NOT_CONTAINS:
                return notMatching(fieldName + " ?? :" + bindId);
            case IS_EMPTY:
                return "(" + fieldName + " IS NULL OR " + fieldName + " = '{}'::jsonb)";
            case IS_NOT_EMPTY:
                return "(" + fieldName + " IS NOT NULL AND " + fieldName + " <> '{}'::jsonb)";
            default:
                throw new RuntimeException(
                        "Invalid operator [" + operator + "] for jsonb object key field [" + fieldName + "].");
        }
    }

    public static String textArrayStringMatch(String bindId, String fieldName, FilterOperator operator) {
        switch (operator) {
            case CONTAINS:
                return fieldName + " @> ARRAY[:" + bindId + "]::text[]";
            case NOT_CONTAINS:
                return notMatching(fieldName + " @> ARRAY[:" + bindId + "]::text[]");
            case IS_EMPTY:
                return fieldName + " IS NULL OR cardinality(" + fieldName + ") = 0";
            case IS_NOT_EMPTY:
                return fieldName + " IS NOT NULL AND cardinality(" + fieldName + ") > 0";
            default:
                throw new RuntimeException(
                        "Invalid operator [" + operator + "] for text[] field [" + fieldName + "]."
                );
        }
    }

    public static String numericMatch(String bindId, String fieldName, FilterOperator operator) {
        switch (operator) {
            case EQUALS_NUMERIC:
                return fieldName + " = :" + bindId;
            case NOT_EQUALS_NUMERIC:
                return notMatching(fieldName + " = :" + bindId);
            case GREATER_THAN:
                return fieldName + " > :" + bindId;
            case SMALLER_THAN:
                return fieldName + " < :" + bindId;
            case IS_NULL:
                return fieldName + " IS NULL";
            case IS_NOT_NULL:
                return fieldName + " IS NOT NULL";
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for numeric field [" + fieldName + "].");
        }
    }

    // The condition does not know the tenant of the list: that the tag is one the user has access to is checked by
    // AssetTagFilterGuard. The tag is compared as text, so that a value that is no UUID matches nothing.
    public static String assetTagMatch(String bindId, String macFieldName, FilterOperator operator) {
        String tagged = "SELECT tag_asset.mac FROM assets AS tag_asset " +
                "JOIN assets_tag_assignments AS tag_assignment ON tag_assignment.asset_id = tag_asset.id " +
                "JOIN assets_tags AS tag_definition ON tag_definition.id = tag_assignment.tag_id " +
                "WHERE tag_definition.uuid::text = lower(:" + bindId + ") " +
                "AND :" + ASSET_TAG_SCOPE_ORGANIZATION + " IN ('" + FilterScope.ANY + "', tag_definition.organization_id::text) " +
                "AND :" + ASSET_TAG_SCOPE_TENANT + " IN ('" + FilterScope.ANY + "', tag_definition.tenant_id::text)";

        switch (operator) {
            case EQUALS:
                return macFieldName + " IN (" + tagged + ")";
            case NOT_EQUALS:
                return "(" + macFieldName + " IS NULL OR " + macFieldName + " NOT IN (" + tagged + "))";
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for the tag of [" + macFieldName + "].");
        }
    }

    public static String macAddressMatch(String bindId, String fieldName, FilterOperator operator) {
        switch (operator) {
            case EQUALS:
                return fieldName + " = :" + bindId;
            case NOT_EQUALS:
                return notMatching(fieldName + " = :" + bindId);
            case REGEX_MATCH:
                return fieldName + " ~ :" + bindId;
            case NOT_REGEX_MATCH:
                return notMatching(fieldName + " ~ :" + bindId);
            case CONTAINS:
                return "strpos(" + fieldName + ", :" + bindId + ") > 0";
            case NOT_CONTAINS:
                return "(" + fieldName + " IS NULL OR strpos(" + fieldName + ", :" + bindId + ") = 0)";
            case STARTS_WITH:
                return "left(" + fieldName + ", char_length(:" + bindId + ")) = :" + bindId;
            case ENDS_WITH:
                return "right(" + fieldName + ", char_length(:" + bindId + ")) = :" + bindId;
            case IS_NULL:
                return fieldName + " IS NULL";
            case IS_NOT_NULL:
                return fieldName + " IS NOT NULL";
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for string field [" + fieldName + "].");
        }
    }

    public static String ipAddressMatch(String bindId, String fieldName, FilterOperator operator) {
        switch (operator) {
            case EQUALS:
                return "host(" + fieldName + ") = host(:" + bindId + "::inet)";
            case NOT_EQUALS:
                return notMatching("host(" + fieldName + ") = host(:" + bindId + "::inet)");
            case REGEX_MATCH:
                return "host(" + fieldName + ") ~ :" + bindId;
            case NOT_REGEX_MATCH:
                return notMatching("host(" + fieldName + ") ~ :" + bindId);
            case CONTAINS:
            case NOT_CONTAINS:
            case STARTS_WITH:
            case ENDS_WITH:
                return ipAddressTextMatch(bindId, "host(" + fieldName + ")", operator);
            case IN_CIDR:
                return fieldName + " <<= :" + bindId + "::cidr";
            case NOT_IN_CIDR:
                return notMatching(fieldName + " <<= :" + bindId + "::cidr");
            case IS_PRIVATE:
                return "(" + fieldName + " <<= '10.0.0.0/8'::cidr OR "
                        + fieldName + " <<= '172.16.0.0/12'::cidr OR "
                        + fieldName + " <<= '192.168.0.0/16'::cidr OR "
                        + fieldName + " <<= 'fc00::/7'::cidr)";
            case IS_NOT_PRIVATE:
                return "NOT (" + fieldName + " <<= '10.0.0.0/8'::cidr OR "
                        + fieldName + " <<= '172.16.0.0/12'::cidr OR "
                        + fieldName + " <<= '192.168.0.0/16'::cidr OR "
                        + fieldName + " <<= 'fc00::/7'::cidr)";
            case IS_CGNAT:
                return fieldName + " <<= '100.64.0.0/10'::cidr";
            case IS_NOT_CGNAT:
                return "NOT (" + fieldName + " <<= '100.64.0.0/10'::cidr)";
            case IS_LINK_LOCAL:
                return "(" + fieldName + " <<= '169.254.0.0/16'::cidr OR " + fieldName + " <<= 'fe80::/10'::cidr)";
            case IS_NOT_LINK_LOCAL:
                return "NOT (" + fieldName + " <<= '169.254.0.0/16'::cidr OR " + fieldName + " <<= 'fe80::/10'::cidr)";
            case IS_IPV4:
                return "family(" + fieldName + ") = 4";
            case IS_IPV6:
                return "family(" + fieldName + ") = 6";
            case IS_NULL:
                return fieldName + " IS NULL";
            case IS_NOT_NULL:
                return fieldName + " IS NOT NULL";
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for IP address " +
                        "field [" + fieldName + "].");
        }
    }

    // PostgreSQL writes addresses in lower case, so only the value is lowered.
    public static String ipAddressTextMatch(String bindId, String text, FilterOperator operator) {
        String value = "lower(:" + bindId + ")";

        switch (operator) {
            case CONTAINS:
                return "strpos(" + text + ", " + value + ") > 0";
            case NOT_CONTAINS:
                return notMatching("strpos(" + text + ", " + value + ") > 0");
            case STARTS_WITH:
                return "left(" + text + ", char_length(:" + bindId + ")) = " + value;
            case ENDS_WITH:
                return "right(" + text + ", char_length(:" + bindId + ")) = " + value;
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for the text of an IP address.");
        }
    }

    public static String booleanMatch(String bindId, String fieldName, FilterOperator operator) {
        switch (operator) {
            case BOOLEAN:
                return fieldName + " = :" + bindId;
            case IS_NULL:
                return fieldName + " IS NULL";
            case IS_NOT_NULL:
                return fieldName + " IS NOT NULL";
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for boolean field [" + fieldName + "].");
        }
    }

    public static String anyStringMatch(String bindId, String fieldName, FilterOperator operator) {
        switch (operator) {
            case EQUALS:
            case CONTAINS:
            case REGEX_MATCH:
            case STARTS_WITH:
            case ENDS_WITH:
            case LENGTH_EQUALS:
            case LENGTH_GREATER_THAN:
            case LENGTH_SMALLER_THAN:
                return anyRowMatches(stringMatch(bindId, fieldName, operator));
            case NOT_EQUALS:
                return noRowMatches(stringMatch(bindId, fieldName, FilterOperator.EQUALS));
            case NOT_CONTAINS:
                return noRowMatches(stringMatch(bindId, fieldName, FilterOperator.CONTAINS));
            case NOT_REGEX_MATCH:
                return noRowMatches(stringMatch(bindId, fieldName, FilterOperator.REGEX_MATCH));
            case IS_EMPTY:
                return "count(" + fieldName + ") = 0";
            case IS_NOT_EMPTY:
                return "count(" + fieldName + ") > 0";
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for multi-value " +
                        "string field [" + fieldName + "].");
        }
    }

    public static String anyIpAddressMatch(String bindId, String fieldName, FilterOperator operator) {
        switch (operator) {
            case EQUALS:
                return anyRowMatches(fieldName + " = :" + bindId + "::inet");
            case NOT_EQUALS:
                return noRowMatches(fieldName + " = :" + bindId + "::inet");
            case REGEX_MATCH:
                return anyRowMatches("host(" + fieldName + ") ~ :" + bindId);
            case NOT_REGEX_MATCH:
                return noRowMatches("host(" + fieldName + ") ~ :" + bindId);
            case IN_CIDR:
                return anyRowMatches(fieldName + " <<= :" + bindId + "::cidr");
            case NOT_IN_CIDR:
                return noRowMatches(fieldName + " <<= :" + bindId + "::cidr");
            case CONTAINS:
            case STARTS_WITH:
            case ENDS_WITH:
            case IS_PRIVATE:
            case IS_NOT_PRIVATE:
            case IS_CGNAT:
            case IS_LINK_LOCAL:
            case IS_IPV4:
            case IS_IPV6:
                return anyRowMatches(ipAddressMatch(bindId, fieldName, operator));
            case NOT_CONTAINS:
                return noRowMatches(ipAddressMatch(bindId, fieldName, FilterOperator.CONTAINS));
            case IS_NOT_CGNAT:
                return noRowMatches(ipAddressMatch(bindId, fieldName, FilterOperator.IS_CGNAT));
            case IS_NOT_LINK_LOCAL:
                return noRowMatches(ipAddressMatch(bindId, fieldName, FilterOperator.IS_LINK_LOCAL));
            case IS_EMPTY:
                return "count(" + fieldName + ") = 0";
            case IS_NOT_EMPTY:
                return "count(" + fieldName + ") > 0";
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for multi-value " +
                        "IP address field [" + fieldName + "].");
        }
    }

    public static String anyArrayIpAddressMatch(String bindId, String fieldName, FilterOperator operator) {
        String ip = "x.ip::inet";

        switch (operator) {
            case EQUALS:
            case REGEX_MATCH:
            case CONTAINS:
            case STARTS_WITH:
            case ENDS_WITH:
            case IN_CIDR:
            case IS_PRIVATE:
            case IS_NOT_PRIVATE:
            case IS_CGNAT:
            case IS_LINK_LOCAL:
            case IS_IPV4:
            case IS_IPV6:
                return anyElementMatches(fieldName, ipAddressMatch(bindId, ip, operator));
            case IS_NOT_CGNAT:
                return noElementMatches(fieldName, ipAddressMatch(bindId, ip, FilterOperator.IS_CGNAT));
            case IS_NOT_LINK_LOCAL:
                return noElementMatches(fieldName, ipAddressMatch(bindId, ip, FilterOperator.IS_LINK_LOCAL));
            case NOT_EQUALS:
                return noElementMatches(fieldName, ipAddressMatch(bindId, ip, FilterOperator.EQUALS));
            case NOT_REGEX_MATCH:
                return noElementMatches(fieldName, ipAddressMatch(bindId, ip, FilterOperator.REGEX_MATCH));
            case NOT_CONTAINS:
                return noElementMatches(fieldName, ipAddressMatch(bindId, ip, FilterOperator.CONTAINS));
            case NOT_IN_CIDR:
                return noElementMatches(fieldName, ipAddressMatch(bindId, ip, FilterOperator.IN_CIDR));
            case IS_EMPTY:
                return "COALESCE(cardinality(" + fieldName + "), 0) = 0";
            case IS_NOT_EMPTY:
                return "COALESCE(cardinality(" + fieldName + "), 0) > 0";
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for IP address " +
                        "array field [" + fieldName + "].");
        }
    }

    private static String anyElementMatches(String arrayField, String condition) {
        return "EXISTS (SELECT 1 FROM unnest(" + arrayField + ") AS x(ip) WHERE " + condition + ")";
    }

    private static String noElementMatches(String arrayField, String condition) {
        return "NOT " + anyElementMatches(arrayField, condition);
    }

    private static String anyRowMatches(String condition) {
        return "COALESCE(bool_or(" + condition + "), false)";
    }

    private static String noRowMatches(String condition) {
        return "NOT COALESCE(bool_or(" + condition + "), false)";
    }

}
