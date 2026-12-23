package app.nzyme.core.tables.ethernet;

import app.nzyme.core.rest.resources.taps.reports.tables.vnc.VncSessionReport;
import app.nzyme.core.rest.resources.taps.reports.tables.vnc.VncSessionsReport;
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

public class VNCTable implements DataTable {

    private static final String NOT_OBSERVED = "NotObserved";
    private static final Set<String> AUTHENTICATION = Set.of(NOT_OBSERVED, "Succeeded", "Failed", "Refused");

    private static final Logger LOG = LogManager.getLogger(VNCTable.class);

    private final TablesService tablesService;

    private final Timer totalReportTimer;

    public VNCTable(TablesService tablesService) {
        this.tablesService = tablesService;

        this.totalReportTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.VNC_TOTAL_REPORT_PROCESSING_TIMER);
    }

    public void handleReport(UUID tapUuid, DateTime timestamp, VncSessionsReport report) {
        List<VncSessionReport> sessions = limited(report.sessions(), "VNC sessions", tapUuid, LOG);
        if (sessions.isEmpty()) {
            return;
        }

        try(Timer.Context ignored = totalReportTimer.time()) {
            tablesService.getNzyme().getDatabase().useTransaction(handle ->
                    writeSessions(handle, tapUuid, sessions));
        }
    }

    private void writeSessions(Handle handle, UUID tapUuid, List<VncSessionReport> sessions) {
        /*
         * The tap reports a session again whenever it read more of it, and an earlier report is never more complete
         * than a later one. What a report does not have keeps the value that is stored all the same, in case
         * reports of one session arrive out of order.
         */
        PreparedBatch batch = handle.prepareBatch("INSERT INTO vnc_sessions(tap_uuid, tcp_session_key, " +
                "client_version, server_version, security_types_offered, security_type, authentication, " +
                "failure_reason, desktop_name, framebuffer_width, framebuffer_height, reverse_connection, " +
                "connection_status, bytes_count, established_at, terminated_at, most_recent_segment_time, " +
                "updated_at, created_at) " +
                "VALUES(:tap_uuid, :tcp_session_key, :client_version, :server_version, :security_types_offered, " +
                ":security_type, :authentication, :failure_reason, :desktop_name, :framebuffer_width, " +
                ":framebuffer_height, :reverse_connection, :connection_status, :bytes_count, :established_at, " +
                ":terminated_at, :most_recent_segment_time, NOW(), NOW()) " +
                "ON CONFLICT (tap_uuid, tcp_session_key) DO UPDATE SET " +
                "reverse_connection = vnc_sessions.reverse_connection OR EXCLUDED.reverse_connection, " +
                "security_types_offered = CASE WHEN cardinality(EXCLUDED.security_types_offered) > 0 " +
                "THEN EXCLUDED.security_types_offered ELSE vnc_sessions.security_types_offered END, " +
                "security_type = COALESCE(EXCLUDED.security_type, vnc_sessions.security_type), " +
                "authentication = CASE WHEN EXCLUDED.authentication = '" + NOT_OBSERVED + "' " +
                "THEN vnc_sessions.authentication ELSE EXCLUDED.authentication END, " +
                "failure_reason = COALESCE(EXCLUDED.failure_reason, vnc_sessions.failure_reason), " +
                "desktop_name = COALESCE(EXCLUDED.desktop_name, vnc_sessions.desktop_name), " +
                "framebuffer_width = COALESCE(EXCLUDED.framebuffer_width, vnc_sessions.framebuffer_width), " +
                "framebuffer_height = COALESCE(EXCLUDED.framebuffer_height, vnc_sessions.framebuffer_height), " +
                "connection_status = EXCLUDED.connection_status, " +
                "bytes_count = GREATEST(vnc_sessions.bytes_count, EXCLUDED.bytes_count), " +
                "terminated_at = COALESCE(EXCLUDED.terminated_at, vnc_sessions.terminated_at), " +
                "most_recent_segment_time = GREATEST(vnc_sessions.most_recent_segment_time, " +
                "EXCLUDED.most_recent_segment_time), " +
                "updated_at = NOW()");

        // Two reports of one tap can be written at the same time. In key order they do not wait for each other.
        Map<String, VncSessionReport> byKey = new TreeMap<>();
        for (VncSessionReport session : sessions) {
            if (session != null && valid(session.sourceAddress(), session.destinationAddress(), session.sourcePort(),
                    session.destinationPort(), session.establishedAt(), session.mostRecentSegmentTime(),
                    session.connectionStatus())
                    && text(session.clientVersion()) != null && text(session.serverVersion()) != null) {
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

        for (Map.Entry<String, VncSessionReport> entry : byKey.entrySet()) {
            VncSessionReport session = entry.getValue();

            batch
                    .bind("tap_uuid", tapUuid)
                    .bind("tcp_session_key", entry.getKey())
                    .bind("client_version", text(session.clientVersion()))
                    .bind("server_version", text(session.serverVersion()))
                    .bindBySqlType("security_types_offered", texts(session.securityTypesOffered()), Types.ARRAY)
                    .bind("security_type", text(session.securityType()))
                    .bind("authentication", oneOf(session.authentication(), AUTHENTICATION, NOT_OBSERVED))
                    .bind("failure_reason", text(session.failureReason()))
                    .bind("desktop_name", text(session.desktopName()))
                    .bind("framebuffer_width", dimension(session.framebufferWidth()))
                    .bind("framebuffer_height", dimension(session.framebufferHeight()))
                    .bind("reverse_connection", Boolean.TRUE.equals(session.reverseConnection()))
                    .bind("connection_status", session.connectionStatus())
                    .bind("bytes_count", Math.max(session.bytesCount(), 0))
                    .bind("established_at", session.establishedAt())
                    .bind("terminated_at", session.terminatedAt())
                    .bind("most_recent_segment_time", session.mostRecentSegmentTime())
                    .add();
        }

        batch.execute();
    }

    @Override
    public void retentionClean() {
        // NOOP. Remove from plugin APIs if there remains no use. Database cleaned by category/tenant independently.
    }

}
