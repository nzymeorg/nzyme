package app.nzyme.core.util.filters;

import java.util.List;

public record FilterGroup(Connector connector, boolean negated, List<FilterNode> items) implements FilterNode {

    public enum Connector {
        AND,
        OR
    }

    public static FilterGroup and(List<FilterNode> items) {
        return new FilterGroup(Connector.AND, false, items);
    }

    public static FilterGroup or(List<FilterNode> items) {
        return new FilterGroup(Connector.OR, false, items);
    }

}
