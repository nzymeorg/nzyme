package app.nzyme.core.util.filters;

import app.nzyme.core.ethernet.l4.filters.L4Filters;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;

import static org.testng.Assert.*;

public class FilterSqlTest {

    private static Filters filters(String field, FilterOperator operator, Object value) {
        return Filters.create(Map.of(field, List.of(Filter.create(field, operator, value, value))));
    }

    @Test
    public void testKnownFieldGeneratesSql() {
        FilterSqlFragment sql = FilterSql.generate(
                filters("destination_port", FilterOperator.EQUALS_NUMERIC, 443L), new L4Filters());

        assertTrue(sql.whereSql().contains("destination_port"));
        assertEquals(sql.bindings().size(), 1);
    }

    @Test
    public void testUnknownFieldIsAnInvalidArgument() {
        assertThrows(IllegalArgumentException.class, () -> FilterSql.generate(
                filters("no_such_field", FilterOperator.EQUALS, "x"), new L4Filters()));
    }

    private static Filter port(long port) {
        return Filter.create("destination_port", FilterOperator.EQUALS_NUMERIC, port, port);
    }

    private static Filter bytes(long bytes) {
        return Filter.create("bytes_tx_count", FilterOperator.GREATER_THAN, bytes, bytes);
    }

    private static Filter duration(long ms) {
        return Filter.create("duration", FilterOperator.GREATER_THAN, ms, ms);
    }

    private static String shape(FilterGroup root) {
        FilterSqlFragment sql = FilterSql.generate(Filters.create(root, FilterScope.none()), new L4Filters());

        return (sql.whereSql() + "|" + sql.havingSql()).replaceAll(":[0-9a-f_]{36}", "?");
    }

    @Test
    public void testFiltersOfOneFieldAreAlternativesAndFieldsHaveToMatchTogether() {
        Map<String, List<Filter>> fields = new java.util.LinkedHashMap<>();
        fields.put("destination_port", List.of(port(22), port(53)));
        fields.put("bytes_tx_count", List.of(bytes(1000)));

        FilterSqlFragment sql = FilterSql.generate(Filters.create(fields), new L4Filters());

        assertEquals(sql.whereSql().replaceAll(":[0-9a-f_]{36}", "?"),
                " AND (((destination_port = ?) OR (destination_port = ?)) AND ((bytes_tx_count > ?))) ");
        assertEquals(sql.havingSql(), " ");
        assertEquals(sql.bindings().size(), 3);
    }

    @Test
    public void testGroupsNest() {
        FilterGroup root = FilterGroup.and(List.of(
                FilterGroup.or(List.of(
                        FilterGroup.and(List.of(port(22), bytes(10))),
                        FilterGroup.and(List.of(port(53), bytes(1)))
                )),
                port(443)
        ));

        assertEquals(shape(root), " AND ((((destination_port = ?) AND (bytes_tx_count > ?)) OR "
                + "((destination_port = ?) AND (bytes_tx_count > ?))) AND (destination_port = ?)) | ");
    }

    @Test
    public void testNegatedGroupMatchesWhatTheGroupDoesNot() {
        FilterGroup root = FilterGroup.and(List.of(
                new FilterGroup(FilterGroup.Connector.OR, true, List.of(port(22), port(23)))
        ));

        assertEquals(shape(root), " AND ((((destination_port = ?) OR (destination_port = ?)) IS NOT TRUE)) | ");
    }

    @Test
    public void testNegativeOperatorsMatchWhatTheirCounterpartDoesNot() {
        assertEquals(FilterSql.stringMatch("b", "f", FilterOperator.NOT_EQUALS), "((f = :b) IS NOT TRUE)");
        assertEquals(FilterSql.stringMatch("b", "f", FilterOperator.NOT_REGEX_MATCH), "((f ~ :b) IS NOT TRUE)");
        assertEquals(FilterSql.numericMatch("b", "f", FilterOperator.NOT_EQUALS_NUMERIC), "((f = :b) IS NOT TRUE)");
        assertEquals(FilterSql.macAddressMatch("b", "f", FilterOperator.NOT_EQUALS), "((f = :b) IS NOT TRUE)");
        assertEquals(FilterSql.ipAddressMatch("b", "f", FilterOperator.NOT_EQUALS),
                "((host(f) = host(:b::inet)) IS NOT TRUE)");
        assertEquals(FilterSql.ipAddressMatch("b", "f", FilterOperator.NOT_IN_CIDR), "((f <<= :b::cidr) IS NOT TRUE)");
        assertEquals(FilterSql.jsonbStringMatch("b", "f", FilterOperator.NOT_CONTAINS), "((f ?? :b) IS NOT TRUE)");
        assertEquals(FilterSql.textArrayStringMatch("b", "f", FilterOperator.NOT_CONTAINS),
                "((f @> ARRAY[:b]::text[]) IS NOT TRUE)");
        assertEquals(FilterSql.uuidMatch("b", "f", FilterOperator.NOT_EQUALS), "((f = :b::uuid) IS NOT TRUE)");
    }

    @Test
    public void testIpAddressesAreMatchedAsTextInLowerCase() {
        assertEquals(FilterSql.ipAddressMatch("b", "f", FilterOperator.STARTS_WITH),
                "left(host(f), char_length(:b)) = lower(:b)");
        assertEquals(FilterSql.ipAddressMatch("b", "f", FilterOperator.ENDS_WITH),
                "right(host(f), char_length(:b)) = lower(:b)");
        assertEquals(FilterSql.ipAddressMatch("b", "f", FilterOperator.CONTAINS), "strpos(host(f), lower(:b)) > 0");
        assertEquals(FilterSql.ipAddressMatch("b", "f", FilterOperator.NOT_CONTAINS),
                "((strpos(host(f), lower(:b)) > 0) IS NOT TRUE)");
    }

    @Test
    public void testTextOperatorsOnSeveralIpAddressesHoldIfOneAddressMatches() {
        for (FilterOperator operator : new FilterOperator[]{FilterOperator.STARTS_WITH, FilterOperator.ENDS_WITH,
                FilterOperator.CONTAINS}) {
            String one = FilterSql.ipAddressMatch("b", "f", operator);
            String element = FilterSql.ipAddressMatch("b", "x.ip::inet", operator);

            assertEquals(FilterSql.anyIpAddressMatch("b", "f", operator),
                    "COALESCE(bool_or(" + one + "), false)", operator.name());
            assertEquals(FilterSql.anyArrayIpAddressMatch("b", "f", operator),
                    "EXISTS (SELECT 1 FROM unnest(f) AS x(ip) WHERE " + element + ")", operator.name());
        }

        assertEquals(FilterSql.anyIpAddressMatch("b", "f", FilterOperator.NOT_CONTAINS),
                "NOT COALESCE(bool_or(strpos(host(f), lower(:b)) > 0), false)");
        assertEquals(FilterSql.anyArrayIpAddressMatch("b", "f", FilterOperator.NOT_CONTAINS),
                "NOT EXISTS (SELECT 1 FROM unnest(f) AS x(ip) WHERE strpos(host(x.ip::inet), lower(:b)) > 0)");
    }

    @Test
    public void testIpAddressesHaveNoLength() {
        assertThrows(RuntimeException.class, () -> FilterSql.ipAddressMatch("b", "f", FilterOperator.LENGTH_EQUALS));
    }

    @Test
    public void testNegationOfANegationIsTheGroupItself() {
        FilterGroup inner = new FilterGroup(FilterGroup.Connector.OR, true, List.of(port(22), port(23)));
        FilterGroup root = FilterGroup.and(List.of(new FilterGroup(FilterGroup.Connector.AND, true, List.of(inner))));

        assertEquals(shape(root), " AND (((destination_port = ?) OR (destination_port = ?))) | ");
    }

    @Test
    public void testRootThatIsNoPlainAndGroupIsOneCondition() {
        assertEquals(shape(FilterGroup.or(List.of(port(22), bytes(5)))),
                " AND (((destination_port = ?) OR (bytes_tx_count > ?))) | ");
    }

    @Test
    public void testEmptyGroupsAreNoCondition() {
        assertEquals(shape(FilterGroup.and(List.of())), " | ");
        assertEquals(shape(FilterGroup.and(List.of(FilterGroup.or(List.of()), port(22)))),
                " AND ((destination_port = ?)) | ");
    }

    @Test
    public void testAggregatedFieldsGoToHavingWhenTheyOnlyHaveToHoldTogetherWithOthers() {
        FilterGroup root = FilterGroup.and(List.of(port(22), FilterGroup.and(List.of(duration(5), bytes(1)))));

        assertEquals(shape(root), " AND ((destination_port = ?) AND (bytes_tx_count > ?)) | AND (("
                + "(EXTRACT(EPOCH FROM (MAX(most_recent_segment_time) - MIN(start_time))) * 1000) > ?)) ");
    }

    @Test
    public void testAggregatedFieldCannotBeAnAlternativeToAnotherField() {
        assertThrows(IllegalArgumentException.class,
                () -> shape(FilterGroup.and(List.of(FilterGroup.or(List.of(port(22), duration(5)))))));
        assertThrows(IllegalArgumentException.class, () -> shape(FilterGroup.and(List.of(
                new FilterGroup(FilterGroup.Connector.AND, true, List.of(port(22), duration(5)))))));
    }

    @Test
    public void testAggregatedFieldsCanBeAlternativesToEachOther() {
        assertEquals(shape(FilterGroup.and(List.of(FilterGroup.or(List.of(duration(5), duration(9)))))),
                " | AND ((((EXTRACT(EPOCH FROM (MAX(most_recent_segment_time) - MIN(start_time))) * 1000) > ?) OR "
                        + "((EXTRACT(EPOCH FROM (MAX(most_recent_segment_time) - MIN(start_time))) * 1000) > ?))) ");
    }

    @Test
    public void testOperatorTheFieldDoesNotTakeIsAnInvalidArgument() {
        assertThrows(IllegalArgumentException.class, () -> FilterSql.generate(
                filters("destination_port", FilterOperator.REGEX_MATCH, "x"), new L4Filters()));
    }

}
