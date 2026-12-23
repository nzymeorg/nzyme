package app.nzyme.core.ethernet.vnc;

import app.nzyme.core.ethernet.remote.RemoteSessionFilters;
import app.nzyme.core.util.filters.FilterOperator;
import app.nzyme.core.util.filters.GeneratedSql;
import app.nzyme.core.util.filters.SqlFilterProvider;

import static app.nzyme.core.util.filters.FilterSql.*;

public class VNCFilters implements SqlFilterProvider {

    @Override
    public GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator) {
        switch (fieldName) {
            case "client_version":
                return GeneratedSql.create(stringMatch(bindId, "s.client_version", operator), "");
            case "server_version":
                return GeneratedSql.create(stringMatch(bindId, "s.server_version", operator), "");
            case "security_types_offered":
                return GeneratedSql.create(textArrayStringMatch(bindId, "s.security_types_offered", operator), "");
            case "security_type":
                return GeneratedSql.create(stringMatch(bindId, "s.security_type", operator), "");
            case "authentication":
                return GeneratedSql.create(stringMatch(bindId, "s.authentication", operator), "");
            case "failure_reason":
                return GeneratedSql.create(stringMatch(bindId, "s.failure_reason", operator), "");
            case "desktop_name":
                return GeneratedSql.create(stringMatch(bindId, "s.desktop_name", operator), "");
            case "reverse_connection":
                return GeneratedSql.create(booleanMatch(bindId, "s.reverse_connection", operator), "");
            default:
                return RemoteSessionFilters.buildSql(bindId, fieldName, operator);
        }
    }

}
