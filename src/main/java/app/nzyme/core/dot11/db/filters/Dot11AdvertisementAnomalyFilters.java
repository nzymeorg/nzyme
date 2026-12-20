package app.nzyme.core.dot11.db.filters;

import app.nzyme.core.util.filters.FilterOperator;
import app.nzyme.core.util.filters.GeneratedSql;
import app.nzyme.core.util.filters.SqlFilterProvider;

import static app.nzyme.core.util.filters.FilterSql.*;

public class Dot11AdvertisementAnomalyFilters implements SqlFilterProvider {

    private static final String BSSIDS_OF_SWARM = "SELECT 1 FROM dot11_advertisement_anomaly_ssids AS network " +
            "CROSS JOIN LATERAL unnest(network.bssids) AS member(bssid) " +
            "WHERE network.anomaly_id = dot11_advertisement_anomalies.id AND ";

    private static final String SSIDS_OF_ANOMALY = "SELECT 1 FROM dot11_advertisement_anomaly_ssids AS recorded " +
            "WHERE recorded.anomaly_id = dot11_advertisement_anomalies.id AND ";

    @Override
    public GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator) {
        switch (fieldName) {
            case "anomaly_type":
                return GeneratedSql.create(stringMatch(bindId, "anomaly_type", operator), "");
            case "bssid":
                return GeneratedSql.create(bssidMatch(bindId, operator), "");
            case "ssid_count":
                return GeneratedSql.create(numericMatch(bindId, "ssid_count", operator), "");
            case "ssid":
                return GeneratedSql.create(ssidMatch(bindId, operator), "");
            case "fingerprint":
                return GeneratedSql.create(fingerprintMatch(bindId, operator), "");
            default:
                throw new RuntimeException("Unknown field name [" + fieldName + "].");
        }
    }

    private static String bssidMatch(String bindId, FilterOperator operator) {
        String own = macAddressMatch(bindId, "bssid", operator);

        return switch (operator) {
            case NOT_EQUALS -> "(" + own + " AND NOT EXISTS (" + BSSIDS_OF_SWARM
                    + macAddressMatch(bindId, "member.bssid", FilterOperator.EQUALS) + "))";
            case NOT_REGEX_MATCH -> "(" + own + " AND NOT EXISTS (" + BSSIDS_OF_SWARM
                    + macAddressMatch(bindId, "member.bssid", FilterOperator.REGEX_MATCH) + "))";
            case NOT_CONTAINS -> "(" + own + " AND NOT EXISTS (" + BSSIDS_OF_SWARM
                    + macAddressMatch(bindId, "member.bssid", FilterOperator.CONTAINS) + "))";
            case IS_NULL, IS_NOT_NULL -> own;
            default -> "(" + own + " OR EXISTS (" + BSSIDS_OF_SWARM
                    + macAddressMatch(bindId, "member.bssid", operator) + "))";
        };
    }

    private static String fingerprintMatch(String bindId, FilterOperator operator) {
        return switch (operator) {
            case EQUALS -> "EXISTS (" + SSIDS_OF_ANOMALY + stringMatch(bindId, "recorded.fingerprint", operator) + ")";
            case NOT_EQUALS -> "NOT EXISTS (" + SSIDS_OF_ANOMALY
                    + stringMatch(bindId, "recorded.fingerprint", FilterOperator.EQUALS) + ")";
            default -> throw new RuntimeException("Invalid operator [" + operator + "] for field [fingerprint].");
        };
    }

    // A negative operator asks for anomalies that have no such SSID, not for anomalies that have another one.
    private static String ssidMatch(String bindId, FilterOperator operator) {
        return switch (operator) {
            case NOT_EQUALS -> "NOT EXISTS (" + SSIDS_OF_ANOMALY
                    + stringMatch(bindId, "recorded.ssid", FilterOperator.EQUALS) + ")";
            case NOT_REGEX_MATCH -> "NOT EXISTS (" + SSIDS_OF_ANOMALY
                    + stringMatch(bindId, "recorded.ssid", FilterOperator.REGEX_MATCH) + ")";
            case NOT_CONTAINS -> "NOT EXISTS (" + SSIDS_OF_ANOMALY
                    + stringMatch(bindId, "recorded.ssid", FilterOperator.CONTAINS) + ")";
            case IS_NULL -> "NOT EXISTS (" + SSIDS_OF_ANOMALY + "TRUE)";
            case IS_NOT_NULL -> "EXISTS (" + SSIDS_OF_ANOMALY + "TRUE)";
            default -> "EXISTS (" + SSIDS_OF_ANOMALY + stringMatch(bindId, "recorded.ssid", operator) + ")";
        };
    }

}
