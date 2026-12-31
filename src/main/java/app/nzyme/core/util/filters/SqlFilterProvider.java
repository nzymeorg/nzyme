package app.nzyme.core.util.filters;

import java.util.Map;

public interface SqlFilterProvider {

    GeneratedSql buildSql(String binding, String fieldName, FilterOperator operator);

    default GeneratedSql buildSql(String binding, String fieldName, FilterOperator operator, Object value) {
        return buildSql(binding, fieldName, operator);
    }

    // Asked for after all SQL is built.
    default Map<String, Object> bindings() {
        return Map.of();
    }

}