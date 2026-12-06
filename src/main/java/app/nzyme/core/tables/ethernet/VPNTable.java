package app.nzyme.core.tables.ethernet;

import app.nzyme.core.taps.intake.StorageErrors;
import app.nzyme.core.assets.profile.AssetProfileBatch;
import app.nzyme.core.assets.profile.AssetRole;
import app.nzyme.core.ethernet.InternalAddresses;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.integrations.geoip.GeoIpLookupResult;
import app.nzyme.core.integrations.geoip.GeoIpService;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import java.util.Map;
import app.nzyme.core.rest.resources.taps.reports.tables.vpn.VpnTunnelReport;
import app.nzyme.core.rest.resources.taps.reports.tables.vpn.VpnTunnelsReport;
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

import java.net.InetAddress;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static app.nzyme.core.util.Tools.stringtoInetAddress;

public class VPNTable implements DataTable {

    private static final Logger LOG = LogManager.getLogger(VPNTable.class);

    // A DERP relay forwards for the clients of a VPN and does not end their tunnels.
    private static final Set<String> SERVED_VPN_TYPES = Set.of("WireGuard", "OpenVPN");
    // The peers of a mesh connect to each other in both directions. None of them is the server of the other.
    private static final Set<String> MESH_PROVIDERS = Set.of("Tailscale");

    private final TablesService tablesService;
    private final GeoIpService geoIp;
    private final ObjectMapper om = JsonMapper.builder().build();

    private final Timer totalReportTimer;

    public VPNTable(TablesService tablesService) {
        this.tablesService = tablesService;
        this.geoIp = tablesService.getNzyme().getGeoIpService();

        this.totalReportTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.VPN_TOTAL_REPORT_PROCESSING_TIMER);
    }

    public void handleReport(UUID tapUuid, DateTime timestamp, VpnTunnelsReport report) {
        InternalAddresses.Rules internalAddresses = tablesService.getNzyme().getEthernet().internalAddresses().ofTap(tapUuid);

        tablesService.getNzyme().getDatabase().useHandle(handle -> {
            try(Timer.Context ignored = totalReportTimer.time()) {
                // Before the tunnels are written, which changes what is known about them.
                Optional<AssetProfileBatch> roles = vpnServerRoles(handle, tapUuid, report.tunnels(), internalAddresses);

                writeTunnels(handle, tapUuid, report.tunnels(), internalAddresses);

                roles.ifPresent(r -> r.flush(handle));
            }
        });
    }
    
    /*
     * The server of a VPN connection is its destination, once the client is known: from a handshake that was
     * answered, or from the SYN of a TCP session. Before that, the source is whichever peer the tap saw first.
     * A connection is reported for as long as the tap tracks it and counts in the report that first has its client
     * confirmed.
     */
    private Optional<AssetProfileBatch> vpnServerRoles(Handle handle,
                                                       UUID tapUuid,
                                                       List<VpnTunnelReport> tunnels,
                                                       InternalAddresses.Rules internalAddresses) {
        Optional<Tap> tap = tablesService.getNzyme().getTapManager().findTap(tapUuid);
        if (tap.isEmpty()) {
            return Optional.empty();
        }

        List<VpnTunnelReport> served = tunnels.stream()
                .filter(t -> t.clientConfirmed() && SERVED_VPN_TYPES.contains(t.vpnType())
                        && (t.provider() == null || !MESH_PROVIDERS.contains(t.provider()))
                        && AssetProfileBatch.isUsableMac(t.destinationMac()) && t.establishedAt() != null)
                .toList();
        if (served.isEmpty()) {
            return Optional.empty();
        }

        try {
            Set<String> sessionKeys = new HashSet<>();
            for (VpnTunnelReport tunnel : served) {
                sessionKeys.add(sessionKey(tunnel));
            }

            Set<String> countedBefore = new HashSet<>(handle.createQuery("SELECT session_key FROM vpn_tunnels " +
                            "WHERE tap_uuid = :tap_uuid AND client_confirmed " +
                            "AND session_key = ANY(string_to_array(:session_keys, ','))")
                    .bind("tap_uuid", tapUuid)
                    .bind("session_keys", String.join(",", sessionKeys))
                    .mapTo(String.class)
                    .list());

            AssetProfileBatch profile = new AssetProfileBatch(tap.get(), internalAddresses);
            for (VpnTunnelReport tunnel : served) {
                profile.serverRole(tunnel.destinationMac(), tunnel.destinationAddress(), AssetRole.VPN_SERVER,
                        tunnel.mostRecentSegmentTime(), countedBefore.contains(sessionKey(tunnel)) ? 0 : 1);
            }

            return Optional.of(profile);
        } catch (Exception e) {
            StorageErrors.rethrowIfFromDatabase(e);
            LOG.error("Could not determine VPN server roles.", e);
            return Optional.empty();
        }
    }

    private static String sessionKey(VpnTunnelReport tunnel) {
        return Tools.buildL4Key(
                tunnel.establishedAt(),
                tunnel.sourceAddress(),
                tunnel.destinationAddress(),
                tunnel.sourcePort(),
                tunnel.destinationPort());
    }

    private void writeTunnels(Handle handle,
                              UUID tapUuid,
                              List<VpnTunnelReport> tunnels,
                              InternalAddresses.Rules internalAddresses) {
        PreparedBatch batch = handle.prepareBatch("INSERT INTO vpn_tunnels(uuid, tap_uuid, session_key, " +
                "untimed_session_key, l4_type, vpn_type, handshake_status, client_confirmed, message_types, provider, " +
                "server_name, details, connection_status, " +
                "tunneled_bytes, source_mac, source_address, source_port, source_address_is_site_local, " +
                "source_address_is_loopback, source_address_is_multicast, source_address_geo_asn_number, " +
                "source_address_geo_asn_name, source_address_geo_asn_domain, source_address_geo_city, " +
                "source_address_geo_country_code, source_address_geo_latitude, source_address_geo_longitude, " +
                "destination_mac, destination_address, destination_port, destination_address_is_site_local, " +
                "destination_address_is_loopback, destination_address_is_multicast, " +
                "destination_address_geo_asn_number, destination_address_geo_asn_name, " +
                "destination_address_geo_asn_domain, destination_address_geo_city, " +
                "destination_address_geo_country_code, destination_address_geo_latitude, " +
                "destination_address_geo_longitude, established_at, terminated_at, most_recent_segment_time, " +
                "updated_at, created_at) VALUES(:uuid, :tap_uuid, :session_key, :untimed_session_key, :l4_type, " +
                ":vpn_type, :handshake_status, :client_confirmed, :message_types, :provider, :server_name, " +
                ":details::jsonb, " +
                ":connection_status, " +
                ":tunneled_bytes, :source_mac, " +
                ":source_address::inet, :source_port, :source_address_is_site_local, :source_address_is_loopback, " +
                ":source_address_is_multicast, :source_address_geo_asn_number, :source_address_geo_asn_name, " +
                ":source_address_geo_asn_domain, :source_address_geo_city, :source_address_geo_country_code, " +
                ":source_address_geo_latitude, :source_address_geo_longitude, :destination_mac, " +
                ":destination_address::inet, :destination_port, :destination_address_is_site_local, " +
                ":destination_address_is_loopback, :destination_address_is_multicast, " +
                ":destination_address_geo_asn_number, :destination_address_geo_asn_name, " +
                ":destination_address_geo_asn_domain, :destination_address_geo_city, " +
                ":destination_address_geo_country_code, :destination_address_geo_latitude, " +
                ":destination_address_geo_longitude, :established_at, :terminated_at, :most_recent_segment_time, " +
                "NOW(), NOW()) " +
                "ON CONFLICT (tap_uuid, session_key) DO UPDATE SET " +
                "handshake_status = EXCLUDED.handshake_status, " +
                "client_confirmed = vpn_tunnels.client_confirmed OR EXCLUDED.client_confirmed, " +
                "message_types = EXCLUDED.message_types, " +
                "provider = COALESCE(EXCLUDED.provider, vpn_tunnels.provider), " +
                "server_name = COALESCE(EXCLUDED.server_name, vpn_tunnels.server_name), " +
                "details = EXCLUDED.details, " +
                "connection_status = EXCLUDED.connection_status, " +
                "tunneled_bytes = GREATEST(vpn_tunnels.tunneled_bytes, EXCLUDED.tunneled_bytes), " +
                "source_mac = COALESCE(EXCLUDED.source_mac, vpn_tunnels.source_mac), " +
                "source_address = EXCLUDED.source_address, " +
                "source_port = EXCLUDED.source_port, " +
                "source_address_is_site_local = EXCLUDED.source_address_is_site_local, " +
                "source_address_is_loopback = EXCLUDED.source_address_is_loopback, " +
                "source_address_is_multicast = EXCLUDED.source_address_is_multicast, " +
                "source_address_geo_asn_number = EXCLUDED.source_address_geo_asn_number, " +
                "source_address_geo_asn_name = EXCLUDED.source_address_geo_asn_name, " +
                "source_address_geo_asn_domain = EXCLUDED.source_address_geo_asn_domain, " +
                "source_address_geo_city = EXCLUDED.source_address_geo_city, " +
                "source_address_geo_country_code = EXCLUDED.source_address_geo_country_code, " +
                "source_address_geo_latitude = EXCLUDED.source_address_geo_latitude, " +
                "source_address_geo_longitude = EXCLUDED.source_address_geo_longitude, " +
                "destination_mac = COALESCE(EXCLUDED.destination_mac, vpn_tunnels.destination_mac), " +
                "destination_address = EXCLUDED.destination_address, " +
                "destination_port = EXCLUDED.destination_port, " +
                "destination_address_is_site_local = EXCLUDED.destination_address_is_site_local, " +
                "destination_address_is_loopback = EXCLUDED.destination_address_is_loopback, " +
                "destination_address_is_multicast = EXCLUDED.destination_address_is_multicast, " +
                "destination_address_geo_asn_number = EXCLUDED.destination_address_geo_asn_number, " +
                "destination_address_geo_asn_name = EXCLUDED.destination_address_geo_asn_name, " +
                "destination_address_geo_asn_domain = EXCLUDED.destination_address_geo_asn_domain, " +
                "destination_address_geo_city = EXCLUDED.destination_address_geo_city, " +
                "destination_address_geo_country_code = EXCLUDED.destination_address_geo_country_code, " +
                "destination_address_geo_latitude = EXCLUDED.destination_address_geo_latitude, " +
                "destination_address_geo_longitude = EXCLUDED.destination_address_geo_longitude, " +
                "terminated_at = EXCLUDED.terminated_at, " +
                "most_recent_segment_time = GREATEST(vpn_tunnels.most_recent_segment_time, EXCLUDED.most_recent_segment_time), " +
                "updated_at = NOW() " +
                // Skip the write when the report carries nothing new.
                "WHERE (vpn_tunnels.handshake_status, vpn_tunnels.message_types, vpn_tunnels.provider, " +
                "vpn_tunnels.server_name, vpn_tunnels.details, vpn_tunnels.connection_status, " +
                "vpn_tunnels.tunneled_bytes, vpn_tunnels.source_mac, vpn_tunnels.source_address, " +
                "vpn_tunnels.source_port, vpn_tunnels.source_address_is_site_local, " +
                "vpn_tunnels.source_address_is_loopback, vpn_tunnels.source_address_is_multicast, " +
                "vpn_tunnels.source_address_geo_asn_number, vpn_tunnels.source_address_geo_asn_name, " +
                "vpn_tunnels.source_address_geo_asn_domain, vpn_tunnels.source_address_geo_city, " +
                "vpn_tunnels.source_address_geo_country_code, vpn_tunnels.source_address_geo_latitude, " +
                "vpn_tunnels.source_address_geo_longitude, vpn_tunnels.destination_mac, " +
                "vpn_tunnels.destination_address, vpn_tunnels.destination_port, " +
                "vpn_tunnels.destination_address_is_site_local, vpn_tunnels.destination_address_is_loopback, " +
                "vpn_tunnels.destination_address_is_multicast, vpn_tunnels.destination_address_geo_asn_number, " +
                "vpn_tunnels.destination_address_geo_asn_name, vpn_tunnels.destination_address_geo_asn_domain, " +
                "vpn_tunnels.destination_address_geo_city, vpn_tunnels.destination_address_geo_country_code, " +
                "vpn_tunnels.destination_address_geo_latitude, vpn_tunnels.destination_address_geo_longitude, " +
                "vpn_tunnels.terminated_at, vpn_tunnels.most_recent_segment_time, vpn_tunnels.client_confirmed) " +
                "IS DISTINCT FROM " +
                "(EXCLUDED.handshake_status, EXCLUDED.message_types, COALESCE(EXCLUDED.provider, " +
                "vpn_tunnels.provider), COALESCE(EXCLUDED.server_name, vpn_tunnels.server_name), " +
                "EXCLUDED.details, EXCLUDED.connection_status, GREATEST(vpn_tunnels.tunneled_bytes, " +
                "EXCLUDED.tunneled_bytes), COALESCE(EXCLUDED.source_mac, vpn_tunnels.source_mac), " +
                "EXCLUDED.source_address, EXCLUDED.source_port, EXCLUDED.source_address_is_site_local, " +
                "EXCLUDED.source_address_is_loopback, EXCLUDED.source_address_is_multicast, " +
                "EXCLUDED.source_address_geo_asn_number, EXCLUDED.source_address_geo_asn_name, " +
                "EXCLUDED.source_address_geo_asn_domain, EXCLUDED.source_address_geo_city, " +
                "EXCLUDED.source_address_geo_country_code, EXCLUDED.source_address_geo_latitude, " +
                "EXCLUDED.source_address_geo_longitude, COALESCE(EXCLUDED.destination_mac, " +
                "vpn_tunnels.destination_mac), EXCLUDED.destination_address, EXCLUDED.destination_port, " +
                "EXCLUDED.destination_address_is_site_local, EXCLUDED.destination_address_is_loopback, " +
                "EXCLUDED.destination_address_is_multicast, EXCLUDED.destination_address_geo_asn_number, " +
                "EXCLUDED.destination_address_geo_asn_name, EXCLUDED.destination_address_geo_asn_domain, " +
                "EXCLUDED.destination_address_geo_city, EXCLUDED.destination_address_geo_country_code, " +
                "EXCLUDED.destination_address_geo_latitude, EXCLUDED.destination_address_geo_longitude, " +
                "EXCLUDED.terminated_at, GREATEST(vpn_tunnels.most_recent_segment_time, " +
                "EXCLUDED.most_recent_segment_time), vpn_tunnels.client_confirmed OR EXCLUDED.client_confirmed)");

        int count = 0;
        for (VpnTunnelReport tunnel : tunnels) {
            try {
                String sessionKey = sessionKey(tunnel);

                String untimedSessionKey = Tools.buildUntimedL4Key(
                        tunnel.sourceAddress(),
                        tunnel.destinationAddress(),
                        tunnel.sourcePort(),
                        tunnel.destinationPort());

                InetAddress sourceAddress = stringtoInetAddress(tunnel.sourceAddress());
                InetAddress destinationAddress = stringtoInetAddress(tunnel.destinationAddress());
                Optional<GeoIpLookupResult> sourceGeo = geoIp.lookup(sourceAddress);
                Optional<GeoIpLookupResult> destinationGeo = geoIp.lookup(destinationAddress);

                String messageTypes = tunnel.messageTypes() == null || tunnel.messageTypes().isEmpty()
                        ? null : String.join(",", tunnel.messageTypes());

                batch
                        .bind("uuid", UUID.randomUUID())
                        .bind("tap_uuid", tapUuid)
                        .bind("session_key", sessionKey)
                        .bind("untimed_session_key", untimedSessionKey)
                        .bind("l4_type", tunnel.transport().toUpperCase())
                        .bind("vpn_type", tunnel.vpnType())
                        .bind("handshake_status", tunnel.handshakeStatus())
                        .bind("client_confirmed", tunnel.clientConfirmed())
                        .bind("message_types", messageTypes)
                        .bind("provider", tunnel.provider())
                        .bind("server_name", tunnel.serverName())
                        .bind("details", om.writeValueAsString(tunnel.details() == null ? Map.of() : tunnel.details()))
                        .bind("connection_status", tunnel.connectionStatus())
                        .bind("tunneled_bytes", tunnel.tunneledBytes())
                        .bind("source_mac", tunnel.sourceMac())
                        .bind("source_address", tunnel.sourceAddress())
                        .bind("source_port", tunnel.sourcePort())
                        .bind("source_address_is_site_local", internalAddresses.isSiteLocal(sourceAddress))
                        .bind("source_address_is_loopback", sourceAddress.isLoopbackAddress())
                        .bind("source_address_is_multicast", sourceAddress.isMulticastAddress())
                        .bind("source_address_geo_asn_number", sourceGeo.map(g -> g.asn().number()).orElse(null))
                        .bind("source_address_geo_asn_name", sourceGeo.map(g -> g.asn().name()).orElse(null))
                        .bind("source_address_geo_asn_domain", sourceGeo.map(g -> g.asn().domain()).orElse(null))
                        .bind("source_address_geo_city", sourceGeo.map(g -> g.geo().city()).orElse(null))
                        .bind("source_address_geo_country_code", sourceGeo.map(g -> g.geo().countryCode()).orElse(null))
                        .bind("source_address_geo_latitude", sourceGeo.map(g -> g.geo().latitude()).orElse(null))
                        .bind("source_address_geo_longitude", sourceGeo.map(g -> g.geo().longitude()).orElse(null))
                        .bind("destination_mac", tunnel.destinationMac())
                        .bind("destination_address", tunnel.destinationAddress())
                        .bind("destination_port", tunnel.destinationPort())
                        .bind("destination_address_is_site_local", internalAddresses.isSiteLocal(destinationAddress))
                        .bind("destination_address_is_loopback", destinationAddress.isLoopbackAddress())
                        .bind("destination_address_is_multicast", destinationAddress.isMulticastAddress())
                        .bind("destination_address_geo_asn_number", destinationGeo.map(g -> g.asn().number()).orElse(null))
                        .bind("destination_address_geo_asn_name", destinationGeo.map(g -> g.asn().name()).orElse(null))
                        .bind("destination_address_geo_asn_domain", destinationGeo.map(g -> g.asn().domain()).orElse(null))
                        .bind("destination_address_geo_city", destinationGeo.map(g -> g.geo().city()).orElse(null))
                        .bind("destination_address_geo_country_code", destinationGeo.map(g -> g.geo().countryCode()).orElse(null))
                        .bind("destination_address_geo_latitude", destinationGeo.map(g -> g.geo().latitude()).orElse(null))
                        .bind("destination_address_geo_longitude", destinationGeo.map(g -> g.geo().longitude()).orElse(null))
                        .bind("established_at", tunnel.establishedAt())
                        .bind("terminated_at", tunnel.terminatedAt())
                        .bind("most_recent_segment_time", tunnel.mostRecentSegmentTime())
                        .add();
                count++;
            } catch (Exception e) {
                StorageErrors.rethrowIfFromDatabase(e);
                LOG.error("Could not write VPN tunnel.", e);
            }
        }

        if (count > 0) {
            batch.execute();
        }
    }

    @Override
    public void retentionClean() {
        // NOOP. Remove from plugin APIs if there remains no use. Database cleaned by category/tenant independently.
    }

}
