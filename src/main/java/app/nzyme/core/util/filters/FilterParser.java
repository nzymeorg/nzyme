package app.nzyme.core.util.filters;

import app.nzyme.core.rest.StoredTextModule;
import app.nzyme.core.rest.parameters.FiltersParameter;
import com.google.common.collect.Lists;
import jakarta.annotation.Nullable;
import com.google.common.collect.Maps;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.datatype.joda.JodaModule;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class FilterParser {

    private static final Logger LOG = LogManager.getLogger(FilterParser.class);

    public static final int MAX_DEPTH = 10;
    public static final int MAX_CONDITIONS = 500;

    // PostgreSQL keeps 32 compiled regular expressions. With more, every row compiles them again.
    public static final int MAX_REGEX_CONDITIONS = 32;

    public static final ObjectMapper OM = JsonMapper.builder()
            .addModule(new JodaModule())
            .addModule(new StoredTextModule())
            .disable(DeserializationFeature.FAIL_ON_IGNORED_PROPERTIES)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    /*
     * Two shapes are read. A group is {"op": "and"|"or", "not": boolean, "items": [...]} with conditions and further
     * groups as items. The shape from before groups existed is a map of field name to conditions, where the
     * conditions of a field are alternatives and every field has to match. Links, monitors and dashboards that were
     * stored before still carry it.
     */
    public record Reference(@Nullable UUID monitor, @Nullable String monitorDefinition) {}

    /*
     * The filters of a monitor with many exclusions, or of a long monitor definition, do not fit into the address
     * of a request. A request names the monitor or the definition in place of such filters.
     */
    public static Optional<Reference> reference(@Nullable String query) {
        if (query == null || !query.contains("\"monitor")) {
            return Optional.empty();
        }

        try {
            JsonNode json = OM.readTree(query);
            if (!json.isObject() || json.size() != 1) {
                return Optional.empty();
            }

            if (json.path("monitor").isString()) {
                return Optional.of(new Reference(UUID.fromString(json.get("monitor").asString()), null));
            }

            if (json.path("monitor_definition").isString()) {
                return Optional.of(new Reference(null, json.get("monitor_definition").asString()));
            }

            return Optional.empty();
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    public static Filters parseFiltersQueryParameter(String query, FilterScope scope) {
        if (query == null || query.isEmpty()) {
            return Filters.create(Maps.newHashMap(), scope);
        }

        try {
            JsonNode json = OM.readTree(query);

            if (json.isNull()) {
                return Filters.create(Maps.newHashMap(), scope);
            }

            if (!json.isObject()) {
                throw new IllegalArgumentException("Not an object.");
            }

            Counts counts = new Counts();
            if (isGroup(json)) {
                return Filters.create(parseGroup(json, 1, counts), scope);
            }

            Map<String, List<FiltersParameter>> param = OM.treeToValue(json, new TypeReference<>() {});
            Map<String, List<Filter>> filters = Maps.newLinkedHashMap();
            for (Map.Entry<String, List<FiltersParameter>> filterParam : param.entrySet()) {
                List<Filter> fieldFilters = Lists.newArrayList();
                for (FiltersParameter filter : filterParam.getValue()) {
                    fieldFilters.add(counts.counted(FilterFactory.fromRestQuery(filter)));
                }
                filters.put(filterParam.getKey(), fieldFilters);
            }

            return Filters.create(filters, scope);
        } catch (Exception e) {
            // The text of the request is not logged: it can be long and can hold line breaks.
            LOG.debug("Invalid filters parameter provided.", e);
            throw new IllegalArgumentException("Invalid filters parameter provided.", e);
        }
    }

    public static String serialize(Filters filters) {
        return OM.writeValueAsString(toJson(filters.root()));
    }

    private static boolean isGroup(JsonNode json) {
        return json.isObject() && json.has("op") && json.has("items") && json.get("items").isArray();
    }

    /*
     * What is not exactly a group or a condition is refused and not read leniently: a filter that means something
     * else than what was sent would select other rows without an error, also for what is deleted by filter.
     */
    private static FilterGroup parseGroup(JsonNode json, int depth, Counts counts) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("Filter groups are nested deeper than " + MAX_DEPTH + " levels.");
        }

        if (json.has("field") || json.has("operator") || json.has("value") || !json.get("op").isString()) {
            throw new IllegalArgumentException("Not a filter group.");
        }

        FilterGroup.Connector connector = switch (json.get("op").stringValue().toLowerCase()) {
            case "and" -> FilterGroup.Connector.AND;
            case "or" -> FilterGroup.Connector.OR;
            default -> throw new IllegalArgumentException("Unknown connector of a filter group.");
        };

        JsonNode negated = json.get("not");
        if (negated != null && !negated.isBoolean()) {
            throw new IllegalArgumentException("The negation of a filter group is neither true nor false.");
        }

        List<FilterNode> items = Lists.newArrayList();
        for (JsonNode item : json.get("items")) {
            if (isGroup(item)) {
                items.add(parseGroup(item, depth + 1, counts));
            } else if (item.has("op") || item.has("items")) {
                throw new IllegalArgumentException("Neither a filter group nor a condition.");
            } else {
                items.add(counts.counted(FilterFactory.fromRestQuery(OM.treeToValue(item, FiltersParameter.class))));
            }
        }

        // Only no filters at all are an empty group. Inside of others, it is not defined what one would match.
        if (items.isEmpty() && depth > 1) {
            throw new IllegalArgumentException("A filter group is empty.");
        }

        return new FilterGroup(connector, negated != null && negated.booleanValue(), items);
    }

    private static class Counts {

        private int conditions = 0;
        private int regexConditions = 0;

        Filter counted(Filter filter) {
            if (++conditions > MAX_CONDITIONS) {
                throw new IllegalArgumentException("More than " + MAX_CONDITIONS + " filters.");
            }

            if (filter.operator().isRegularExpression() && ++regexConditions > MAX_REGEX_CONDITIONS) {
                throw new IllegalArgumentException("More than " + MAX_REGEX_CONDITIONS + " regular expressions.");
            }

            return filter;
        }

    }

    public record Size(int conditions, int regularExpressions, int depth) { }

    public static Size sizeOf(FilterNode node) {
        if (node instanceof Filter filter) {
            return new Size(1, filter.operator().isRegularExpression() ? 1 : 0, 0);
        }

        int conditions = 0;
        int regularExpressions = 0;
        int depth = 0;
        for (FilterNode item : ((FilterGroup) node).items()) {
            Size size = sizeOf(item);
            conditions += size.conditions();
            regularExpressions += size.regularExpressions();
            depth = Math.max(depth, size.depth());
        }

        return new Size(conditions, regularExpressions, depth + 1);
    }

    private static JsonNode toJson(FilterNode node) {
        if (node instanceof FilterGroup group) {
            ObjectNode json = OM.createObjectNode();
            json.put("op", group.connector().name().toLowerCase());
            json.put("not", group.negated());

            ArrayNode items = json.putArray("items");
            for (FilterNode item : group.items()) {
                items.add(toJson(item));
            }

            return json;
        }

        return OM.valueToTree(node);
    }

}
