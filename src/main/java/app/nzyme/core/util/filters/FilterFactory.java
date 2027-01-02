package app.nzyme.core.util.filters;

import app.nzyme.core.rest.parameters.FiltersParameter;

import java.util.Set;
import java.util.UUID;

public class FilterFactory {

    /*
     * This logic mostly just maps the String filter operator names to their corresponding Enum value and
     * casts the filter value to what the operator works with. For example, numeric value filters cast the
     * value to Long, while others keep it as String.
     *
     * This fails hard in case of unexpected filter configurations because the UI takes care of a lot of
     * filter validation. No invalid filters should ever arrive here.
     */

    public static Filter fromRestQuery(FiltersParameter parameter) {
        switch (parameter.operator().toLowerCase()) {
            case "asset_tag_equals":
                return Filter.create(parameter.field(), FilterOperator.EQUALS, tagUuid(parameter), parameter.value());
            case "asset_tag_not_equals":
                return Filter.create(parameter.field(), FilterOperator.NOT_EQUALS, tagUuid(parameter), parameter.value());
            case "equals":
            case "completion_status_equals":
            case "active_status_equals":
            case "l4_session_state_equals":
            case "l4_connection_type_equals":
            case "connection_status_equals":
            case "tls_version_equals":
            case "public_key_algorithm_equals":
            case "signature_algorithm_equals":
            case "certificate_source_equals":
            case "ethernet_monitor_type_equals":
            case "dot11_monitor_type_equals":
            case "bluetooth_monitor_type_equals":
            case "beacon_type_equals":
            case "beacon_classification_equals":
            case "recon_scan_type_equals":
            case "spoofing_type_equals":
            case "disco_type_equals":
            case "disco_anomaly_type_equals":
            case "advertisement_anomaly_type_equals":
            case "bandit_source_equals":
            case "channel_switch_frame_type_equals":
            case "channel_switch_outcome_equals":
            case "dhcp_spoofing_finding_type_equals":
            case "dhcp_spoofing_protocol_equals":
            case "recon_target_outcome_equals":
            case "icmp_type_equals":
            case "protocol_equals":
            case "asset_change_type_equals":
            case "segment_kind_equals":
            case "vpn_type_equals":
            case "vnc_authentication_equals":
            case "rdp_negotiation_equals":
            case "remote_access_authentication_equals":
            case "segmentation_policy_status_equals":
            case "segmentation_finding_class_equals":
            case "segmentation_outcome_equals":
                return Filter.create(
                        parameter.field(), FilterOperator.EQUALS, optionallyTransformedValue(parameter), parameter.value()
                );
            case "not_equals":
            case "completion_status_not_equals":
            case "active_status_not_equals":
            case "l4_session_state_not_equals":
            case "l4_connection_type_not_equals":
            case "connection_status_not_equals":
            case "tls_version_not_equals":
            case "public_key_algorithm_not_equals":
            case "signature_algorithm_not_equals":
            case "certificate_source_not_equals":
            case "ethernet_monitor_type_not_equals":
            case "dot11_monitor_type_not_equals":
            case "bluetooth_monitor_type_not_equals":
            case "beacon_type_not_equals":
            case "beacon_classification_not_equals":
            case "recon_scan_type_not_equals":
            case "spoofing_type_not_equals":
            case "disco_type_not_equals":
            case "disco_anomaly_type_not_equals":
            case "advertisement_anomaly_type_not_equals":
            case "bandit_source_not_equals":
            case "channel_switch_frame_type_not_equals":
            case "channel_switch_outcome_not_equals":
            case "dhcp_spoofing_finding_type_not_equals":
            case "dhcp_spoofing_protocol_not_equals":
            case "recon_target_outcome_not_equals":
            case "icmp_type_not_equals":
            case "protocol_not_equals":
            case "asset_change_type_not_equals":
            case "segment_kind_not_equals":
            case "vpn_type_not_equals":
            case "vnc_authentication_not_equals":
            case "rdp_negotiation_not_equals":
            case "remote_access_authentication_not_equals":
            case "segmentation_policy_status_not_equals":
            case "segmentation_finding_class_not_equals":
            case "segmentation_outcome_not_equals":
                return Filter.create(
                        parameter.field(), FilterOperator.NOT_EQUALS, optionallyTransformedValue(parameter), parameter.value()
                );
            case "equals_numeric":
                return Filter.create(
                        parameter.field(), FilterOperator.EQUALS_NUMERIC, Long.valueOf(optionallyTransformedValue(parameter)), Long.valueOf(parameter.value())
                );
            case "not_equals_numeric":
                return Filter.create(
                        parameter.field(), FilterOperator.NOT_EQUALS_NUMERIC, Long.valueOf(optionallyTransformedValue(parameter)), Long.valueOf(parameter.value())
                );
            case "regex_match":
                return Filter.create(
                        parameter.field(), FilterOperator.REGEX_MATCH, optionallyTransformedValue(parameter), parameter.value()
                );
            case "not_regex_match":
                return Filter.create(
                        parameter.field(), FilterOperator.NOT_REGEX_MATCH, optionallyTransformedValue(parameter), parameter.value()
                );
            case "starts_with":
                return Filter.create(
                        parameter.field(), FilterOperator.STARTS_WITH, optionallyTransformedValue(parameter), parameter.value()
                );
            case "ends_with":
                return Filter.create(
                        parameter.field(), FilterOperator.ENDS_WITH, optionallyTransformedValue(parameter), parameter.value()
                );
            case "length_equals":
                return Filter.create(
                        parameter.field(), FilterOperator.LENGTH_EQUALS, length(parameter), parameter.value()
                );
            case "length_greater_than":
                return Filter.create(
                        parameter.field(), FilterOperator.LENGTH_GREATER_THAN, length(parameter), parameter.value()
                );
            case "length_smaller_than":
                return Filter.create(
                        parameter.field(), FilterOperator.LENGTH_SMALLER_THAN, length(parameter), parameter.value()
                );
            case "greater_than":
                return Filter.create(
                        parameter.field(), FilterOperator.GREATER_THAN, Long.valueOf(optionallyTransformedValue(parameter)), Long.valueOf(parameter.value())
                );
            case "smaller_than":
                return Filter.create(
                        parameter.field(), FilterOperator.SMALLER_THAN, Long.valueOf(optionallyTransformedValue(parameter)), Long.valueOf(parameter.value())
                );
            case "in_cidr":
                return Filter.create(
                        parameter.field(), FilterOperator.IN_CIDR, optionallyTransformedValue(parameter), parameter.value()
                );
            case "not_in_cidr":
                return Filter.create(
                        parameter.field(), FilterOperator.NOT_IN_CIDR, optionallyTransformedValue(parameter), parameter.value()
                );
            case "is_private":
                return Filter.create(
                        parameter.field(), FilterOperator.IS_PRIVATE, optionallyTransformedValue(parameter), parameter.value()
                );
            case "is_not_private":
                return Filter.create(
                        parameter.field(), FilterOperator.IS_NOT_PRIVATE, optionallyTransformedValue(parameter), parameter.value()
                );
            case "is_cgnat":
                return Filter.create(
                        parameter.field(), FilterOperator.IS_CGNAT, optionallyTransformedValue(parameter), parameter.value()
                );
            case "is_not_cgnat":
                return Filter.create(
                        parameter.field(), FilterOperator.IS_NOT_CGNAT, optionallyTransformedValue(parameter), parameter.value()
                );
            case "is_link_local":
                return Filter.create(
                        parameter.field(), FilterOperator.IS_LINK_LOCAL, optionallyTransformedValue(parameter), parameter.value()
                );
            case "is_not_link_local":
                return Filter.create(
                        parameter.field(), FilterOperator.IS_NOT_LINK_LOCAL, optionallyTransformedValue(parameter), parameter.value()
                );
            case "is_ipv4":
                return Filter.create(
                        parameter.field(), FilterOperator.IS_IPV4, optionallyTransformedValue(parameter), parameter.value()
                );
            case "is_ipv6":
                return Filter.create(
                        parameter.field(), FilterOperator.IS_IPV6, optionallyTransformedValue(parameter), parameter.value()
                );
            case "contains":
            case "tls_alert_contains":
            case "channel_switch_anomaly_contains":
                return Filter.create(
                        parameter.field(), FilterOperator.CONTAINS, optionallyTransformedValue(parameter), parameter.value()
                );
            case "not_contains":
            case "tls_alert_not_contains":
            case "channel_switch_anomaly_not_contains":
                return Filter.create(
                        parameter.field(), FilterOperator.NOT_CONTAINS, optionallyTransformedValue(parameter), parameter.value()
                );
            case "is_empty":
                return Filter.create(
                        parameter.field(), FilterOperator.IS_EMPTY, optionallyTransformedValue(parameter), parameter.value()
                );
            case "is_not_empty":
                return Filter.create(
                        parameter.field(), FilterOperator.IS_NOT_EMPTY, optionallyTransformedValue(parameter), parameter.value()
                );
            case "boolean":
                return Filter.create(
                        parameter.field(), FilterOperator.BOOLEAN, Boolean.valueOf(optionallyTransformedValue(parameter)), Boolean.valueOf(parameter.value())
                );
            case "is_null":
                return Filter.create(
                        parameter.field(), FilterOperator.IS_NULL, parameter.value(), parameter.value()
                );
            case "is_not_null":
                return Filter.create(
                        parameter.field(), FilterOperator.IS_NOT_NULL, parameter.value(), parameter.value()
                );
            default:
                throw new RuntimeException("Unknown filter operator: [" + parameter.operator() + "]");
        }
    }

    private static String tagUuid(FiltersParameter parameter) {
        try {
            return UUID.fromString(parameter.value().trim()).toString();
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new IllegalArgumentException("Not the UUID of a tag: [" + parameter.value() + "].");
        }
    }

    // The statement casts the value to an integer, and a value that is none would fail there.
    private static String length(FiltersParameter parameter) {
        return String.valueOf(Integer.parseInt(optionallyTransformedValue(parameter).trim()));
    }

    /*
     * The fields whose values the web interface shows by another name than the one that is stored. For any other
     * field, a value to show next to another value to filter by would let stored filters look like they select
     * something else than they do.
     */
    private static final Set<String> TRANSFORMED_FIELDS = Set.of("tags", "state", "mode", "security", "status");

    private static String optionallyTransformedValue(FiltersParameter parameter) {
        if (TRANSFORMED_FIELDS.contains(parameter.field())
                && parameter.transformedValue() != null && !parameter.transformedValue().isEmpty()) {
            return parameter.transformedValue();
        } else {
            return parameter.value();
        }
    }

}
