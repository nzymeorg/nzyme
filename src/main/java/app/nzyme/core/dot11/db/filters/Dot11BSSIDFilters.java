package app.nzyme.core.dot11.db.filters;

import app.nzyme.core.util.filters.FilterOperator;
import app.nzyme.core.util.filters.GeneratedSql;
import app.nzyme.core.util.filters.SqlFilterProvider;

import static app.nzyme.core.util.filters.FilterSql.*;

public class Dot11BSSIDFilters implements SqlFilterProvider {

    @Override
    public GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator) {
        switch (fieldName) {
            case "bssid":
                return GeneratedSql.create(macAddressMatch(bindId, "b.bssid", operator), "");
            case "signal_strength":
                return GeneratedSql.create(numericMatch(bindId, "b.signal_strength_average", operator), "");
            case "mode":
                return GeneratedSql.create(textArrayStringMatch(bindId, "s.infrastructure_types", operator), "");
            case "advertised_ssid":
                return GeneratedSql.create(stringMatch(bindId, "s.ssid", operator), "");
            case "client_count":
                return GeneratedSql.create("", numericMatch(bindId, "COUNT(DISTINCT(c.client_mac))", operator));
            case "fingerprint_high":
                return GeneratedSql.create(textArrayStringMatch(bindId, "b.fingerprints", operator), "");
            case "fingerprint_medium":
                return GeneratedSql.create(lowerResolutionFingerprintMatch(bindId, "fingerprint_medium", operator), "");
            case "fingerprint_low":
                return GeneratedSql.create(lowerResolutionFingerprintMatch(bindId, "fingerprint_low", operator), "");
            case "security":
                return GeneratedSql.create(jsonbNestedArrayMatchAny(bindId, "security_settings", "protocols", operator), "");
            default:
                throw new RuntimeException("Unknown field name [" + fieldName + "].");
        }
    }

    /*
     * An access point is recorded with its fingerprints at the high resolution. What those are at a lower one stands
     * next to the parameters that the taps of the search reported for them. A fingerprint none of them reported
     * parameters for is not found at a lower resolution. Looked up per recorded row: collecting all fingerprints
     * with the searched one first would let anyone in range of a tap decide how many those are.
     */
    private static String lowerResolutionFingerprintMatch(String bindId, String column, FilterOperator operator) {
        String known = "EXISTS (SELECT 1 FROM dot11_fingerprints AS resolved " +
                "WHERE resolved.fingerprint = ANY(b.fingerprints) AND resolved.tap_uuid IN (<taps>) " +
                "AND resolved." + column + " IS NOT NULL)";
        String same = "EXISTS (SELECT 1 FROM dot11_fingerprints AS resolved " +
                "WHERE resolved.fingerprint = ANY(b.fingerprints) AND resolved.tap_uuid IN (<taps>) " +
                "AND resolved." + column + " = :" + bindId + ")";

        switch (operator) {
            case CONTAINS:
                return same;
            case NOT_CONTAINS:
                return notMatching(same);
            case IS_EMPTY:
                return "NOT " + known;
            case IS_NOT_EMPTY:
                return known;
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for fingerprint field [" + column + "].");
        }
    }

}
