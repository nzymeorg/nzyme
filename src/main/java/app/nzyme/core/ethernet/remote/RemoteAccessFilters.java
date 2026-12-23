package app.nzyme.core.ethernet.remote;

import app.nzyme.core.util.filters.FilterOperator;
import app.nzyme.core.util.filters.GeneratedSql;
import app.nzyme.core.util.filters.SqlFilterProvider;

import java.util.Optional;

import static app.nzyme.core.util.filters.FilterSql.*;

public class RemoteAccessFilters implements SqlFilterProvider {

    private final RemoteAccessProtocol protocol;

    public RemoteAccessFilters(RemoteAccessProtocol protocol) {
        this.protocol = protocol;
    }

    @Override
    public GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator) {
        Optional<RemoteAccessField> field = protocol.field(fieldName);
        if (field.isEmpty()) {
            return RemoteSessionFilters.buildSql(bindId, fieldName, operator, RemoteAccess.KEY_COLUMN);
        }

        String expression = field.get().expression();

        return GeneratedSql.create(switch (field.get().type()) {
            case TEXT, ENUM -> stringMatch(bindId, expression, operator);
            case NUMBER -> numericMatch(bindId, expression, operator);
            case FLAG -> booleanMatch(bindId, expression, operator);
        }, "");
    }

}
