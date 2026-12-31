package app.nzyme.core.util.filters;

import com.google.common.collect.Lists;

import java.util.List;
import java.util.Map;

public record Filters(FilterGroup root, FilterScope scope) {

    // Filters without a scope match no asset tag.
    public static Filters create(Map<String, List<Filter>> filters) {
        return create(filters, FilterScope.none());
    }

    // The filters of a field are alternatives, and every field has to match.
    public static Filters create(Map<String, List<Filter>> filters, FilterScope scope) {
        List<FilterNode> fields = Lists.newArrayList();
        for (List<Filter> fieldFilters : filters.values()) {
            fields.add(FilterGroup.or(List.copyOf(fieldFilters)));
        }

        return new Filters(FilterGroup.and(fields), scope);
    }

    public static Filters create(FilterGroup root, FilterScope scope) {
        return new Filters(root, scope);
    }

    public boolean uses(String field) {
        return uses(root, field);
    }

    private static boolean uses(FilterNode node, String field) {
        if (node instanceof Filter filter) {
            return field.equals(filter.field());
        }

        return node instanceof FilterGroup group && group.items().stream().anyMatch(item -> uses(item, field));
    }

}
