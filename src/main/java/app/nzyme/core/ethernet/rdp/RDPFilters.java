package app.nzyme.core.ethernet.rdp;

import app.nzyme.core.ethernet.remote.RemoteSessionFilters;
import app.nzyme.core.util.filters.FilterOperator;
import app.nzyme.core.util.filters.GeneratedSql;
import app.nzyme.core.util.filters.SqlFilterProvider;

import static app.nzyme.core.util.filters.FilterSql.*;

public class RDPFilters implements SqlFilterProvider {

    @Override
    public GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator) {
        switch (fieldName) {
            case "cookie":
                return GeneratedSql.create(stringMatch(bindId, "s.cookie", operator), "");
            case "routing_token":
                return GeneratedSql.create(stringMatch(bindId, "s.routing_token", operator), "");
            case "requested_protocols":
                return GeneratedSql.create(textArrayStringMatch(bindId, "s.requested_protocols", operator), "");
            case "client_flags":
                return GeneratedSql.create(textArrayStringMatch(bindId, "s.client_flags", operator), "");
            case "negotiation":
                return GeneratedSql.create(stringMatch(bindId, "s.negotiation", operator), "");
            case "security_protocol":
                return GeneratedSql.create(stringMatch(bindId, "s.security_protocol", operator), "");
            case "negotiation_failure":
                return GeneratedSql.create(stringMatch(bindId, "s.negotiation_failure", operator), "");
            case "client_name":
                return GeneratedSql.create(stringMatch(bindId, "s.client_name", operator), "");
            case "client_build":
                return GeneratedSql.create(numericMatch(bindId, "s.client_build", operator), "");
            case "keyboard_layout":
                return GeneratedSql.create(numericMatch(bindId, "s.keyboard_layout", operator), "");
            case "correlation_id":
                return GeneratedSql.create(stringMatch(bindId, "s.correlation_id", operator), "");
            case "udp_transport":
                return GeneratedSql.create(stringMatch(bindId, "s.udp_transport", operator), "");
            case "bytes_count":
                return GeneratedSql.create(numericMatch(bindId, RDP.BYTES, operator), "");
            case "udp_bytes_count":
                return GeneratedSql.create(numericMatch(bindId, "s.udp_bytes_count", operator), "");
            default:
                return RemoteSessionFilters.buildSql(bindId, fieldName, operator);
        }
    }

}
