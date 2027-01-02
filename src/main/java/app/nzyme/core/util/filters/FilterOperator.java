package app.nzyme.core.util.filters;

public enum FilterOperator {

    EQUALS,
    NOT_EQUALS,
    EQUALS_NUMERIC,
    NOT_EQUALS_NUMERIC,
    REGEX_MATCH,
    NOT_REGEX_MATCH,
    STARTS_WITH,
    ENDS_WITH,
    LENGTH_EQUALS,
    LENGTH_GREATER_THAN,
    LENGTH_SMALLER_THAN,
    GREATER_THAN,
    SMALLER_THAN,
    IN_CIDR,
    NOT_IN_CIDR,
    IS_PRIVATE,
    IS_NOT_PRIVATE,
    IS_CGNAT,
    IS_NOT_CGNAT,
    IS_LINK_LOCAL,
    IS_NOT_LINK_LOCAL,
    IS_IPV4,
    IS_IPV6,
    CONTAINS,
    NOT_CONTAINS,
    IS_EMPTY,
    IS_NOT_EMPTY,
    BOOLEAN,
    IS_NULL,
    IS_NOT_NULL;

    public boolean isRegularExpression() {
        return this == REGEX_MATCH || this == NOT_REGEX_MATCH;
    }

}
