package app.nzyme.core.rest.resources.taps;

import io.swagger.v3.oas.annotations.Hidden;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.rest.authentication.AuthenticatedTap;
import app.nzyme.core.rest.authentication.TapSecured;
import app.nzyme.core.rest.resources.taps.reports.tables.arp.ArpPacketsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.mdns.MdnsServicesReport;
import app.nzyme.core.rest.resources.taps.reports.tables.nameres.NameResolutionResponsesReport;
import app.nzyme.core.rest.resources.taps.reports.tables.icmp.IcmpReport;
import app.nzyme.core.rest.resources.taps.reports.tables.ndp.NdpReport;
import app.nzyme.core.rest.resources.taps.reports.tables.bluetooth.BluetoothDevicesReport;
import app.nzyme.core.rest.resources.taps.reports.tables.dhcp.DhcpTransactionsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.dns.DnsTablesReport;
import app.nzyme.core.rest.resources.taps.reports.tables.dot11.Dot11TablesReport;
import app.nzyme.core.rest.resources.taps.reports.tables.nat.NatTraversalReport;
import app.nzyme.core.rest.resources.taps.reports.tables.ntp.NTPTransactionsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.portalintegrity.PortalIntegrityUrlReport;
import app.nzyme.core.rest.resources.taps.reports.tables.rtsp.RtspStreamsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.socks.SocksTunnelsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.vpn.VpnTunnelsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.ipv6transition.Ipv6TransitionTunnelsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.rdp.RdpSessionsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.remoteaccess.RemoteAccessSessionsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.ssh.SshSessionsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.snmp.SnmpReport;
import app.nzyme.core.rest.resources.taps.reports.tables.vnc.VncSessionsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.tcp.TcpProbesReport;
import app.nzyme.core.rest.resources.taps.reports.tables.tcp.TcpSessionsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.tls.TlsSessionsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.uav.UavsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.udp.UdpConversationsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.webrtc.WebRTCConversationsReport;
import app.nzyme.core.taps.intake.ReportIntake;
import app.nzyme.core.taps.intake.StorageErrors;
import app.nzyme.plugin.Subsystem;
import jakarta.inject.Inject;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;

import java.util.function.BiConsumer;

@Hidden // Not part of the user-facing REST API.
@Path("/api/taps/tables")
@TapSecured
@Produces(MediaType.APPLICATION_JSON)
public class TablesResource {

    private static final Logger LOG = LogManager.getLogger(TablesResource.class);

    private static final int UNPROCESSABLE = 422;

    @Inject
    private NzymeNode nzyme;

    /*
     * REMEMBER: The `TapTableSizeInterceptor` will consider all requests that include `api/taps/tables` in
     * their request URI.
     */

    @POST
    @Path("/dot11/summary")
    public Response dot11Summary(@Context SecurityContext sc, @Context HttpHeaders headers, Dot11TablesReport report) {
        return store(sc, headers, Subsystem.DOT11, "802.11 summary report", report, (tap, generatedAt) ->
                nzyme.getTablesService().dot11().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/bluetooth/devices")
    public Response bluetoothDevices(@Context SecurityContext sc, @Context HttpHeaders headers, BluetoothDevicesReport report) {
        return store(sc, headers, Subsystem.BLUETOOTH, "Bluetooth devices report", report, (tap, generatedAt) ->
                nzyme.getTablesService().bluetooth().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/tcp/sessions")
    public Response tcpSessions(@Context SecurityContext sc, @Context HttpHeaders headers, TcpSessionsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "TCP sessions report", report, (tap, generatedAt) ->
                nzyme.getTablesService().tcp().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/tcp/probes")
    public Response tcpProbes(@Context SecurityContext sc, @Context HttpHeaders headers, TcpProbesReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "TCP probes report", report, (tap, generatedAt) ->
                nzyme.getTablesService().tcp().handleProbesReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/udp/conversations")
    public Response udpConversations(@Context SecurityContext sc, @Context HttpHeaders headers, UdpConversationsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "UDP conversations report", report, (tap, generatedAt) ->
                nzyme.getTablesService().udp().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/dns/summary")
    public Response dnsSummary(@Context SecurityContext sc, @Context HttpHeaders headers, DnsTablesReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "DNS summary report", report, (tap, generatedAt) ->
                nzyme.getTablesService().dns().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/ssh/sessions")
    public Response sshSessions(@Context SecurityContext sc, @Context HttpHeaders headers, SshSessionsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "SSH sessions report", report, (tap, generatedAt) ->
                nzyme.getTablesService().ssh().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/vnc/sessions")
    public Response vncSessions(@Context SecurityContext sc, @Context HttpHeaders headers, VncSessionsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "VNC sessions report", report, (tap, generatedAt) ->
                nzyme.getTablesService().vnc().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/rdp/sessions")
    public Response rdpSessions(@Context SecurityContext sc, @Context HttpHeaders headers, RdpSessionsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "RDP sessions report", report, (tap, generatedAt) ->
                nzyme.getTablesService().rdp().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/remoteaccess/sessions")
    public Response remoteAccessSessions(@Context SecurityContext sc, @Context HttpHeaders headers, RemoteAccessSessionsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "Remote access sessions report", report, (tap, generatedAt) ->
                nzyme.getTablesService().remoteAccess().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/tls/sessions")
    public Response tlsSessions(@Context SecurityContext sc, @Context HttpHeaders headers, TlsSessionsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "TLS sessions report", report, (tap, generatedAt) ->
                nzyme.getTablesService().tls().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/socks/tunnels")
    public Response socksTunnels(@Context SecurityContext sc, @Context HttpHeaders headers, SocksTunnelsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "SOCKS tunnels report", report, (tap, generatedAt) ->
                nzyme.getTablesService().socks().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/ipv6transition/tunnels")
    public Response ipv6TransitionTunnels(@Context SecurityContext sc, @Context HttpHeaders headers, Ipv6TransitionTunnelsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "IPv6 transition tunnels report", report, (tap, generatedAt) ->
                nzyme.getTablesService().ipv6Transition().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/vpn/tunnels")
    public Response vpnTunnels(@Context SecurityContext sc, @Context HttpHeaders headers, VpnTunnelsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "VPN tunnels report", report, (tap, generatedAt) ->
                nzyme.getTablesService().vpn().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/uav/uavs")
    public Response uavUavs(@Context SecurityContext sc, @Context HttpHeaders headers, UavsReport report) {
        return store(sc, headers, Subsystem.UAV, "UAVs report", report, (tap, generatedAt) ->
                nzyme.getTablesService().uav().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/dhcp/transactions")
    public Response dhcpTransactions(@Context SecurityContext sc, @Context HttpHeaders headers, DhcpTransactionsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "DHCP transactions report", report, (tap, generatedAt) ->
                nzyme.getTablesService().dhcp().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/arp/packets")
    public Response arpPackets(@Context SecurityContext sc, @Context HttpHeaders headers, ArpPacketsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "ARP packets report", report, (tap, generatedAt) ->
                nzyme.getTablesService().arp().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/nameres/responses")
    public Response nameResolutionResponses(@Context SecurityContext sc, @Context HttpHeaders headers, NameResolutionResponsesReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "name resolution responses report", report, (tap, generatedAt) ->
                nzyme.getTablesService().nameres().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/snmp/pairs")
    public Response snmpPairs(@Context SecurityContext sc, @Context HttpHeaders headers, SnmpReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "SNMP report", report, (tap, generatedAt) ->
                nzyme.getTablesService().snmp().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/mdns/services")
    public Response mdnsServices(@Context SecurityContext sc, @Context HttpHeaders headers, MdnsServicesReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "mDNS services report", report, (tap, generatedAt) ->
                nzyme.getTablesService().mdns().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/icmp/packets")
    public Response icmpPackets(@Context SecurityContext sc, @Context HttpHeaders headers, IcmpReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "ICMP report", report, (tap, generatedAt) ->
                nzyme.getTablesService().icmp().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/ndp/messages")
    public Response ndpMessages(@Context SecurityContext sc, @Context HttpHeaders headers, NdpReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "NDP report", report, (tap, generatedAt) ->
                nzyme.getTablesService().ndp().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/ntp/transactions")
    public Response ntpTransactions(@Context SecurityContext sc, @Context HttpHeaders headers, NTPTransactionsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "NTP transactions report", report, (tap, generatedAt) ->
                nzyme.getTablesService().ntp().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/rtsp/streams")
    public Response rtspStreams(@Context SecurityContext sc, @Context HttpHeaders headers, RtspStreamsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "RTSP transactions report", report, (tap, generatedAt) ->
                nzyme.getTablesService().rtsp().handleReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/nat/traversal")
    public Response natTraversals(@Context SecurityContext sc, @Context HttpHeaders headers, NatTraversalReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "NAT traversals report", report, (tap, generatedAt) ->
                nzyme.getTablesService().nat().handleTraversalReport(tap.getUuid(), generatedAt, report));
    }

    @POST
    @Path("/portalintegrity/url")
    public Response portalintegrityUrl(@Context SecurityContext sc, @Context HttpHeaders headers, PortalIntegrityUrlReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "portal integrity URL report", report, (tap, generatedAt) ->
                nzyme.getTablesService().portalIntegrity().handleUrlReport(tap.getUuid(), tap.getOrganizationId(), tap.getTenantId(), report));
    }

    @POST
    @Path("/webrtc/conversations")
    public Response webRTCConversations(@Context SecurityContext sc, @Context HttpHeaders headers, WebRTCConversationsReport report) {
        return store(sc, headers, Subsystem.ETHERNET, "WebRTC conversations report", report, (tap, generatedAt) ->
                nzyme.getTablesService().webRtc().handleReport(tap.getUuid(), generatedAt, report));
    }

    private Response store(SecurityContext sc,
                           HttpHeaders headers,
                           Subsystem subsystem,
                           String name,
                           Object report,
                           BiConsumer<AuthenticatedTap, DateTime> handler) {
        AuthenticatedTap tap = ((AuthenticatedTap) sc.getUserPrincipal());

        if (!nzyme.getSubsystems().isEnabled(subsystem, tap.getOrganizationId(), tap.getTenantId())) {
            LOG.debug("Rejecting {} from tap [{}]: Subsystem is disabled.", name, tap.getUuid());
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (report == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        LOG.debug("Received {} from tap [{}]: {}", name, tap.getUuid(), report);

        ReportIntake.Verdict verdict;
        try {
            verdict = nzyme.getTablesService().intake().accept(
                    tap,
                    headers.getHeaderString(ReportIntake.REPORT_ID_HEADER),
                    headers.getHeaderString(ReportIntake.GENERATED_AT_HEADER),
                    headers.getHeaderString(ReportIntake.AGE_HEADER),
                    generatedAt -> handler.accept(tap, generatedAt)
            );
        } catch (RuntimeException e) {
            if (!StorageErrors.isUnstorable(e)) {
                throw e;
            }

            /*
             * The tap would send this report again and again, and none of its other reports would get through
             * meanwhile. It is told not to. What the report recorded is lost.
             */
            LOG.error("Could not store {} of tap [{}]: it holds a value the database does not accept. Discarding " +
                    "the report.", name, tap.getUuid(), e);
            return Response.status(UNPROCESSABLE).build();
        }

        // The tap decides by the status what to do with the report: 2xx is done, 4xx is never sent again, 5xx is.
        return switch (verdict) {
            case STORED -> Response.status(Response.Status.CREATED).build();
            case STORED_BEFORE -> Response.ok().build();
            case BUSY -> Response.status(Response.Status.SERVICE_UNAVAILABLE)
                    .header(HttpHeaders.RETRY_AFTER, ReportIntake.retryAfterSeconds())
                    .build();
            case TOO_OLD -> Response.status(UNPROCESSABLE).build();
            case INVALID -> Response.status(Response.Status.BAD_REQUEST).build();
        };
    }

}
