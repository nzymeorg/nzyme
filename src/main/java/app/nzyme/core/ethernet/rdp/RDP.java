package app.nzyme.core.ethernet.rdp;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.StatementTimeLimit;
import app.nzyme.core.ethernet.Ethernet;
import app.nzyme.core.ethernet.L4Type;
import app.nzyme.core.ethernet.rdp.db.RDPUdpTransportEntry;
import app.nzyme.core.ethernet.remote.RemoteSessionQueries;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class RDP {

    private static final int TIME_LIMIT_MS = 30_000;

    // What a session moved over its TCP connection and its UDP transports.
    static final String BYTES = "(s.bytes_count + s.udp_bytes_count)";

    // Taps can each have seen more of one of the two, so the highest of each counts.
    private static final String BYTES_OF_ALL_TAPS = "(MAX(s.bytes_count) + MAX(s.udp_bytes_count))";

    public enum OrderColumn {

        SESSION_ID("s.tcp_session_key"),
        CLIENT_ADDRESS("MIN(tcp.source_address)"),
        CLIENT_MAC("MIN(tcp.source_mac)"),
        SERVER_ADDRESS("MIN(tcp.destination_address)"),
        SERVER_MAC("MIN(tcp.destination_mac)"),
        COOKIE("MIN(s.cookie)"),
        SECURITY_PROTOCOL("MIN(s.security_protocol)"),
        NEGOTIATION("MIN(s.negotiation)"),
        UDP_TRANSPORT("MIN(s.udp_transport)"),
        UDP_BYTES_COUNT("MAX(s.udp_bytes_count)"),
        CONNECTION_STATUS("MIN(" + RemoteSessionQueries.STATUS + ")"),
        BYTES_COUNT(BYTES_OF_ALL_TAPS),
        ESTABLISHED_AT("MIN(s.established_at)"),
        DURATION("(MAX(s.most_recent_segment_time) - MIN(s.established_at))");

        private final String expression;

        OrderColumn(String expression) {
            this.expression = expression;
        }

        public String getExpression() {
            return expression;
        }

    }

    public enum Value {

        SECURITY_PROTOCOL("security_protocol"),
        COOKIE("cookie"),
        UDP_TRANSPORT("udp_transport");

        private final String column;

        Value(String column) {
            this.column = column;
        }

        public String getColumn() {
            return column;
        }

    }

    // A transport that several taps recorded under the same key is one transport.
    private static final String UDP_TRANSPORT_COLUMNS = "SELECT u.udp_session_key, " +
            "MIN(u.tcp_session_key) AS tcp_session_key, MAX(u.link_method) AS link_method, MIN(u.mode) AS mode, " +
            "MIN(u.handshake) AS handshake, MAX(u.requested_version) AS requested_version, " +
            "MAX(u.version) AS version, MIN(u.upstream_mtu) AS upstream_mtu, " +
            "MIN(u.downstream_mtu) AS downstream_mtu, MIN(u.correlation_id) AS correlation_id, " +
            "host(MIN(u.client_address)) AS client_address, MIN(u.client_port) AS client_port, " +
            "host(MIN(u.server_address)) AS server_address, MIN(u.server_port) AS server_port, " +
            "MAX(u.bytes_count) AS bytes_count, MIN(u.established_at) AS established_at, " +
            "MAX(u.terminated_at) AS terminated_at, MAX(u.most_recent_segment_time) AS most_recent_segment_time, " +
            "(EXTRACT(EPOCH FROM (MAX(u.most_recent_segment_time) - MIN(u.established_at))) * 1000)::bigint " +
            "AS duration_ms FROM rdp_udp_transports AS u ";

    private final NzymeNode nzyme;
    private final RemoteSessionQueries sessions;

    public RDP(Ethernet ethernet) {
        this.nzyme = ethernet.getNzyme();

        Map<String, String> columns = RemoteSessionQueries.Source.columns(
                List.of("cookie", "routing_token", "requested_protocols", "client_flags", "negotiation",
                        "security_protocol", "negotiation_failure", "client_name", "client_build",
                        "keyboard_layout", "desktop_width", "desktop_height", "correlation_id", "udp_transport")
        );
        columns.put("requested_protocols", RemoteSessionQueries.listed("s.requested_protocols"));
        columns.put("client_flags", RemoteSessionQueries.listed("s.client_flags"));
        columns.put("udp_bytes_count", "MAX(s.udp_bytes_count)");

        this.sessions = new RemoteSessionQueries(
                nzyme,
                new RemoteSessionQueries.Source("rdp_sessions", "tcp_session_key", L4Type.TCP, null, columns, BYTES_OF_ALL_TAPS),
                RDPFilters::new
        );
    }

    public RemoteSessionQueries sessions() {
        return sessions;
    }

    public long countUdpTransportsOfSession(String tcpSessionKey, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery("SELECT COUNT(DISTINCT u.udp_session_key) FROM rdp_udp_transports AS u " +
                                "WHERE u.tcp_session_key = :tcp_session_key AND u.tap_uuid IN (<taps>)")
                        .bindList("taps", taps)
                        .bind("tcp_session_key", tcpSessionKey)
                        .mapTo(Long.class)
                        .one()
        );
    }

    public List<RDPUdpTransportEntry> findUdpTransportsOfSession(String tcpSessionKey,
                                                                int limit,
                                                                int offset,
                                                                List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery(UDP_TRANSPORT_COLUMNS +
                                "WHERE u.tcp_session_key = :tcp_session_key AND u.tap_uuid IN (<taps>) " +
                                "GROUP BY u.udp_session_key " +
                                "ORDER BY MIN(u.established_at) DESC, u.udp_session_key ASC " +
                                "LIMIT :limit OFFSET :offset")
                        .bindList("taps", taps)
                        .bind("tcp_session_key", tcpSessionKey)
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .mapTo(RDPUdpTransportEntry.class)
                        .list()
        );
    }

    /*
     * The transport that ran on a UDP conversation. An idle transport pauses for longer than a conversation lasts,
     * so most of its conversations start after it did, on the same sockets.
     */
    public Optional<RDPUdpTransportEntry> findUdpTransportOfConversation(String udpSessionKey, List<UUID> taps) {
        if (taps.isEmpty()) {
            return Optional.empty();
        }

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery(UDP_TRANSPORT_COLUMNS +
                                "WHERE u.tap_uuid IN (<taps>) AND u.udp_session_key = (" +
                                "SELECT t.udp_session_key FROM l4_sessions AS l " +
                                "JOIN rdp_udp_transports AS t ON t.tap_uuid = l.tap_uuid " +
                                "AND t.client_address = l.source_address AND t.client_port = l.source_port " +
                                "AND t.server_address = l.destination_address " +
                                "AND t.server_port = l.destination_port " +
                                "AND t.established_at <= l.start_time " +
                                "AND t.most_recent_segment_time >= l.start_time " +
                                "WHERE l.l4_type = 'UDP' AND l.session_key = :udp_session_key " +
                                "AND l.tap_uuid IN (<taps>) " +
                                "ORDER BY t.established_at DESC, t.udp_session_key ASC LIMIT 1) " +
                                "GROUP BY u.udp_session_key")
                        .bindList("taps", taps)
                        .bind("udp_session_key", udpSessionKey)
                        .mapTo(RDPUdpTransportEntry.class)
                        .findOne()
        );
    }

}
