package app.nzyme.core.ethernet.ssh;

import app.nzyme.core.util.filters.FilterOperator;
import app.nzyme.core.util.filters.GeneratedSql;
import app.nzyme.core.util.filters.SqlFilterProvider;
import com.google.common.collect.Lists;

import java.util.List;

import static app.nzyme.core.util.filters.FilterSql.*;

public class SSHFilters implements SqlFilterProvider {

    @Override
    public GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator) {
        switch (fieldName) {
            case "session_key":
                return GeneratedSql.create(stringMatch(bindId, "tcp_session_key", operator), "");
            case "client_address":
                return GeneratedSql.create("", ipAddressMatch(bindId, "MIN(tcp.source_address)", operator));
            case "client_mac":
                return GeneratedSql.create("", macAddressMatch(bindId, "MIN(tcp.source_mac)", operator));
            case "client_tag":
                return GeneratedSql.create("", assetTagMatch(bindId, "MIN(tcp.source_mac)", operator));
            case "client_version_software":
                return GeneratedSql.create(stringMatch(bindId, "client_version_software", operator), "");
            case "client_version_comments":
                return GeneratedSql.create(stringMatch(bindId, "client_version_comments", operator), "");
            case "server_address":
                return GeneratedSql.create("", ipAddressMatch(bindId, "MIN(tcp.destination_address)", operator));
            case "server_mac":
                return GeneratedSql.create("", macAddressMatch(bindId, "MIN(tcp.destination_mac)", operator));
            case "server_tag":
                return GeneratedSql.create("", assetTagMatch(bindId, "MIN(tcp.destination_mac)", operator));
            case "server_version_software":
                return GeneratedSql.create(stringMatch(bindId, "server_version_software", operator), "");
            case "server_version_comments":
                return GeneratedSql.create(stringMatch(bindId, "server_version_comments", operator), "");
            case "connection_status":
                return GeneratedSql.create(stringMatch(bindId, "connection_status", operator), "");
            case "tunneled_bytes":
                return GeneratedSql.create(numericMatch(bindId, "tunneled_bytes", operator), "");
            case "kex_algorithm":
                return GeneratedSql.create("", stringMatch(bindId, "MIN(ssh.kex_algorithm)", operator));
            case "host_key_algorithm":
                return GeneratedSql.create("", stringMatch(bindId, "MIN(ssh.host_key_algorithm)", operator));
            case "encryption_algorithm":
                return GeneratedSql.create("", eitherDirectionMatch(bindId, "ssh.encryption_algorithm", operator));
            case "mac_algorithm":
                return GeneratedSql.create("", eitherDirectionMatch(bindId, "ssh.mac_algorithm", operator));
            case "compression_algorithm":
                return GeneratedSql.create("", eitherDirectionMatch(bindId, "ssh.compression_algorithm", operator));
            case "host_key_type":
                return GeneratedSql.create("", stringMatch(bindId, "MIN(ssh.host_key_type)", operator));
            case "host_key_bits":
                return GeneratedSql.create("", numericMatch(bindId, "MAX(ssh.host_key_bits)", operator));
            case "host_key_fingerprint":
                return GeneratedSql.create("", stringMatch(bindId, "MIN(ssh.host_key_fingerprint)", operator));
            case "host_key_certificate":
                return GeneratedSql.create("", booleanMatch(bindId, "BOOL_OR(ssh.host_key_certificate)", operator));
            case "kex_group_bits":
                return GeneratedSql.create("", numericMatch(bindId, "MAX(ssh.kex_group_bits)", operator));
            case "kex_dh_group":
                return GeneratedSql.create("", stringMatch(bindId, "MIN(ssh.kex_dh_group)", operator));
            case "client_kex_algorithms":
                return GeneratedSql.create("", offeredMatch(bindId, "client", operator, "kex"));
            case "client_host_key_algorithms":
                return GeneratedSql.create("", offeredMatch(bindId, "client", operator, "host_key"));
            case "client_encryption_algorithms":
                return GeneratedSql.create("", offeredMatch(bindId, "client", operator,
                        "encryption_client_to_server", "encryption_server_to_client"));
            case "client_mac_algorithms":
                return GeneratedSql.create("", offeredMatch(bindId, "client", operator,
                        "mac_client_to_server", "mac_server_to_client"));
            case "client_compression_algorithms":
                return GeneratedSql.create("", offeredMatch(bindId, "client", operator,
                        "compression_client_to_server", "compression_server_to_client"));
            case "server_kex_algorithms":
                return GeneratedSql.create("", offeredMatch(bindId, "server", operator, "kex"));
            case "server_host_key_algorithms":
                return GeneratedSql.create("", offeredMatch(bindId, "server", operator, "host_key"));
            case "server_encryption_algorithms":
                return GeneratedSql.create("", offeredMatch(bindId, "server", operator,
                        "encryption_client_to_server", "encryption_server_to_client"));
            case "server_mac_algorithms":
                return GeneratedSql.create("", offeredMatch(bindId, "server", operator,
                        "mac_client_to_server", "mac_server_to_client"));
            case "server_compression_algorithms":
                return GeneratedSql.create("", offeredMatch(bindId, "server", operator,
                        "compression_client_to_server", "compression_server_to_client"));
            case "duration":
                return GeneratedSql.create("", numericMatch(bindId, "(EXTRACT(EPOCH FROM (MAX(ssh.most_recent_segment_time) - MIN(ssh.established_at))) * 1000)", operator));
            default:
                throw new RuntimeException("Unknown field name [" + fieldName + "].");
        }
    }

    /*
     * A tap that missed the key exchange reply has no host key for a session another tap has one for. Every field
     * of the handshake is matched as the session shows it, over the rows of all taps, and not row by row.
     *
     * An algorithm is negotiated per direction. A filter matches when either direction uses it.
     */
    private static String eitherDirectionMatch(String bindId, String column, FilterOperator operator) {
        String clientToServer = "MIN(" + column + "_client_to_server)";
        String serverToClient = "MIN(" + column + "_server_to_client)";

        return switch (operator) {
            case NOT_EQUALS -> notMatching(eitherDirectionMatch(bindId, column, FilterOperator.EQUALS));
            case NOT_REGEX_MATCH -> notMatching(eitherDirectionMatch(bindId, column, FilterOperator.REGEX_MATCH));
            case NOT_CONTAINS -> notMatching(eitherDirectionMatch(bindId, column, FilterOperator.CONTAINS));
            case IS_NULL -> "(" + clientToServer + " IS NULL AND " + serverToClient + " IS NULL)";
            default -> "(" + stringMatch(bindId, clientToServer, operator) + " OR "
                    + stringMatch(bindId, serverToClient, operator) + ")";
        };
    }

    private static String offeredMatch(String bindId, String side, FilterOperator operator, String... lists) {
        List<String> positive = Lists.newArrayList();
        for (String list : lists) {
            String field = "(ssh." + side + "_algorithms -> '" + list + "')";

            positive.add("BOOL_OR(" + switch (operator) {
                case CONTAINS, NOT_CONTAINS -> jsonbStringMatch(bindId, field, FilterOperator.CONTAINS);
                case IS_EMPTY, IS_NOT_EMPTY -> jsonbStringMatch(bindId, field, FilterOperator.IS_NOT_EMPTY);
                default -> throw new RuntimeException("Invalid operator [" + operator + "] for offered algorithms.");
            } + ")");
        }

        String any = "(" + String.join(" OR ", positive) + ")";

        return operator == FilterOperator.NOT_CONTAINS || operator == FilterOperator.IS_EMPTY ? notMatching(any) : any;
    }

}
