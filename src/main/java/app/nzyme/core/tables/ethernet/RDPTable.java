package app.nzyme.core.tables.ethernet;

import app.nzyme.core.rest.resources.taps.reports.tables.rdp.RdpSessionReport;
import app.nzyme.core.rest.resources.taps.reports.tables.rdp.RdpSessionsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.rdp.RdpUdpTransportReport;
import app.nzyme.core.tables.DataTable;
import app.nzyme.core.tables.TablesService;
import app.nzyme.core.util.MetricNames;
import app.nzyme.core.util.Tools;
import com.codahale.metrics.Timer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.joda.time.DateTime;

import java.sql.Types;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static app.nzyme.core.tables.ethernet.RemoteSessionReportValues.*;

public class RDPTable implements DataTable {

    private static final Set<String> NEGOTIATION = Set.of("Succeeded", "Failed");

    private static final Set<String> UDP_MODES = Set.of("Reliable", "Lossy");
    private static final Set<String> UDP_HANDSHAKES = Set.of("Completed", "Unanswered", "NotObserved");
    private static final int UDP_MINIMUM_MTU = 1132;
    private static final int UDP_MAXIMUM_MTU = 1232;
    private static final int UDP_HIGHEST_VERSION = 3;
    private static final int UDP_LINK_CANDIDATES = 200;

    private static final Logger LOG = LogManager.getLogger(RDPTable.class);

    private final TablesService tablesService;

    private final Timer totalReportTimer;

    public RDPTable(TablesService tablesService) {
        this.tablesService = tablesService;

        this.totalReportTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.RDP_TOTAL_REPORT_PROCESSING_TIMER);
    }

    public void handleReport(UUID tapUuid, DateTime timestamp, RdpSessionsReport report) {
        List<RdpSessionReport> sessions = limited(report.sessions(), "RDP sessions", tapUuid, LOG);
        List<RdpUdpTransportReport> udpTransports = limited(
                report.udpTransports(), "RDP UDP transports", tapUuid, LOG);

        if (sessions.isEmpty() && udpTransports.isEmpty()) {
            return;
        }

        try(Timer.Context ignored = totalReportTimer.time()) {
            tablesService.getNzyme().getDatabase().useTransaction(handle -> {
                if (!sessions.isEmpty()) {
                    writeSessions(handle, tapUuid, sessions);
                }

                // After the sessions: a transport is opened for a session that exists.
                if (!udpTransports.isEmpty()) {
                    writeUdpTransports(handle, tapUuid, udpTransports);
                }
            });
        }
    }

    private void writeSessions(Handle handle, UUID tapUuid, List<RdpSessionReport> sessions) {
        // The negotiation is complete in the first report of a session. Only what the client sends after it comes later.
        PreparedBatch batch = handle.prepareBatch("INSERT INTO rdp_sessions(tap_uuid, tcp_session_key, cookie, " +
                "routing_token, requested_protocols, client_flags, negotiation, security_protocol, " +
                "negotiation_failure, client_name, client_build, keyboard_layout, desktop_width, desktop_height, " +
                "correlation_id, client_address, server_address, " +
                "connection_status, bytes_count, established_at, terminated_at, most_recent_segment_time, " +
                "updated_at, created_at) VALUES(:tap_uuid, :tcp_session_key, :cookie, :routing_token, " +
                ":requested_protocols, :client_flags, :negotiation, :security_protocol, :negotiation_failure, " +
                ":client_name, :client_build, :keyboard_layout, :desktop_width, :desktop_height, " +
                ":correlation_id, :client_address::inet, :server_address::inet, " +
                ":connection_status, :bytes_count, :established_at, :terminated_at, :most_recent_segment_time, " +
                "NOW(), NOW()) " +
                "ON CONFLICT (tap_uuid, tcp_session_key) DO UPDATE SET " +
                "correlation_id = COALESCE(rdp_sessions.correlation_id, EXCLUDED.correlation_id), " +
                "client_address = COALESCE(rdp_sessions.client_address, EXCLUDED.client_address), " +
                "server_address = COALESCE(rdp_sessions.server_address, EXCLUDED.server_address), " +
                "client_name = COALESCE(EXCLUDED.client_name, rdp_sessions.client_name), " +
                "client_build = COALESCE(EXCLUDED.client_build, rdp_sessions.client_build), " +
                "keyboard_layout = COALESCE(EXCLUDED.keyboard_layout, rdp_sessions.keyboard_layout), " +
                "desktop_width = COALESCE(EXCLUDED.desktop_width, rdp_sessions.desktop_width), " +
                "desktop_height = COALESCE(EXCLUDED.desktop_height, rdp_sessions.desktop_height), " +
                "connection_status = EXCLUDED.connection_status, " +
                "bytes_count = GREATEST(rdp_sessions.bytes_count, EXCLUDED.bytes_count), " +
                "terminated_at = COALESCE(EXCLUDED.terminated_at, rdp_sessions.terminated_at), " +
                "most_recent_segment_time = GREATEST(rdp_sessions.most_recent_segment_time, " +
                "EXCLUDED.most_recent_segment_time), " +
                "updated_at = NOW()");

        // Two reports of one tap can be written at the same time. In key order they do not wait for each other.
        Map<String, RdpSessionReport> byKey = new TreeMap<>();
        for (RdpSessionReport session : sessions) {
            if (session != null && valid(session.sourceAddress(), session.destinationAddress(), session.sourcePort(),
                    session.destinationPort(), session.establishedAt(), session.mostRecentSegmentTime(),
                    session.connectionStatus())
                    && session.negotiation() != null && NEGOTIATION.contains(session.negotiation())) {
                byKey.put(Tools.buildL4Key(
                        session.establishedAt(),
                        session.sourceAddress(),
                        session.destinationAddress(),
                        session.sourcePort(),
                        session.destinationPort()), session);
            }
        }

        if (byKey.isEmpty()) {
            return;
        }

        for (Map.Entry<String, RdpSessionReport> entry : byKey.entrySet()) {
            RdpSessionReport session = entry.getValue();

            batch
                    .bind("tap_uuid", tapUuid)
                    .bind("tcp_session_key", entry.getKey())
                    .bind("cookie", text(session.cookie()))
                    .bind("routing_token", text(session.routingToken()))
                    .bindBySqlType("requested_protocols", texts(session.requestedProtocols()), Types.ARRAY)
                    .bindBySqlType("client_flags", texts(session.clientFlags()), Types.ARRAY)
                    .bind("negotiation", session.negotiation())
                    .bind("security_protocol", text(session.securityProtocol()))
                    .bind("negotiation_failure", text(session.negotiationFailure()))
                    .bind("client_name", text(session.clientName()))
                    .bind("client_build", unsigned32(session.clientBuild()))
                    .bind("keyboard_layout", unsigned32(session.keyboardLayout()))
                    .bind("desktop_width", dimension(session.desktopWidth()))
                    .bind("desktop_height", dimension(session.desktopHeight()))
                    .bind("correlation_id", correlationId(session.correlationId()))
                    .bind("client_address", session.sourceAddress())
                    .bind("server_address", session.destinationAddress())
                    .bind("connection_status", session.connectionStatus())
                    .bind("bytes_count", Math.max(session.bytesCount(), 0))
                    .bind("established_at", session.establishedAt())
                    .bind("terminated_at", session.terminatedAt())
                    .bind("most_recent_segment_time", session.mostRecentSegmentTime())
                    .add();
        }

        batch.execute();
    }

    private void writeUdpTransports(Handle handle, UUID tapUuid, List<RdpUdpTransportReport> transports) {
        PreparedBatch batch = handle.prepareBatch("INSERT INTO rdp_udp_transports(tap_uuid, udp_session_key, mode, " +
                "handshake, requested_version, version, upstream_mtu, downstream_mtu, correlation_id, " +
                "client_address, client_port, server_address, server_port, bytes_count, established_at, " +
                "terminated_at, most_recent_segment_time, updated_at, created_at) VALUES(:tap_uuid, " +
                ":udp_session_key, :mode, :handshake, :requested_version, :version, :upstream_mtu, " +
                ":downstream_mtu, :correlation_id, :client_address::inet, :client_port, :server_address::inet, " +
                ":server_port, :bytes_count, :established_at, :terminated_at, :most_recent_segment_time, " +
                "NOW(), NOW()) " +
                "ON CONFLICT (tap_uuid, udp_session_key) DO UPDATE SET " +
                "mode = COALESCE(EXCLUDED.mode, rdp_udp_transports.mode), " +
                "handshake = EXCLUDED.handshake, " +
                "requested_version = COALESCE(EXCLUDED.requested_version, rdp_udp_transports.requested_version), " +
                "version = COALESCE(EXCLUDED.version, rdp_udp_transports.version), " +
                "upstream_mtu = EXCLUDED.upstream_mtu, " +
                "downstream_mtu = EXCLUDED.downstream_mtu, " +
                "correlation_id = COALESCE(EXCLUDED.correlation_id, rdp_udp_transports.correlation_id), " +
                "bytes_count = GREATEST(rdp_udp_transports.bytes_count, EXCLUDED.bytes_count), " +
                // A transport goes on when the tap sees it again after its conversation ended.
                "terminated_at = EXCLUDED.terminated_at, " +
                "most_recent_segment_time = GREATEST(rdp_udp_transports.most_recent_segment_time, " +
                "EXCLUDED.most_recent_segment_time), " +
                "updated_at = NOW()");

        Map<String, RdpUdpTransportReport> byKey = new TreeMap<>();
        for (RdpUdpTransportReport transport : transports) {
            if (transport != null && valid(transport.sourceAddress(), transport.destinationAddress(),
                    transport.sourcePort(), transport.destinationPort(), transport.establishedAt(),
                    transport.mostRecentSegmentTime(), transport.connectionStatus())
                    && transport.handshake() != null && UDP_HANDSHAKES.contains(transport.handshake())
                    && udpMtu(transport.upstreamMtu()) && udpMtu(transport.downstreamMtu())) {
                byKey.put(Tools.buildL4Key(
                        transport.establishedAt(),
                        transport.sourceAddress(),
                        transport.destinationAddress(),
                        transport.sourcePort(),
                        transport.destinationPort()), transport);
            }
        }

        for (Map.Entry<String, RdpUdpTransportReport> entry : byKey.entrySet()) {
            RdpUdpTransportReport transport = entry.getValue();

            batch
                    .bind("tap_uuid", tapUuid)
                    .bind("udp_session_key", entry.getKey())
                    .bind("mode", transport.mode() != null && UDP_MODES.contains(transport.mode())
                            ? transport.mode() : null)
                    .bind("handshake", transport.handshake())
                    .bind("requested_version", udpVersion(transport.requestedVersion()))
                    .bind("version", udpVersion(transport.version()))
                    .bind("upstream_mtu", transport.upstreamMtu())
                    .bind("downstream_mtu", transport.downstreamMtu())
                    .bind("correlation_id", correlationId(transport.correlationId()))
                    .bind("client_address", transport.sourceAddress())
                    .bind("client_port", transport.sourcePort())
                    .bind("server_address", transport.destinationAddress())
                    .bind("server_port", transport.destinationPort())
                    .bind("bytes_count", Math.max(transport.bytesCount(), 0))
                    .bind("established_at", transport.establishedAt())
                    .bind("terminated_at", transport.terminatedAt())
                    .bind("most_recent_segment_time", transport.mostRecentSegmentTime())
                    .add();
        }

        if (byKey.isEmpty()) {
            return;
        }

        batch.execute();

        String[] written = byKey.keySet().toArray(new String[0]);

        /*
         * The session a transport belongs to: the one the same client opened to the same server with the same
         * correlation identifier. A client that sends none in one of the two leaves only the addresses, and then it is
         * the session that was in use when the transport started. Only sessions this tap recorded, and of those the
         * ones the two addresses opened last before the transport: a client opens a transport right after its
         * session, and two addresses can have any number of older sessions.
         */
        handle.createUpdate("UPDATE rdp_udp_transports AS u SET tcp_session_key = l.tcp_session_key, " +
                        "link_method = l.link_method, updated_at = NOW() " +
                        "FROM rdp_udp_transports AS c CROSS JOIN LATERAL (" +
                        "SELECT s.tcp_session_key, CASE WHEN s.correlation_id = c.correlation_id " +
                        "THEN 'CorrelationId' ELSE 'Addresses' END AS link_method " +
                        "FROM (SELECT r.tcp_session_key, r.correlation_id, r.established_at, r.terminated_at, " +
                        "r.most_recent_segment_time FROM rdp_sessions AS r " +
                        "WHERE r.tap_uuid = c.tap_uuid AND r.client_address = c.client_address " +
                        "AND r.server_address = c.server_address AND r.established_at <= c.established_at " +
                        "ORDER BY r.established_at DESC LIMIT " + UDP_LINK_CANDIDATES + ") AS s " +
                        "WHERE (s.correlation_id = c.correlation_id " +
                        "OR ((s.correlation_id IS NULL OR c.correlation_id IS NULL) " +
                        "AND s.most_recent_segment_time >= c.established_at - INTERVAL '1 minute' " +
                        "AND (s.terminated_at IS NULL OR s.terminated_at >= c.established_at))) " +
                        "ORDER BY COALESCE(s.correlation_id = c.correlation_id, false) DESC, " +
                        "s.established_at DESC, s.tcp_session_key ASC LIMIT 1) AS l " +
                        "WHERE c.tap_uuid = :tap_uuid AND c.udp_session_key = ANY(:keys) " +
                        "AND c.tcp_session_key IS NULL AND u.id = c.id")
                .bind("tap_uuid", tapUuid)
                .bind("keys", written)
                .execute();

        /*
         * One forged datagram is a request for a transport. What nobody answered in sight of the tap is only kept
         * as part of a session.
         */
        handle.createUpdate("DELETE FROM rdp_udp_transports WHERE tap_uuid = :tap_uuid " +
                        "AND udp_session_key = ANY(:keys) AND tcp_session_key IS NULL AND handshake <> 'Completed'")
                .bind("tap_uuid", tapUuid)
                .bind("keys", written)
                .execute();

        // A request the server never answered is not a transport the session used.
        handle.createUpdate("UPDATE rdp_sessions AS s SET udp_transport = a.udp_transport, " +
                        "udp_bytes_count = a.udp_bytes_count " +
                        "FROM (SELECT u.tcp_session_key, " +
                        "string_agg(DISTINCT COALESCE(u.mode, 'Unknown'), ', ' " +
                        "ORDER BY COALESCE(u.mode, 'Unknown') DESC) " +
                        "FILTER (WHERE u.handshake <> 'Unanswered') AS udp_transport, " +
                        "COALESCE(SUM(u.bytes_count) FILTER (WHERE u.handshake <> 'Unanswered'), 0)::bigint " +
                        "AS udp_bytes_count " +
                        "FROM rdp_udp_transports AS u " +
                        "WHERE u.tap_uuid = :tap_uuid AND u.tcp_session_key IN (" +
                        "SELECT r.tcp_session_key FROM rdp_udp_transports AS r WHERE r.tap_uuid = :tap_uuid " +
                        "AND r.udp_session_key = ANY(:keys) AND r.tcp_session_key IS NOT NULL) " +
                        "GROUP BY u.tcp_session_key) AS a " +
                        "WHERE s.tap_uuid = :tap_uuid AND s.tcp_session_key = a.tcp_session_key " +
                        "AND (s.udp_transport IS DISTINCT FROM a.udp_transport " +
                        "OR s.udp_bytes_count <> a.udp_bytes_count)")
                .bind("tap_uuid", tapUuid)
                .bind("keys", written)
                .execute();
    }

    private static boolean udpMtu(int mtu) {
        return mtu >= UDP_MINIMUM_MTU && mtu <= UDP_MAXIMUM_MTU;
    }

    private static Integer udpVersion(Integer version) {
        return version != null && version >= 1 && version <= UDP_HIGHEST_VERSION ? version : null;
    }

    @Override
    public void retentionClean() {
        // NOOP. Remove from plugin APIs if there remains no use. Database cleaned by category/tenant independently.
    }

}
