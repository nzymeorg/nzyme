package app.nzyme.core.dot11.db.filters;

import app.nzyme.core.dot11.bandits.BanditDefinitions;
import app.nzyme.core.dot11.bandits.DeviceRecognitions;
import app.nzyme.core.util.filters.FilterOperator;
import app.nzyme.core.util.filters.GeneratedSql;
import app.nzyme.core.util.filters.SqlFilterProvider;
import jakarta.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static app.nzyme.core.util.filters.FilterSql.*;

public class Dot11BSSIDFilters implements SqlFilterProvider {

    public static final Set<String> DEVICE_FIELDS = Set.of("device", "device_category", "device_bandit");

    private final Optional<BanditDefinitions> definitions;
    @Nullable
    private final DeviceRecognitions recognitions;
    private final Map<String, String[]> definitionIds = new HashMap<>();

    // Knows no device definitions, so the device fields match no BSSID. Enough to check that filters are valid.
    public Dot11BSSIDFilters() {
        this.definitions = Optional.empty();
        this.recognitions = null;
    }

    public Dot11BSSIDFilters(Optional<BanditDefinitions> definitions, DeviceRecognitions recognitions) {
        this.definitions = definitions;
        this.recognitions = recognitions;
    }

    @Override
    public Map<String, Object> bindings() {
        return Map.copyOf(definitionIds);
    }

    @Override
    public GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator, Object value) {
        switch (fieldName) {
            case "device":
                return GeneratedSql.create(deviceStringMatch(bindId, "d.name", operator, value), "");
            case "device_category":
                return GeneratedSql.create(deviceStringMatch(bindId, "d.category", operator, value), "");
            case "device_bandit":
                return GeneratedSql.create(deviceBanditMatch(operator, value), "");
            default:
                return buildSql(bindId, fieldName, operator);
        }
    }

    @Override
    public GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator) {
        switch (fieldName) {
            case "device", "device_category", "device_bandit":
                throw new RuntimeException("Field [" + fieldName + "] is built with the value of its filter.");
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
     * The matching definitions are looked up first and bound as one array of IDs. Joined to in the query, the
     * planner expects one BSSID per device. EXISTS and NOT EXISTS become joins, while IN over all recognized BSSIDs
     * is scanned for every row once it outgrows work_mem.
     */
    private String recognizedAs(boolean recognized, String condition, @Nullable String valueBinding,
                                @Nullable Object value) {
        String binding = "definitions_" + UUID.randomUUID().toString().replace("-", "_");
        definitionIds.put(binding, definitions.isEmpty() || recognitions == null
                ? new String[0]
                : recognitions.findDefinitionIds(definitions.get(), condition, valueBinding, value));

        return (recognized ? "" : "NOT ") + "EXISTS (SELECT 1 FROM dot11_device_recognitions AS r " +
                "WHERE r.bssid = b.bssid AND r.definition_id = ANY(:" + binding + ") AND r.tap_uuid IN (<taps>) " +
                "AND r.last_seen >= :tr_from AND r.first_seen <= :tr_to)";
    }

    private String deviceStringMatch(String bindId, String column, FilterOperator operator, Object value) {
        switch (operator) {
            case EQUALS:
            case REGEX_MATCH:
            case CONTAINS:
            case STARTS_WITH:
            case ENDS_WITH:
                return recognizedAs(true, stringMatch(bindId, column, operator), bindId, value);
            case NOT_EQUALS:
                return recognizedAs(false, stringMatch(bindId, column, FilterOperator.EQUALS), bindId, value);
            case NOT_REGEX_MATCH:
                return recognizedAs(false, stringMatch(bindId, column, FilterOperator.REGEX_MATCH), bindId, value);
            case NOT_CONTAINS:
                return recognizedAs(false, stringMatch(bindId, column, FilterOperator.CONTAINS), bindId, value);
            case IS_NULL:
                return recognizedAs(false, column + " IS NOT NULL", null, null);
            case IS_NOT_NULL:
                return recognizedAs(true, column + " IS NOT NULL", null, null);
            default:
                throw new RuntimeException("Invalid operator [" + operator + "] for device field [" + column + "].");
        }
    }

    private String deviceBanditMatch(FilterOperator operator, Object value) {
        if (operator != FilterOperator.BOOLEAN) {
            throw new RuntimeException("Invalid operator [" + operator + "] for device bandit field.");
        }

        return recognizedAs(Boolean.parseBoolean(String.valueOf(value)), "d.bandit", null, null);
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
