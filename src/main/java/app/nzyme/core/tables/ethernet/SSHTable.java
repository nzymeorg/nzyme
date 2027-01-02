package app.nzyme.core.tables.ethernet;

import app.nzyme.core.ethernet.ssh.SSH;
import app.nzyme.core.rest.resources.taps.reports.tables.ssh.SshAlgorithmsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.ssh.SshHostKeyReport;
import app.nzyme.core.rest.resources.taps.reports.tables.ssh.SshNegotiatedAlgorithmsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.ssh.SshSessionReport;
import app.nzyme.core.rest.resources.taps.reports.tables.ssh.SshSessionsReport;
import app.nzyme.core.assets.profile.AssetAttributeDimension;
import app.nzyme.core.assets.profile.AssetProfileBatch;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.tables.DataTable;
import app.nzyme.core.tables.TablesService;
import app.nzyme.core.util.MetricNames;
import app.nzyme.core.util.Tools;
import com.codahale.metrics.Timer;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.joda.time.DateTime;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

public class SSHTable implements DataTable {

    // What the tap reads off the network. Names are printable and hold no comma, as RFC 4251 asks of them.
    private static final Pattern ALGORITHM_NAME = Pattern.compile("[\\x21-\\x2b\\x2d-\\x7e]{1,64}");
    private static final Pattern FINGERPRINT = Pattern.compile("SHA256:[A-Za-z0-9+/]{43}");
    private static final int MAX_ALGORITHMS_PER_LIST = 64;
    private static final int MAX_KEY_BITS = 65_536;

    private final ObjectMapper om = JsonMapper.builder().build();

    private final TablesService tablesService;

    private final Timer totalReportTimer;

    public SSHTable(TablesService tablesService) {
        this.tablesService = tablesService;

        this.totalReportTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.SSH_TOTAL_REPORT_PROCESSING_TIMER);
    }

    public void handleReport(UUID tapUuid, DateTime timestamp, SshSessionsReport report) {
        tablesService.getNzyme().getDatabase().useHandle(handle -> {
            try(Timer.Context ignored = totalReportTimer.time()) {
                writeSessions(handle, tapUuid, report.sessions());
            }
        });
    }

    private void writeSessions(Handle handle, UUID tapUuid, List<SshSessionReport> sessions) {
        PreparedBatch insertBatch = handle.prepareBatch("INSERT INTO ssh_sessions(uuid, tap_uuid, " +
                "tcp_session_key, client_version_version, client_version_software, client_version_comments, " +
                "server_version_version, server_version_software, server_version_comments, kex_algorithm, " +
                "host_key_algorithm, encryption_algorithm_client_to_server, encryption_algorithm_server_to_client, " +
                "mac_algorithm_client_to_server, mac_algorithm_server_to_client, " +
                "compression_algorithm_client_to_server, compression_algorithm_server_to_client, host_key_type, " +
                "host_key_bits, host_key_fingerprint, host_key_certificate, kex_group_bits, kex_dh_group, " +
                "client_algorithms, server_algorithms, connection_status, " +
                "tunneled_bytes, established_at, terminated_at, most_recent_segment_time, updated_at, created_at) " +
                "VALUES(:uuid, :tap_uuid, :tcp_session_key, :client_version_version, :client_version_software, " +
                ":client_version_comments, :server_version_version, :server_version_software, " +
                ":server_version_comments, :kex_algorithm, :host_key_algorithm, " +
                ":encryption_algorithm_client_to_server, :encryption_algorithm_server_to_client, " +
                ":mac_algorithm_client_to_server, :mac_algorithm_server_to_client, " +
                ":compression_algorithm_client_to_server, :compression_algorithm_server_to_client, :host_key_type, " +
                ":host_key_bits, :host_key_fingerprint, :host_key_certificate, :kex_group_bits, :kex_dh_group, " +
                ":client_algorithms::jsonb, :server_algorithms::jsonb, " +
                ":connection_status, :tunneled_bytes, :established_at, :terminated_at, " +
                ":most_recent_segment_time, NOW(), NOW())");

        // The host key follows the first report of a session when it was not on the wire yet.
        PreparedBatch updateBatch = handle.prepareBatch("UPDATE ssh_sessions " +
                "SET connection_status = :connection_status, tunneled_bytes = :tunneled_bytes, " +
                "terminated_at = :terminated_at, most_recent_segment_time = :most_recent_segment_time, " +
                "kex_algorithm = COALESCE(:kex_algorithm, kex_algorithm), " +
                "host_key_algorithm = COALESCE(:host_key_algorithm, host_key_algorithm), " +
                "encryption_algorithm_client_to_server = COALESCE(:encryption_algorithm_client_to_server, " +
                "encryption_algorithm_client_to_server), " +
                "encryption_algorithm_server_to_client = COALESCE(:encryption_algorithm_server_to_client, " +
                "encryption_algorithm_server_to_client), " +
                "mac_algorithm_client_to_server = COALESCE(:mac_algorithm_client_to_server, " +
                "mac_algorithm_client_to_server), " +
                "mac_algorithm_server_to_client = COALESCE(:mac_algorithm_server_to_client, " +
                "mac_algorithm_server_to_client), " +
                "compression_algorithm_client_to_server = COALESCE(:compression_algorithm_client_to_server, " +
                "compression_algorithm_client_to_server), " +
                "compression_algorithm_server_to_client = COALESCE(:compression_algorithm_server_to_client, " +
                "compression_algorithm_server_to_client), " +
                "host_key_type = COALESCE(:host_key_type, host_key_type), " +
                "host_key_bits = COALESCE(:host_key_bits, host_key_bits), " +
                "host_key_fingerprint = COALESCE(:host_key_fingerprint, host_key_fingerprint), " +
                "host_key_certificate = COALESCE(:host_key_certificate, host_key_certificate), " +
                "kex_group_bits = COALESCE(:kex_group_bits, kex_group_bits), " +
                "kex_dh_group = COALESCE(:kex_dh_group, kex_dh_group), " +
                "client_algorithms = COALESCE(client_algorithms, :client_algorithms::jsonb), " +
                "server_algorithms = COALESCE(server_algorithms, :server_algorithms::jsonb), " +
                "updated_at = NOW() WHERE id = :id");

        for (SshSessionReport session : sessions) {
            String tcpSessionKey = Tools.buildL4Key(
                    session.establishedAt(),
                    session.sourceAddress(),
                    session.destinationAddress(),
                    session.sourcePort(),
                    session.destinationPort());

            Optional<Long> existingSession = handle.createQuery("SELECT id FROM ssh_sessions " +
                            "WHERE tcp_session_key = :tcp_session_key AND established_at = :established_at " +
                            "AND tap_uuid = :tap_uuid AND connection_status = :connection_status")
                    .bind("tcp_session_key", tcpSessionKey)
                    .bind("established_at", session.establishedAt())
                    .bind("tap_uuid", tapUuid)
                    .bind("connection_status", "Active")
                    .mapTo(Long.class)
                    .findOne();

            PreparedBatch batch = existingSession.isEmpty() ? insertBatch : updateBatch;
            bindHandshake(batch, session);

            if (existingSession.isEmpty()) {
                insertBatch
                        .bind("uuid", UUID.randomUUID())
                        .bind("tap_uuid", tapUuid)
                        .bind("tcp_session_key", tcpSessionKey)
                        .bind("client_version_version", session.clientVersion().version())
                        .bind("client_version_software", session.clientVersion().software())
                        .bind("client_version_comments", session.clientVersion().comments())
                        .bind("server_version_version", session.serverVersion().version())
                        .bind("server_version_software", session.serverVersion().software())
                        .bind("server_version_comments", session.serverVersion().comments())
                        .bind("connection_status", session.connectionStatus())
                        .bind("tunneled_bytes", session.tunneledBytes())
                        .bind("established_at", session.establishedAt())
                        .bind("terminated_at", session.terminatedAt())
                        .bind("most_recent_segment_time", session.mostRecentSegmentTime())
                        .add();
            } else {
                // Update existing open SSH session.
                updateBatch
                        .bind("connection_status", session.connectionStatus())
                        .bind("tunneled_bytes", session.tunneledBytes())
                        .bind("terminated_at", session.terminatedAt())
                        .bind("most_recent_segment_time", session.mostRecentSegmentTime())
                        .bind("id", existingSession)
                        .add();
            }
        }

        insertBatch.execute();
        updateBatch.execute();

        writeAssetProfiles(handle, tapUuid, sessions);
    }

    private void bindHandshake(PreparedBatch batch, SshSessionReport session) {
        SshNegotiatedAlgorithmsReport negotiated = session.negotiatedAlgorithms();
        SshHostKeyReport hostKey = session.hostKey();
        boolean hostKeyRead = hostKey != null && algorithm(hostKey.keyType()) != null
                && hostKey.fingerprint() != null && FINGERPRINT.matcher(hostKey.fingerprint()).matches();

        batch
                .bind("kex_algorithm", negotiated == null ? null : algorithm(negotiated.kex()))
                .bind("host_key_algorithm", negotiated == null ? null : algorithm(negotiated.hostKey()))
                .bind("encryption_algorithm_client_to_server",
                        negotiated == null ? null : algorithm(negotiated.encryptionClientToServer()))
                .bind("encryption_algorithm_server_to_client",
                        negotiated == null ? null : algorithm(negotiated.encryptionServerToClient()))
                .bind("mac_algorithm_client_to_server",
                        negotiated == null ? null : algorithm(negotiated.macClientToServer()))
                .bind("mac_algorithm_server_to_client",
                        negotiated == null ? null : algorithm(negotiated.macServerToClient()))
                .bind("compression_algorithm_client_to_server",
                        negotiated == null ? null : algorithm(negotiated.compressionClientToServer()))
                .bind("compression_algorithm_server_to_client",
                        negotiated == null ? null : algorithm(negotiated.compressionServerToClient()))
                .bind("host_key_type", hostKeyRead ? hostKey.keyType() : null)
                .bind("host_key_bits", hostKeyRead ? bits(hostKey.bits()) : null)
                .bind("host_key_fingerprint", hostKeyRead ? hostKey.fingerprint() : null)
                .bind("host_key_certificate", hostKeyRead ? (Boolean) hostKey.certificate() : null)
                .bind("kex_group_bits", bits(session.kexGroupBits()))
                .bind("kex_dh_group", KeyExchangeValues.dhGroupName(session.kexDhGroup(), session.kexGroupBits()))
                .bind("client_algorithms", algorithms(session.clientAlgorithms()))
                .bind("server_algorithms", algorithms(session.serverAlgorithms()));
    }

    @Nullable
    private static String algorithm(@Nullable String name) {
        return name != null && ALGORITHM_NAME.matcher(name).matches() ? name : null;
    }

    @Nullable
    private static Integer bits(@Nullable Long bits) {
        return bits != null && bits > 0 && bits <= MAX_KEY_BITS ? bits.intValue() : null;
    }

    @Nullable
    private String algorithms(@Nullable SshAlgorithmsReport report) {
        if (report == null) {
            return null;
        }

        List<List<String>> lists = Lists.newArrayList(
                report.kex(), report.hostKey(), report.encryptionClientToServer(), report.encryptionServerToClient(),
                report.macClientToServer(), report.macServerToClient(), report.compressionClientToServer(),
                report.compressionServerToClient()
        );

        Map<String, List<String>> algorithms = Maps.newLinkedHashMap();
        for (int i = 0; i < SSH.ALGORITHM_LISTS.size(); i++) {
            List<String> names = lists.get(i) == null ? List.of() : lists.get(i).stream()
                    .filter(name -> algorithm(name) != null)
                    .limit(MAX_ALGORITHMS_PER_LIST)
                    .toList();

            algorithms.put(SSH.ALGORITHM_LISTS.get(i), names);
        }

        return om.writeValueAsString(algorithms);
    }

    private void writeAssetProfiles(Handle handle, UUID tapUuid, List<SshSessionReport> sessions) {
        Optional<Tap> tap = tablesService.getNzyme().getTapManager().findTap(tapUuid);
        if (tap.isEmpty()) {
            return;
        }

        AssetProfileBatch profile = new AssetProfileBatch(
                tap.get(), tablesService.getNzyme().getEthernet().internalAddresses().ofTap(tap.get())
        );

        for (SshSessionReport session : sessions) {
            DateTime timestamp = session.mostRecentSegmentTime() != null
                    ? session.mostRecentSegmentTime() : session.establishedAt();

            profile.claimedAttribute(session.sourceMac(), session.sourceAddress(),
                    AssetAttributeDimension.SSH_CLIENT_SOFTWARE, session.clientVersion().software(), timestamp);
            profile.claimedAttribute(session.destinationMac(), session.destinationAddress(),
                    AssetAttributeDimension.SSH_SERVER_SOFTWARE, session.serverVersion().software(), timestamp);
        }

        profile.flush(handle);
    }

    @Override
    public void retentionClean() {
        // NOOP. Remove from plugin APIs if there remains no use. Database cleaned by category/tenant independently.
    }

}
