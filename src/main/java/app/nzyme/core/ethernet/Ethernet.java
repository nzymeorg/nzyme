package app.nzyme.core.ethernet;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.ethernet.arp.ARP;
import app.nzyme.core.ethernet.ndp.NDP;
import app.nzyme.core.ethernet.beacons.Beacons;
import app.nzyme.core.ethernet.dhcp.DHCP;
import app.nzyme.core.ethernet.dns.DNS;
import app.nzyme.core.ethernet.dns.tunnels.DnsTunnels;
import app.nzyme.core.ethernet.l4.L4;
import app.nzyme.core.ethernet.nat.NAT;
import app.nzyme.core.ethernet.portalintegrity.PortalIntegrity;
import app.nzyme.core.ethernet.recon.Recon;
import app.nzyme.core.ethernet.spoofing.Spoofing;
import app.nzyme.core.ethernet.icmp.ICMP;
import app.nzyme.core.ethernet.rtsp.RTSP;
import app.nzyme.core.ethernet.socks.SOCKS;
import app.nzyme.core.ethernet.vpn.VPN;
import app.nzyme.core.ethernet.ipv6transition.Ipv6Transition;
import app.nzyme.core.ethernet.rdp.RDP;
import app.nzyme.core.ethernet.remote.RemoteAccess;
import app.nzyme.core.ethernet.ssh.SSH;
import app.nzyme.core.ethernet.snmp.SNMP;
import app.nzyme.core.ethernet.vnc.VNC;
import app.nzyme.core.ethernet.tls.TLS;
import app.nzyme.core.ethernet.l4.tcp.TCP;
import app.nzyme.core.ethernet.time.ntp.NTP;
import app.nzyme.core.ethernet.segmentation.Segmentation;
import app.nzyme.core.ethernet.topology.Topology;
import app.nzyme.core.ethernet.webrtc.WebRTC;

public class Ethernet {

    private final NzymeNode nzyme;

    private final ARP arp;
    private final NDP ndp;
    private final DHCP dhcp;
    private final L4 l4;
    private final TCP tcp;
    private final DNS dns;
    private final DnsTunnels dnsTunnels;
    private final SSH ssh;
    private final VNC vnc;
    private final SNMP snmp;
    private final RDP rdp;
    private final RemoteAccess remoteAccess;
    private final TLS tls;
    private final SOCKS socks;
    private final VPN vpn;
    private final Ipv6Transition ipv6Transition;
    private final InternalAddressRewrites internalAddressRewrites;
    private final NTP ntp;
    private final RTSP rtsp;
    private final NAT nat;
    private final WebRTC webRtc;
    private final PortalIntegrity portalIntegrity;
    private final Beacons beacons;
    private final Recon recon;
    private final Spoofing spoofing;
    private final ICMP icmp;
    private final Topology topology;
    private final Segmentation segmentation;
    private final InternalAddresses internalAddresses;

    public Ethernet(NzymeNode nzyme) {
        this.nzyme = nzyme;

        this.arp = new ARP(this);
        this.ndp = new NDP(this);
        this.dhcp = new DHCP(this);
        this.l4 = new L4(this);
        this.tcp = new TCP(this);
        this.dns = new DNS(this);
        this.dnsTunnels = new DnsTunnels(nzyme);
        this.ssh = new SSH(this);
        this.vnc = new VNC(this);
        this.snmp = new SNMP(this);
        this.rdp = new RDP(this);
        this.remoteAccess = new RemoteAccess(nzyme);
        this.tls = new TLS(this);
        this.socks = new SOCKS(this);
        this.vpn = new VPN(this);
        this.ipv6Transition = new Ipv6Transition(this);
        this.internalAddressRewrites = new InternalAddressRewrites(nzyme);
        this.ntp = new NTP(this);
        this.rtsp = new RTSP(this);
        this.nat = new NAT(this);
        this.webRtc = new WebRTC(this);
        this.portalIntegrity = new PortalIntegrity(this);
        this.beacons = new Beacons(nzyme);
        this.recon = new Recon(nzyme);
        this.spoofing = new Spoofing(nzyme);
        this.icmp = new ICMP(this);
        this.topology = new Topology(this);
        this.internalAddresses = new InternalAddresses(nzyme);
        this.segmentation = new Segmentation(nzyme);
    }

    public NzymeNode getNzyme() {
        return this.nzyme;
    }

    public ARP arp() {
        return arp;
    }

    public NDP ndp() {
        return ndp;
    }

    public DHCP dhcp() {
        return dhcp;
    }

    public L4 l4() {
        return l4;
    }

    public TCP tcp() {
        return tcp;
    }

    public DNS dns() {
        return dns;
    }

    public SSH ssh() {
        return ssh;
    }

    public VNC vnc() {
        return vnc;
    }

    public SNMP snmp() {
        return snmp;
    }

    public RDP rdp() {
        return rdp;
    }

    public RemoteAccess remoteAccess() {
        return remoteAccess;
    }

    public TLS tls() {
        return tls;
    }

    public SOCKS socks() {
        return socks;
    }

    public VPN vpn() {
        return vpn;
    }

    public Ipv6Transition ipv6Transition() {
        return ipv6Transition;
    }

    public InternalAddressRewrites internalAddressRewrites() {
        return internalAddressRewrites;
    }

    public NTP ntp() {
        return ntp;
    }

    public RTSP rtsp() {
        return rtsp;
    }

    public NAT nat() {
        return nat;
    }

    public WebRTC webRtc() {
        return webRtc;
    }

    public Beacons beacons() {
        return beacons;
    }

    public Recon recon() {
        return recon;
    }

    public Spoofing spoofing() {
        return spoofing;
    }

    public DnsTunnels dnsTunnels() {
        return dnsTunnels;
    }

    public ICMP icmp() {
        return icmp;
    }

    public Topology topology() {
        return topology;
    }

    public Segmentation segmentation() {
        return segmentation;
    }

    public PortalIntegrity portalIntegrity() {
        return portalIntegrity;
    }

    public InternalAddresses internalAddresses() {
        return internalAddresses;
    }
}
