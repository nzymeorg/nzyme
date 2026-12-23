package app.nzyme.core.tables.ethernet;

import app.nzyme.core.assets.profile.AssetProfileBatch;
import app.nzyme.core.assets.profile.AssetRole;
import app.nzyme.core.ethernet.InternalAddresses;
import app.nzyme.core.ethernet.remote.RemoteAccess;
import app.nzyme.core.ethernet.remote.RemoteAccessField;
import app.nzyme.core.ethernet.remote.RemoteAccessProtocol;
import app.nzyme.core.rest.resources.taps.reports.tables.remoteaccess.RemoteAccessSessionReport;
import app.nzyme.core.rest.resources.taps.reports.tables.remoteaccess.RemoteAccessSessionsReport;
import app.nzyme.core.tables.DataTable;
import app.nzyme.core.tables.TablesService;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.taps.intake.StorageErrors;
import app.nzyme.core.util.MetricNames;
import app.nzyme.core.util.Tools;
import com.codahale.metrics.Timer;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.joda.time.DateTime;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static app.nzyme.core.tables.ethernet.RemoteSessionReportValues.*;

public class RemoteAccessTable implements DataTable {

    private static final Logger LOG = LogManager.getLogger(RemoteAccessTable.class);

    private static final long MAX_NUMBER = 4294967295L;

    private record Session(RemoteAccessProtocol protocol,
                           String sessionKey,
                           Map<String, Object> attributes,
                           RemoteAccessSessionReport report) { }

    private final TablesService tablesService;
    private final ObjectMapper om = JsonMapper.builder().build();
    private final Timer totalReportTimer;

    public RemoteAccessTable(TablesService tablesService) {
        this.tablesService = tablesService;
        this.totalReportTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.REMOTE_ACCESS_TOTAL_REPORT_PROCESSING_TIMER);
    }

    public void handleReport(UUID tapUuid, DateTime timestamp, RemoteAccessSessionsReport report) {
        // Two reports of one tap can be written at the same time. In key order they do not wait for each other.
        Map<String, Session> byKey = new TreeMap<>();
        for (RemoteAccessSessionReport session : limited(report.sessions(), "remote access sessions", tapUuid, LOG)) {
            accepted(session).ifPresent(s -> byKey.put(s.protocol().id() + s.sessionKey(), s));
        }

        if (byKey.isEmpty()) {
            return;
        }

        List<Session> sessions = Lists.newArrayList(byKey.values());

        InternalAddresses.Rules internalAddresses = tablesService.getNzyme().getEthernet()
                .internalAddresses().ofTap(tapUuid);

        try(Timer.Context ignored = totalReportTimer.time()) {
            tablesService.getNzyme().getDatabase().useTransaction(handle -> {
                // Before the sessions are written, which changes which of them are new.
                Optional<AssetProfileBatch> roles = controllerRoles(handle, tapUuid, sessions, internalAddresses);

                writeSessions(handle, tapUuid, sessions);

                roles.ifPresent(r -> r.flush(handle));
            });
        }
    }

    private Optional<Session> accepted(@Nullable RemoteAccessSessionReport session) {
        if (session == null || session.protocol() == null) {
            return Optional.empty();
        }

        Optional<RemoteAccessProtocol> protocol = RemoteAccessProtocol.ofId(session.protocol());
        if (protocol.isEmpty() || !protocol.get().l4Type().name().equals(session.transport())) {
            return Optional.empty();
        }

        if (!valid(session.sourceAddress(), session.destinationAddress(), session.sourcePort(),
                session.destinationPort(), session.establishedAt(), session.mostRecentSegmentTime(),
                session.connectionStatus())) {
            return Optional.empty();
        }

        String sessionKey = Tools.buildL4Key(
                session.establishedAt(),
                session.sourceAddress(),
                session.destinationAddress(),
                session.sourcePort(),
                session.destinationPort());

        return Optional.of(new Session(
                protocol.get(), sessionKey, attributes(protocol.get(), session.attributes()), session
        ));
    }

    // Only the fields of the protocol, and only values of the type of the field.
    private static Map<String, Object> attributes(RemoteAccessProtocol protocol, @Nullable Map<String, Object> reported) {
        Map<String, Object> attributes = Maps.newLinkedHashMap();
        if (reported == null) {
            return attributes;
        }

        for (RemoteAccessField field : protocol.fields()) {
            Object value = reported.get(field.name());

            Object accepted = switch (field.type()) {
                case TEXT -> value instanceof String s ? text(s) : null;
                case ENUM -> value instanceof String s && field.values().contains(s) ? s : null;
                case NUMBER -> value instanceof Number n && n.longValue() >= 0 && n.longValue() <= MAX_NUMBER
                        && n.doubleValue() == n.longValue() ? (Long) n.longValue() : null;
                case FLAG -> value instanceof Boolean b ? b : null;
            };

            if (accepted != null) {
                attributes.put(field.name(), accepted);
            }
        }

        return attributes;
    }

    private void writeSessions(Handle handle, UUID tapUuid, List<Session> sessions) {
        /*
         * The tap reports a session again whenever it read more of it. What a later report has replaces what is
         * stored, and what it does not have stays: a report can be without a value that an earlier one had, like
         * the banner of a Telnet server once the client has typed.
         */
        PreparedBatch batch = handle.prepareBatch("INSERT INTO " + RemoteAccess.TABLE + "(tap_uuid, protocol, " +
                "l4_type, session_key, attributes, connection_status, bytes_count, established_at, terminated_at, " +
                "most_recent_segment_time, updated_at, created_at) VALUES(:tap_uuid, :protocol, :l4_type, " +
                ":session_key, :attributes::jsonb, :connection_status, :bytes_count, :established_at, " +
                ":terminated_at, :most_recent_segment_time, NOW(), NOW()) " +
                "ON CONFLICT (tap_uuid, protocol, session_key) DO UPDATE SET " +
                "attributes = " + RemoteAccess.TABLE + ".attributes || :decided_attributes::jsonb, " +
                "connection_status = EXCLUDED.connection_status, " +
                "bytes_count = GREATEST(" + RemoteAccess.TABLE + ".bytes_count, EXCLUDED.bytes_count), " +
                "terminated_at = COALESCE(EXCLUDED.terminated_at, " + RemoteAccess.TABLE + ".terminated_at), " +
                "most_recent_segment_time = GREATEST(" + RemoteAccess.TABLE + ".most_recent_segment_time, " +
                "EXCLUDED.most_recent_segment_time), " +
                "updated_at = NOW()");

        for (Session session : sessions) {
            Map<String, Object> decided = Maps.newLinkedHashMap(session.attributes());
            decided.values().removeIf(RemoteAccessField.NOT_OBSERVED::equals);

            batch
                    .bind("tap_uuid", tapUuid)
                    .bind("protocol", session.protocol().id())
                    .bind("l4_type", session.protocol().l4Type().name())
                    .bind("session_key", session.sessionKey())
                    .bind("attributes", om.writeValueAsString(session.attributes()))
                    .bind("decided_attributes", om.writeValueAsString(decided))
                    .bind("connection_status", session.report().connectionStatus())
                    .bind("bytes_count", Math.max(session.report().bytesCount(), 0))
                    .bind("established_at", session.report().establishedAt())
                    .bind("terminated_at", session.report().terminatedAt())
                    .bind("most_recent_segment_time", session.report().mostRecentSegmentTime())
                    .add();
        }

        batch.execute();
    }

    /*
     * The tags of UDP conversations give no roles, because their destination is only the best guess of the tap. An
     * IPMI session is only reported when its destination answered requests of a session as a management controller.
     * A session is reported for as long as the tap tracks it and counts in its first report.
     */
    private Optional<AssetProfileBatch> controllerRoles(Handle handle,
                                                        UUID tapUuid,
                                                        List<Session> sessions,
                                                        InternalAddresses.Rules internalAddresses) {
        List<Session> served = sessions.stream()
                .filter(s -> s.protocol() == RemoteAccessProtocol.IPMI
                        && AssetProfileBatch.isUsableMac(s.report().destinationMac()))
                .toList();
        if (served.isEmpty()) {
            return Optional.empty();
        }

        Optional<Tap> tap = tablesService.getNzyme().getTapManager().findTap(tapUuid);
        if (tap.isEmpty()) {
            return Optional.empty();
        }

        try {
            Set<String> countedBefore = new HashSet<>(handle.createQuery("SELECT session_key FROM " +
                            RemoteAccess.TABLE + " WHERE tap_uuid = :tap_uuid AND protocol = :protocol " +
                            "AND session_key = ANY(string_to_array(:session_keys, ','))")
                    .bind("tap_uuid", tapUuid)
                    .bind("protocol", RemoteAccessProtocol.IPMI.id())
                    .bind("session_keys", String.join(",", served.stream().map(Session::sessionKey).toList()))
                    .mapTo(String.class)
                    .list());

            AssetProfileBatch profile = new AssetProfileBatch(tap.get(), internalAddresses);
            for (Session session : served) {
                profile.serverRole(session.report().destinationMac(), session.report().destinationAddress(),
                        AssetRole.IPMI_CONTROLLER, session.report().mostRecentSegmentTime(),
                        countedBefore.contains(session.sessionKey()) ? 0 : 1);
            }

            return Optional.of(profile);
        } catch (Exception e) {
            StorageErrors.rethrowIfFromDatabase(e);
            LOG.error("Could not determine IPMI controller roles.", e);
            return Optional.empty();
        }
    }

    @Override
    public void retentionClean() {
        // NOOP. Remove from plugin APIs if there remains no use. Database cleaned by category/tenant independently.
    }

}
