package app.nzyme.core.dot11.bandits;

import app.nzyme.core.util.filters.FilterOperator;
import app.nzyme.core.util.filters.GeneratedSql;
import app.nzyme.core.util.filters.SqlFilterProvider;

import static app.nzyme.core.util.filters.FilterSql.*;

public class BanditDetectionFilters implements SqlFilterProvider {

    @Override
    public GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator) {
        switch (fieldName) {
            case "bandit_name":
                return GeneratedSql.create(stringMatch(bindId, "bandit_name", operator), "");
            case "bandit_source":
                return GeneratedSql.create(stringMatch(bindId, "bandit_source", operator), "");
            case "bandit_id":
                return GeneratedSql.create(stringMatch(bindId, "bandit_id", operator), "");
            case "bssid":
                return GeneratedSql.create(macAddressMatch(bindId, "bssid", operator), "");
            case "device_id":
                return GeneratedSql.create(stringMatch(bindId, "NULLIF(device_id, '')", operator), "");
            case "device_name":
                return GeneratedSql.create(stringMatch(bindId, "device_name", operator), "");
            case "ssid":
                return GeneratedSql.create(memberMatch(bindId, "ssids", operator), "");
            case "fingerprint":
                return GeneratedSql.create(memberMatch(bindId, "fingerprints", operator), "");
            default:
                throw new RuntimeException("Unknown field name [" + fieldName + "].");
        }
    }

    // A negative operator asks for detections that have no such value, not for detections that have another one.
    private static String memberMatch(String bindId, String column, FilterOperator operator) {
        String members = "SELECT 1 FROM dot11_bandit_detections AS of_tap, unnest(of_tap." + column + ") "
                + "AS recorded(member) WHERE of_tap.detection_uuid = dot11_bandit_detections.detection_uuid "
                + "AND of_tap.tap_uuid IN (<taps>) AND ";

        return switch (operator) {
            case NOT_EQUALS -> "NOT EXISTS (" + members
                    + stringMatch(bindId, "recorded.member", FilterOperator.EQUALS) + ")";
            case NOT_REGEX_MATCH -> "NOT EXISTS (" + members
                    + stringMatch(bindId, "recorded.member", FilterOperator.REGEX_MATCH) + ")";
            case NOT_CONTAINS -> "NOT EXISTS (" + members
                    + stringMatch(bindId, "recorded.member", FilterOperator.CONTAINS) + ")";
            case IS_NULL -> "NOT EXISTS (" + members + "TRUE)";
            case IS_NOT_NULL -> "EXISTS (" + members + "TRUE)";
            default -> "EXISTS (" + members + stringMatch(bindId, "recorded.member", operator) + ")";
        };
    }

}
