package app.nzyme.core.ethernet.snmp;

import app.nzyme.core.util.filters.FilterOperator;
import app.nzyme.core.util.filters.GeneratedSql;
import app.nzyme.core.util.filters.SqlFilterProvider;

import static app.nzyme.core.util.filters.FilterSql.*;

/*
 * Filters on what identifies a pair go on the stored rows, alias "s". Filters on what is counted or was only seen
 * in some minutes go on the pair as a whole, alias "b".
 */
public class SNMPFilters implements SqlFilterProvider {

    @Override
    public GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator) {
        switch (fieldName) {
            case "pair_key":
                return GeneratedSql.create(stringMatch(bindId, "s.pair_key", operator), "");
            case "manager_address":
                return GeneratedSql.create(ipAddressMatch(bindId, "s.manager_address", operator), "");
            case "manager_mac":
                return GeneratedSql.create(macAddressMatch(bindId, "s.manager_mac", operator), "");
            case "manager_tag":
                return GeneratedSql.create(assetTagMatch(bindId, "s.manager_mac", operator), "");
            case "agent_address":
                return GeneratedSql.create(ipAddressMatch(bindId, "s.agent_address", operator), "");
            case "agent_mac":
                return GeneratedSql.create(macAddressMatch(bindId, "s.agent_mac", operator), "");
            case "agent_tag":
                return GeneratedSql.create(assetTagMatch(bindId, "s.agent_mac", operator), "");
            case "type":
                return GeneratedSql.create(stringMatch(bindId, "(" + SNMP.TYPE + ")", operator), "");
            case "version":
                return GeneratedSql.create(stringMatch(bindId, "s.version", operator), "");
            case "community":
                return GeneratedSql.create(stringMatch(bindId, "(" + SNMP.COMMUNITY + ")", operator), "");
            case "community_type":
                return GeneratedSql.create(stringMatch(bindId, "s.community_type", operator), "");
            case "user_name":
                return GeneratedSql.create(stringMatch(bindId, "s.user_name", operator), "");
            case "security_level":
                return GeneratedSql.create(stringMatch(bindId, "s.security_level", operator), "");
            case "engine_id":
                return GeneratedSql.create("", stringMatch(bindId, SNMP.latest("b", "engine_id"), operator));
            case "system_name":
                return GeneratedSql.create("", stringMatch(bindId, SNMP.latest("b", "system_name"), operator));
            case "system_description":
                return GeneratedSql.create("", stringMatch(bindId, SNMP.latest("b", "system_description"), operator));
            case "read_requests":
            case "write_requests":
            case "responses":
            case "error_responses":
            case "notifications":
            case "messages":
            case "bytes_count":
                return GeneratedSql.create("", numericMatch(bindId, "SUM(b." + fieldName + ")", operator));
            default:
                throw new RuntimeException("Unknown field name [" + fieldName + "].");
        }
    }

}
