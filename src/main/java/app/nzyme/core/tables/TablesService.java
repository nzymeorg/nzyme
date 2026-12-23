/*
 * This file is part of Nzyme.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the Server Side Public License, version 1,
 * as published by MongoDB, Inc.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * Server Side Public License for more details.
 *
 * You should have received a copy of the Server Side Public License
 * along with this program. If not, see
 * <http://www.mongodb.com/licensing/server-side-public-license>.
 */

package app.nzyme.core.tables;

import app.nzyme.core.tables.bluetooth.BluetoothTable;
import app.nzyme.core.tables.dot11.Dot11Table;
import app.nzyme.core.tables.ethernet.*;
import app.nzyme.core.taps.intake.ReportIntake;
import app.nzyme.core.taps.intake.TapBackfills;
import app.nzyme.core.tables.uav.UAVTable;
import com.google.common.collect.ImmutableMap;
import com.google.common.util.concurrent.ThreadFactoryBuilder;
import app.nzyme.core.NzymeNode;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class TablesService {

    private static final Logger LOG = LogManager.getLogger(TablesService.class);

    private final NzymeNode nzyme;

    private final Map<String, DataTable> tables;

    private final ExecutorService processorPool;

    private final TapBackfills backfills;
    private final ReportIntake intake;

    public TablesService(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.backfills = new TapBackfills(nzyme);
        this.intake = new ReportIntake(nzyme, backfills);

        this.tables = new ImmutableMap.Builder<String, DataTable>()
                .put("dot11", new Dot11Table(this))
                .put("bluetooth", new BluetoothTable(this))
                .put("uav", new UAVTable(this))
                .put("arp", new ARPTable(this))
                .put("icmp", new ICMPTable(this))
                .put("ndp", new NDPTable(this))
                .put("dhcp", new DHCPTable(this))
                .put("tcp", new TCPTable(this))
                .put("udp", new UDPTable(this))
                .put("dns", new DNSTable(this))
                .put("nameres", new NameResolutionTable(this))
                .put("mdns", new MdnsServicesTable(this))
                .put("ssh", new SSHTable(this))
                .put("vnc", new VNCTable(this))
                .put("snmp", new SNMPTable(this))
                .put("rdp", new RDPTable(this))
                .put("remote_access", new RemoteAccessTable(this))
                .put("tls", new TLSTable(this))
                .put("socks", new SOCKSTable(this))
                .put("vpn", new VPNTable(this))
                .put("ipv6transition", new Ipv6TransitionTable(this))
                .put("ntp", new NTPTable(this))
                .put("rtsp", new RTSPTable(this))
                .put("nat", new NATTable(this))
                .put("webrtc", new WebRTCTable(this))
                .put("portalintegrity", new PortalIntegrityTable(this))
                .build();

        this.processorPool = Executors.newFixedThreadPool(
                nzyme.getConfiguration().performance().reportProcessorPoolSize(),
                new ThreadFactoryBuilder()
                        .setNameFormat("dot11-report-writer-%d")
                        .setDaemon(true)
                        .build()
        );

        Executors.newSingleThreadScheduledExecutor(
                new ThreadFactoryBuilder()
                        .setNameFormat("tables-cleaner-%d")
                        .setDaemon(true)
                        .build()
        ).scheduleAtFixedRate(this::retentionClean, 0, 1, TimeUnit.HOURS);

        Executors.newSingleThreadScheduledExecutor(
                new ThreadFactoryBuilder()
                        .setNameFormat("tap-report-housekeeping-%d")
                        .setDaemon(true)
                        .build()
        ).scheduleAtFixedRate(this::housekeeping, 1, 10, TimeUnit.MINUTES);
    }

    private void housekeeping() {
        // An exception that escapes would end the schedule for good.
        try {
            intake.receipts().prune();
            backfills.housekeeping();
        } catch (Throwable t) {
            LOG.error("Could not clean up tap report receipts and backfills.", t);
        }
    }

    public ReportIntake intake() {
        return intake;
    }

    public TapBackfills backfills() {
        return backfills;
    }

    private void retentionClean() {
        for (Map.Entry<String, DataTable> table : tables.entrySet()) {
            LOG.debug("Retention cleaning data table [{}].", table.getKey());
            table.getValue().retentionClean();
        }

    }

    public Dot11Table dot11() {
        return (Dot11Table) tables.get("dot11");
    }

    public BluetoothTable bluetooth() {
        return (BluetoothTable) tables.get("bluetooth");
    }

    public ICMPTable icmp() {
        return (ICMPTable) tables.get("icmp");
    }

    public NDPTable ndp() {
        return (NDPTable) tables.get("ndp");
    }

    public ARPTable arp() {
        return (ARPTable) tables.get("arp");
    }

    public DHCPTable dhcp() { return (DHCPTable) tables.get("dhcp"); }

    public DNSTable dns() {
        return (DNSTable) tables.get("dns");
    }

    public NameResolutionTable nameres() {
        return (NameResolutionTable) tables.get("nameres");
    }

    public MdnsServicesTable mdns() {
        return (MdnsServicesTable) tables.get("mdns");
    }

    public TCPTable tcp() {
        return (TCPTable) tables.get("tcp");
    }

    public UDPTable udp() {
        return (UDPTable) tables.get("udp");
    }

    public SSHTable ssh() {
        return (SSHTable) tables.get("ssh");
    }

    public VNCTable vnc() {
        return (VNCTable) tables.get("vnc");
    }

    public SNMPTable snmp() {
        return (SNMPTable) tables.get("snmp");
    }

    public RDPTable rdp() {
        return (RDPTable) tables.get("rdp");
    }

    public RemoteAccessTable remoteAccess() {
        return (RemoteAccessTable) tables.get("remote_access");
    }

    public TLSTable tls() {
        return (TLSTable) tables.get("tls");
    }

    public SOCKSTable socks() {
        return (SOCKSTable) tables.get("socks");
    }

    public VPNTable vpn() {
        return (VPNTable) tables.get("vpn");
    }

    public Ipv6TransitionTable ipv6Transition() {
        return (Ipv6TransitionTable) tables.get("ipv6transition");
    }

    public NTPTable ntp() {
        return (NTPTable) tables.get("ntp");
    }

    public RTSPTable rtsp() {
        return (RTSPTable) tables.get("rtsp");
    }

    public NATTable nat() {
        return (NATTable) tables.get("nat");
    }

    public WebRTCTable webRtc() {
        return (WebRTCTable) tables.get("webrtc");
    }

    public UAVTable uav() { return (UAVTable) tables.get("uav"); }

    public PortalIntegrityTable portalIntegrity() {
        return (PortalIntegrityTable) tables.get("portalintegrity");
    }

    public ExecutorService getProcessorPool() {
        return processorPool;
    }

    public NzymeNode getNzyme() {
        return nzyme;
    }

}
