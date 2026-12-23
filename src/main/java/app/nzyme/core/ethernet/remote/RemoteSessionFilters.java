package app.nzyme.core.ethernet.remote;

import app.nzyme.core.util.filters.FilterOperator;
import app.nzyme.core.util.filters.GeneratedSql;

import static app.nzyme.core.util.filters.FilterSql.*;

/*
 * The filters that every table queried by RemoteSessionQueries has. All of them are conditions on rows, none on
 * groups, so that they can be combined freely.
 */
public class RemoteSessionFilters {

    public static GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator) {
        return buildSql(bindId, fieldName, operator, "tcp_session_key");
    }

    public static GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator, String keyColumn) {
        switch (fieldName) {
            case "session_key":
                return GeneratedSql.create(stringMatch(bindId, "s." + keyColumn, operator), "");
            case "client_address":
                return GeneratedSql.create(ipAddressMatch(bindId, "tcp.source_address", operator), "");
            case "client_mac":
                return GeneratedSql.create(macAddressMatch(bindId, "tcp.source_mac", operator), "");
            case "client_tag":
                return GeneratedSql.create(assetTagMatch(bindId, "tcp.source_mac", operator), "");
            case "server_address":
                return GeneratedSql.create(ipAddressMatch(bindId, "tcp.destination_address", operator), "");
            case "server_mac":
                return GeneratedSql.create(macAddressMatch(bindId, "tcp.destination_mac", operator), "");
            case "server_tag":
                return GeneratedSql.create(assetTagMatch(bindId, "tcp.destination_mac", operator), "");
            case "server_port":
                return GeneratedSql.create(numericMatch(bindId, "tcp.destination_port", operator), "");
            case "connection_status":
                return GeneratedSql.create(stringMatch(bindId, "(" + RemoteSessionQueries.STATUS + ")", operator), "");
            case "bytes_count":
                return GeneratedSql.create(numericMatch(bindId, "s.bytes_count", operator), "");
            case "duration":
                return GeneratedSql.create(numericMatch(bindId, "(EXTRACT(EPOCH FROM " +
                        "(s.most_recent_segment_time - s.established_at)) * 1000)", operator), "");
            default:
                throw new RuntimeException("Unknown field name [" + fieldName + "].");
        }
    }

}
