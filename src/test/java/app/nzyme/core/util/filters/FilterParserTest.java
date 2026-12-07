package app.nzyme.core.util.filters;

import org.testng.annotations.Test;

import java.util.List;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertThrows;
import static org.testng.Assert.assertTrue;

public class FilterParserTest {

    private static final String PORT
            = "{\"field\":\"destination_port\",\"operator\":\"equals_numeric\",\"value\":\"22\"}";

    private static FilterGroup parse(String json) {
        return FilterParser.parseFiltersQueryParameter(json, FilterScope.none()).root();
    }

    @Test
    public void testNothingIsNoFilter() {
        assertTrue(parse(null).items().isEmpty());
        assertTrue(parse("").items().isEmpty());
        assertTrue(parse("{}").items().isEmpty());
        assertTrue(parse("null").items().isEmpty());
    }

    @Test
    public void testMapOfFieldsIsReadAsAlternativesPerField() {
        FilterGroup root = parse("{\"destination_port\":["
                + "{\"field\":\"destination_port\",\"operator\":\"equals_numeric\",\"value\":\"22\"},"
                + "{\"field\":\"destination_port\",\"operator\":\"equals_numeric\",\"value\":\"53\"}],"
                + "\"source_address\":[{\"field\":\"source_address\",\"operator\":\"equals\",\"value\":\"10.0.0.1\"}]}");

        assertEquals(root.connector(), FilterGroup.Connector.AND);
        assertFalse(root.negated());
        assertEquals(root.items().size(), 2);

        FilterGroup ports = (FilterGroup) root.items().get(0);
        assertEquals(ports.connector(), FilterGroup.Connector.OR);
        assertEquals(ports.items().size(), 2);
        assertEquals(((Filter) ports.items().get(1)).value(), 53L);

        FilterGroup addresses = (FilterGroup) root.items().get(1);
        assertEquals(((Filter) addresses.items().get(0)).operator(), FilterOperator.EQUALS);
    }

    @Test
    public void testGroupsAreRead() {
        FilterGroup root = parse("{\"op\":\"and\",\"items\":["
                + "{\"op\":\"OR\",\"not\":true,\"items\":["
                + "{\"field\":\"destination_port\",\"operator\":\"equals_numeric\",\"value\":\"22\",\"name\":\"x\"},"
                + "{\"op\":\"and\",\"items\":[" + PORT + "]}]},"
                + "{\"field\":\"source_address\",\"operator\":\"is_private\",\"value\":\"\"}]}");

        assertEquals(root.connector(), FilterGroup.Connector.AND);
        assertEquals(root.items().size(), 2);

        FilterGroup first = (FilterGroup) root.items().get(0);
        assertEquals(first.connector(), FilterGroup.Connector.OR);
        assertTrue(first.negated());
        assertEquals(((Filter) first.items().get(0)).field(), "destination_port");
        assertEquals(((FilterGroup) first.items().get(1)).items().size(), 1);

        assertEquals(((Filter) root.items().get(1)).operator(), FilterOperator.IS_PRIVATE);
    }

    @Test
    public void testWhatIsStoredIsReadBackTheSame() {
        Filter port = Filter.create("destination_port", FilterOperator.EQUALS_NUMERIC, 22L, 22L);
        Filter state = Filter.create("state", FilterOperator.EQUALS, "ACTIVE", "ACTIVE");
        FilterGroup root = FilterGroup.and(List.of(
                new FilterGroup(FilterGroup.Connector.OR, true, List.of(port, FilterGroup.and(List.of(state)))),
                port
        ));

        String stored = FilterParser.serialize(Filters.create(root, FilterScope.none()));
        FilterGroup read = parse(stored);

        assertEquals(FilterParser.serialize(Filters.create(read, FilterScope.none())), stored);
        assertEquals(((Filter) ((FilterGroup) read.items().get(0)).items().get(0)).value(), 22L);
        assertTrue(((FilterGroup) read.items().get(0)).negated());
    }

    // Monitors from before groups existed hold the conditions the way the node wrote them down.
    @Test
    public void testStoredMapOfFieldsIsRead() {
        FilterGroup root = parse("{\"destination_port\":[{\"field\":\"destination_port\","
                + "\"operator\":\"EQUALS_NUMERIC\",\"value\":22,\"untransformed_value\":22}]}");

        Filter port = (Filter) ((FilterGroup) root.items().get(0)).items().get(0);
        assertEquals(port.operator(), FilterOperator.EQUALS_NUMERIC);
        assertEquals(port.value(), 22L);
    }

    @Test
    public void testOperatorsOfListsAreReadAsWhatTheyCompareWith() {
        FilterGroup root = parse("{\"op\":\"or\",\"items\":["
                + "{\"field\":\"state\",\"operator\":\"l4_session_state_equals\",\"value\":\"ACTIVE\"},"
                + "{\"field\":\"state\",\"operator\":\"l4_session_state_not_equals\",\"value\":\"REFUSED\"}]}");

        assertEquals(((Filter) root.items().get(0)).operator(), FilterOperator.EQUALS);
        assertEquals(((Filter) root.items().get(1)).operator(), FilterOperator.NOT_EQUALS);
    }

    @Test
    public void testNestingIsLimited() {
        String condition = "{\"field\":\"destination_port\",\"operator\":\"equals_numeric\",\"value\":\"22\"}";

        String json = condition;
        for (int i = 0; i < FilterParser.MAX_DEPTH; i++) {
            json = "{\"op\":\"and\",\"items\":[" + json + "]}";
        }
        parse(json);

        String tooDeep = "{\"op\":\"and\",\"items\":[" + json + "]}";
        assertThrows(IllegalArgumentException.class, () -> parse(tooDeep));
    }

    @Test
    public void testNumberOfConditionsIsLimited() {
        String condition = "{\"field\":\"destination_port\",\"operator\":\"equals_numeric\",\"value\":\"22\"}";
        String most = String.join(",", java.util.Collections.nCopies(FilterParser.MAX_CONDITIONS, condition));

        parse("{\"op\":\"or\",\"items\":[" + most + "]}");
        parse("{\"destination_port\":[" + most + "]}");

        assertThrows(IllegalArgumentException.class,
                () -> parse("{\"op\":\"or\",\"items\":[" + most + "," + condition + "]}"));
        assertThrows(IllegalArgumentException.class,
                () -> parse("{\"destination_port\":[" + most + "," + condition + "]}"));
    }

    @Test
    public void testWhatIsNotExactlyAGroupIsRefused() {
        for (String negation : List.of("\"true\"", "\"TRUE\"", "1", "0", "null", "{}", "[true]")) {
            assertThrows(IllegalArgumentException.class,
                    () -> parse("{\"op\":\"and\",\"not\":" + negation + ",\"items\":[" + PORT + "]}"));
        }

        assertTrue(parse("{\"op\":\"and\",\"items\":[{\"op\":\"or\",\"not\":true,\"items\":[" + PORT + "]}]}")
                .items().getFirst() instanceof FilterGroup group && group.negated());

        // A condition that also looks like a group must not disappear as an empty group.
        assertThrows(IllegalArgumentException.class, () -> parse("{\"op\":\"and\",\"items\":[{\"field\":"
                + "\"destination_port\",\"operator\":\"equals_numeric\",\"value\":\"22\",\"op\":\"and\",\"items\":[]}]}"));
        assertThrows(IllegalArgumentException.class,
                () -> parse("{\"op\":\"and\",\"items\":[{\"op\":\"or\"}]}"));
        assertThrows(IllegalArgumentException.class,
                () -> parse("{\"op\":\"and\",\"items\":[{\"items\":[" + PORT + "]}]}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"op\":1,\"items\":[" + PORT + "]}"));
    }

    @Test
    public void testOnlyNoFiltersAtAllAreAnEmptyGroup() {
        assertTrue(parse("{\"op\":\"and\",\"items\":[]}").items().isEmpty());

        assertThrows(IllegalArgumentException.class,
                () -> parse("{\"op\":\"and\",\"items\":[" + PORT + ",{\"op\":\"or\",\"items\":[]}]}"));
        assertThrows(IllegalArgumentException.class,
                () -> parse("{\"op\":\"and\",\"items\":[{\"op\":\"or\",\"not\":true,\"items\":[]}]}"));
    }

    @Test
    public void testNumberOfRegularExpressionsIsLimited() {
        String regex = "{\"field\":\"fingerprint\",\"operator\":\"regex_match\",\"value\":\"^a\"}";
        String notRegex = "{\"field\":\"fingerprint\",\"operator\":\"not_regex_match\",\"value\":\"^a\"}";
        String most = String.join(",", java.util.Collections.nCopies(FilterParser.MAX_REGEX_CONDITIONS - 1, regex));

        parse("{\"op\":\"or\",\"items\":[" + most + "," + notRegex + "," + PORT + "]}");
        parse("{\"fingerprint\":[" + most + "," + notRegex + "]}");

        assertThrows(IllegalArgumentException.class,
                () -> parse("{\"op\":\"or\",\"items\":[" + most + "," + notRegex + "," + regex + "]}"));
        assertThrows(IllegalArgumentException.class,
                () -> parse("{\"fingerprint\":[" + most + "," + regex + "],\"session_key\":[" + notRegex + "]}"));
    }

    @Test
    public void testLengthIsAnInteger() {
        assertEquals(((Filter) parse("{\"op\":\"and\",\"items\":[{\"field\":\"fingerprint\",\"operator\":"
                + "\"length_equals\",\"value\":\" 12 \"}]}").items().getFirst()).value(), "12");

        for (String value : List.of("99999999999", "1.5", "x", "")) {
            assertThrows(IllegalArgumentException.class, () -> parse("{\"op\":\"and\",\"items\":[{\"field\":"
                    + "\"fingerprint\",\"operator\":\"length_greater_than\",\"value\":\"" + value + "\"}]}"));
        }
    }

    @Test
    public void testWhatIsNoFilterIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> parse("[]"));
        assertThrows(IllegalArgumentException.class, () -> parse("{"));
        assertThrows(IllegalArgumentException.class, () -> parse("\"x\""));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"op\":\"xor\",\"items\":[]}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"op\":\"and\",\"items\":[\"x\"]}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"op\":\"and\",\"items\":[{\"field\":"
                + "\"destination_port\",\"operator\":\"no_such_operator\",\"value\":\"1\"}]}"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"destination_port\":\"x\"}"));
    }

}
