use std::{sync::{Arc, Mutex}, thread};
use log::error;
use std::time::{Duration, Instant};
use crate::telemetry::{EventLog, TelemetryEvent};
use crate::wireless::bluetooth::tables::bluetooth_table::BluetoothTable;
use crate::configuration::Configuration;
use crate::state::tables::dot11_table::Dot11Table;
use crate::state::tables::dns_table::DnsTable;
use crate::state::tables::socks_table::SocksTable;
use crate::state::tables::ssh_table::SshTable;
use crate::state::tables::vnc_table::VncTable;
use crate::state::tables::rdp_table::RdpTable;
use crate::state::tables::remote_access_table::RemoteAccessTable;
use crate::state::tables::tls_table::TlsTable;
use crate::state::tables::tcp_table::{TcpTable, DEFAULT_HANDSHAKE_TIMEOUT_SECONDS};
use crate::state::tables::udp_table::UdpTable;
use crate::link::report_queue::ReportQueue;
use crate::messagebus::bus::Bus;

use crate::metrics::Metrics;
use crate::state::tables::arp_table::ArpTable;
use crate::state::tables::icmp_table::IcmpTable;
use crate::state::tables::ndp_table::NdpTable;
use crate::state::tables::dhcp_table::DhcpTable;
use crate::state::tables::name_resolution_table::NameResolutionTable;
use crate::state::tables::mdns_services_table::MdnsServicesTable;
use crate::state::tables::snmp_table::SnmpTable;
use crate::state::tables::ntp_table::NtpTable;
use crate::state::tables::rtsp_table::RtspTable;
use crate::state::tables::stun_table::StunTable;
use crate::state::tables::uav_table::UavTable;
use crate::state::tables::webrtc_table::WebRtcTable;
use crate::state::tables::vpn_table::VpnTable;
use crate::state::tables::ipv6_transition_table::Ipv6TransitionTable;
use crate::wireless::dot11::engagement::engagement_control::EngagementControl;

pub struct Tables {
    pub dot11: Arc<Mutex<Dot11Table>>,
    pub bluetooth: Arc<Mutex<BluetoothTable>>,
    pub arp: Arc<Mutex<ArpTable>>,
    pub icmp: Arc<Mutex<IcmpTable>>,
    pub ndp: Arc<Mutex<NdpTable>>,
    pub dhcp: Arc<Mutex<DhcpTable>>,
    pub tcp: Arc<Mutex<TcpTable>>,
    pub udp: Arc<Mutex<UdpTable>>,
    pub dns: Arc<Mutex<DnsTable>>,
    pub nameres: Arc<Mutex<NameResolutionTable>>,
    pub mdns_services: Arc<Mutex<MdnsServicesTable>>,
    pub snmp: Arc<Mutex<SnmpTable>>,
    pub ssh: Arc<Mutex<SshTable>>,
    pub vnc: Arc<Mutex<VncTable>>,
    pub rdp: Arc<Mutex<RdpTable>>,
    pub remote_access: Arc<Mutex<RemoteAccessTable>>,
    pub tls: Arc<Mutex<TlsTable>>,
    pub socks: Arc<Mutex<SocksTable>>,
    pub ntp: Arc<Mutex<NtpTable>>,
    pub rtsp: Arc<Mutex<RtspTable>>,
    pub stun: Arc<Mutex<StunTable>>,
    pub webrtc: Arc<Mutex<WebRtcTable>>,
    pub vpn: Arc<Mutex<VpnTable>>,
    pub ipv6_transition: Arc<Mutex<Ipv6TransitionTable>>,
    pub uav: Arc<Mutex<UavTable>>,
    has_ethernet: bool,
    has_dot11: bool,
    has_bluetooth: bool,
    events: Arc<EventLog>
}

impl Tables {

    pub fn new(metrics: Arc<Mutex<Metrics>>,
               reports: Arc<ReportQueue>,
               ethernet_bus: Arc<Bus>,
               engagement_control: Arc<EngagementControl>,
               configuration: &Configuration,
               events: Arc<EventLog>) -> Self {
        let has_ethernet_default = configuration.ethernet_interfaces.as_ref()
            .is_some_and(|map| map.values().any(|i| i.active));
        let has_ethernet_raw = configuration.rawip_interfaces.as_ref()
            .is_some_and(|map| map.values().any(|i| i.active));
        let has_ethernet = has_ethernet_default || has_ethernet_raw;
        let has_bluetooth = configuration.bluetooth_interfaces.as_ref()
            .is_some_and(|map| map.values().any(|i| i.active));
        let has_dot11 = configuration.wifi_interfaces.as_ref()
            .is_some_and(|map| map.values().any(|i| i.active));

        Tables {
            dot11: Arc::new(Mutex::new(Dot11Table::new(reports.clone(), metrics.clone()))),
            bluetooth: Arc::new(Mutex::new(BluetoothTable::new(reports.clone(), metrics.clone()))),
            arp: Arc::new(Mutex::new(ArpTable::new(reports.clone(), metrics.clone()))),
            icmp: Arc::new(Mutex::new(IcmpTable::new(reports.clone(), metrics.clone()))),
            ndp: Arc::new(Mutex::new(NdpTable::new(reports.clone(), metrics.clone()))),
            dhcp: Arc::new(Mutex::new(DhcpTable::new(reports.clone(), metrics.clone()))),
            dns: Arc::new(Mutex::new(DnsTable::new(reports.clone(), metrics.clone()))),
            nameres: Arc::new(Mutex::new(NameResolutionTable::new(reports.clone(), metrics.clone()))),
            mdns_services: Arc::new(Mutex::new(MdnsServicesTable::new(reports.clone(), metrics.clone()))),
            snmp: Arc::new(Mutex::new(SnmpTable::new(reports.clone(), metrics.clone()))),
            tcp: Arc::new(Mutex::new(TcpTable::new(
                reports.clone(),
                ethernet_bus.clone(),
                metrics.clone(),
                configuration.protocols.tcp.reassembly_buffer_size,
                configuration.protocols.tcp.session_timeout_seconds,
                configuration.protocols.tcp.handshake_timeout_seconds
                    .unwrap_or(DEFAULT_HANDSHAKE_TIMEOUT_SECONDS)
            ))),
            udp: Arc::new(Mutex::new(UdpTable::new(reports.clone(), ethernet_bus.clone(), metrics.clone()))),
            ssh: Arc::new(Mutex::new(SshTable::new(reports.clone(), metrics.clone()))),
            vnc: Arc::new(Mutex::new(VncTable::new(reports.clone(), metrics.clone()))),
            rdp: Arc::new(Mutex::new(RdpTable::new(reports.clone(), metrics.clone()))),
            remote_access: Arc::new(Mutex::new(RemoteAccessTable::new(reports.clone(), metrics.clone()))),
            tls: Arc::new(Mutex::new(TlsTable::new(reports.clone(), metrics.clone()))),
            socks: Arc::new(Mutex::new(SocksTable::new(reports.clone(), metrics.clone()))),
            ntp: Arc::new(Mutex::new(NtpTable::new(reports.clone(), metrics.clone()))),
            rtsp: Arc::new(Mutex::new(RtspTable::new(reports.clone(), metrics.clone()))),
            stun: Arc::new(Mutex::new(StunTable::new(reports.clone(), metrics.clone()))),
            webrtc: Arc::new(Mutex::new(WebRtcTable::new(reports.clone(), metrics.clone()))),
            vpn: Arc::new(Mutex::new(VpnTable::new(reports.clone(), metrics.clone()))),
            ipv6_transition: Arc::new(Mutex::new(Ipv6TransitionTable::new(reports.clone(), metrics.clone()))),
            uav: Arc::new(Mutex::new(UavTable::new(reports.clone(), metrics.clone(), engagement_control))),
            has_ethernet,
            has_dot11,
            has_bluetooth,
            events
        }
    }

    pub fn run_jobs(&self) {
        loop {
            thread::sleep(Duration::from_secs(10));

            let cycle_started = Instant::now();
            let mut cycle: Vec<(String, u64)> = Vec::new();

            if self.has_dot11 {
                timed(&mut cycle, "dot11", || match self.dot11.lock() {
                    Ok(dot11) => dot11.process_report(),
                    Err(e) => error!("Could not acquire 802.11 table lock for report processing: {}", e)
                });
            }

            if self.has_bluetooth {
                timed(&mut cycle, "bluetooth", || match self.bluetooth.lock() {
                    Ok(bluetooth) => {
                        bluetooth.calculate_metrics();
                        bluetooth.process_report();
                    },
                    Err(e) => error!("Could not acquire Bluetooth table lock for report processing: {}", e)
                });
            }

            if self.has_ethernet {
                timed(&mut cycle, "arp", || match self.arp.lock() {
                    Ok(arp) => {
                        arp.calculate_metrics();
                        arp.process_report();
                    },
                    Err(e) => error!("Could not acquire ARP table lock for report processing: {}", e)
                });

                timed(&mut cycle, "icmp", || match self.icmp.lock() {
                    Ok(icmp) => {
                        icmp.calculate_metrics();
                        icmp.process_report();
                    },
                    Err(e) => error!("Could not acquire ICMP table lock for report processing: {}", e)
                });

                timed(&mut cycle, "ndp", || match self.ndp.lock() {
                    Ok(ndp) => {
                        ndp.calculate_metrics();
                        ndp.process_report();
                    },
                    Err(e) => error!("Could not acquire NDP table lock for report processing: {}", e)
                });

                timed(&mut cycle, "dhcp", || match self.dhcp.lock() {
                    Ok(dhcp) => {
                        dhcp.calculate_metrics();
                        dhcp.process_report();
                    },
                    Err(e) => error!("Could not acquire DHCP table lock for report processing: {}", e)
                });

                timed(&mut cycle, "tcp", || match self.tcp.lock() {
                    Ok(tcp) => {
                        tcp.calculate_metrics();
                        tcp.process_report();
                    },
                    Err(e) => error!("Could not acquire TCP table lock for report processing: {}", e)
                });

                timed(&mut cycle, "udp", || match self.udp.lock() {
                    Ok(udp) => {
                        udp.calculate_metrics();
                        udp.process_report();
                    },
                    Err(e) => error!("Could not acquire UDP table lock for report processing: {}", e)
                });

                timed(&mut cycle, "dns", || match self.dns.lock() {
                    Ok(dns) => {
                        dns.calculate_metrics();
                        dns.process_report();
                    },
                    Err(e) => error!("Could not acquire DNS table lock for report processing: {}", e)
                });

                timed(&mut cycle, "nameres", || match self.nameres.lock() {
                    Ok(nameres) => {
                        nameres.calculate_metrics();
                        nameres.process_report();
                    },
                    Err(e) => error!("Could not acquire name resolution table lock for report processing: {}", e)
                });

                timed(&mut cycle, "mdns", || match self.mdns_services.lock() {
                    Ok(mdns_services) => {
                        mdns_services.calculate_metrics();
                        mdns_services.process_report();
                    },
                    Err(e) => error!("Could not acquire mDNS services table lock for report processing: {}", e)
                });

                timed(&mut cycle, "snmp", || match self.snmp.lock() {
                    Ok(snmp) => {
                        snmp.calculate_metrics();
                        snmp.process_report();
                    },
                    Err(e) => error!("Could not acquire SNMP table lock for report processing: {}", e)
                });

                timed(&mut cycle, "ssh", || match self.ssh.lock() {
                    Ok(ssh) => {
                        ssh.calculate_metrics();
                        ssh.process_report();
                    },
                    Err(e) => error!("Could not acquire SSH table lock for report processing: {}", e)
                });

                timed(&mut cycle, "vnc", || match self.vnc.lock() {
                    Ok(vnc) => {
                        vnc.calculate_metrics();
                        vnc.process_report();
                    },
                    Err(e) => error!("Could not acquire VNC table lock for report processing: {}", e)
                });

                timed(&mut cycle, "rdp", || match self.rdp.lock() {
                    Ok(rdp) => {
                        rdp.calculate_metrics();
                        rdp.process_report();
                    },
                    Err(e) => error!("Could not acquire RDP table lock for report processing: {}", e)
                });

                timed(&mut cycle, "remote_access", || match self.remote_access.lock() {
                    Ok(remote_access) => {
                        remote_access.calculate_metrics();
                        remote_access.process_report();
                    },
                    Err(e) => error!("Could not acquire remote access table lock for report processing: {}", e)
                });

                timed(&mut cycle, "tls", || match self.tls.lock() {
                    Ok(tls) => {
                        tls.calculate_metrics();
                        tls.process_report();
                    },
                    Err(e) => error!("Could not acquire TLS table lock for report processing: {}", e)
                });

                timed(&mut cycle, "socks", || match self.socks.lock() {
                    Ok(socks) => {
                        socks.calculate_metrics();
                        socks.process_report();
                    },
                    Err(e) => error!("Could not acquire SOCKS table lock for report processing: {}", e)
                });

                timed(&mut cycle, "ntp", || match self.ntp.lock() {
                    Ok(ntp) => {
                        ntp.calculate_metrics();
                        ntp.process_report();
                    },
                    Err(e) => error!("Could not acquire NTP table lock for report processing: {}", e)
                });

                timed(&mut cycle, "rtsp", || match self.rtsp.lock() {
                    Ok(rtsp) => {
                        rtsp.calculate_metrics();
                        rtsp.process_report();
                    },
                    Err(e) => error!("Could not acquire RTSP table lock for report processing: {}", e)
                });

                timed(&mut cycle, "stun", || match self.stun.lock() {
                    Ok(stun) => {
                        stun.calculate_metrics();
                        stun.process_report();
                    },
                    Err(e) => error!("Could not acquire STUN table lock for report processing: {}", e)
                });

                timed(&mut cycle, "webrtc", || match self.webrtc.lock() {
                    Ok(webrtc) => {
                        webrtc.process_report();
                        webrtc.calculate_metrics();
                    },
                    Err(e) => error!("Could not acquire WebRTC table lock for report processing: {}", e)
                });

                timed(&mut cycle, "vpn", || match self.vpn.lock() {
                    Ok(vpn) => {
                        vpn.calculate_metrics();
                        vpn.process_report();
                    },
                    Err(e) => error!("Could not acquire VPN table lock for report processing: {}", e)
                });

                timed(&mut cycle, "ipv6_transition", || match self.ipv6_transition.lock() {
                    Ok(ipv6_transition) => {
                        ipv6_transition.calculate_metrics();
                        ipv6_transition.process_report();
                    },
                    Err(e) => error!("Could not acquire IPv6 transition tunnels table lock for report processing: {}", e)
                });
            }

            timed(&mut cycle, "uav", || match self.uav.lock() {
                Ok(uavs) => {
                    /*
                     * UAVs subsystem doesn't have own captures but uses 802.11. We have to
                     * determine activity in this way instead of checking if any captures exist.
                     */
                    if uavs.is_active() {
                        uavs.calculate_metrics();
                        uavs.process_report();
                    }
                },
                Err(e) => error!("Could not acquire UAV table lock for report processing: {}", e)
            });

            self.events.push(TelemetryEvent::Cycle {
                total_ms: cycle_started.elapsed().as_millis() as u64,
                tables: cycle,
            });
        }
    }

}

/// Runs one table's report step and records how long it took, for the telemetry feed.
fn timed(cycle: &mut Vec<(String, u64)>, name: &str, step: impl FnOnce()) {
    let started = Instant::now();
    step();
    cycle.push((name.to_string(), started.elapsed().as_millis() as u64));
}
