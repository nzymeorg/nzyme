use std::collections::HashMap;
use std::env;
use std::fs::read_to_string;
use std::net::SocketAddr;
use std::str::FromStr;
use anyhow::{Result, bail, Error};
use cidr::{Ipv4Cidr, Ipv6Cidr};
use regex::Regex;
use reqwest::Url;
use serde::{Deserialize, Serialize};
use crate::wired::encapsulated;
use crate::wired::encapsulated::Encapsulation;
use crate::wireless::bluetooth::adapter::AdapterSelector;

#[derive(Debug, Clone, Deserialize)]
pub struct Configuration {
    pub general: General,
    pub wifi_interfaces: Option<HashMap<String, WifiInterface>>,
    pub ethernet_interfaces: Option<HashMap<String, EthernetInterface>>,
    pub rawip_interfaces: Option<HashMap<String, RawIpInterface>>,
    pub bluetooth_interfaces: Option<HashMap<String, BluetoothInterface>>,
    pub wifi_engagement_interfaces: Option<HashMap<String, WiFiEngagementInterfaceConfiguration>>,
    pub portal_integrity_checks: Option<HashMap<String, PortalIntegrityConfiguration>>,
    pub performance: Performance,
    pub protocols: Protocols,
    pub misc: Misc,
    pub journal: Journal,
    pub telemetry: Option<Telemetry>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Journal {
    pub directory: String,
    pub max_size_bytes: u64
}

pub const JOURNAL_MIN_SIZE_BYTES: u64 = 64 * 1024 * 1024;

/*
 * Local real-time telemetry feed consumed by `nzyme-util tap top`. The feed is unauthenticated
 * and includes log lines, so it is restricted to loopback addresses. Use SSH port forwarding to
 * watch a remote tap.
 */
#[derive(Debug, Clone, Deserialize)]
pub struct Telemetry {
    pub enabled: bool,
    pub listen: Option<String>,
    pub tick_ms: Option<u64>
}

pub const TELEMETRY_DEFAULT_LISTEN: &str = "127.0.0.1:22910";
pub const TELEMETRY_DEFAULT_TICK_MS: u64 = 100;
pub const TELEMETRY_MIN_TICK_MS: u64 = 20;
pub const TELEMETRY_MAX_TICK_MS: u64 = 5000;

pub const CAPTURE_BUFFER_SIZE_MIN: i32 = 2 * 1024 * 1024;

#[derive(Debug, Clone, Deserialize)]
pub struct General {
    pub leader_secret: String,
    pub leader_uri: String,
    pub accept_insecure_certs: bool,
    pub limina: Option<bool>
}

#[derive(Debug, Clone, Deserialize)]
pub struct EthernetInterface {
    pub active: bool,
    pub networks: Option<Vec<EthernetInterfaceNetwork>>,

    /*
     * With a listen address, this is not an interface of the host: the tap receives mirrored frames that a
     * router, switch or cloud network sends to that address in TZSP or VXLAN, and the name of the section is
     * only a label.
     */
    pub tzsp_listen: Option<SocketAddr>,
    pub tzsp_senders: Option<Vec<String>>,
    pub vxlan_listen: Option<SocketAddr>,
    pub vxlan_senders: Option<Vec<String>>
}

impl EthernetInterface {
    pub fn encapsulated(&self) -> Option<(Encapsulation, SocketAddr, &[String])> {
        if let Some(listen) = self.tzsp_listen {
            Some((Encapsulation::Tzsp, listen, self.tzsp_senders.as_deref().unwrap_or_default()))
        } else {
            self.vxlan_listen
                .map(|listen| (Encapsulation::Vxlan, listen, self.vxlan_senders.as_deref().unwrap_or_default()))
        }
    }
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawIpInterface {
    pub active: bool,
}

#[derive(Debug, Clone, Deserialize)]
pub struct EthernetInterfaceNetwork {
    pub cidr: String,
    pub dns_servers: Vec<SocketAddr>,
    pub injection_interface: Option<String>,

    /*
     * The IP address and MAC address will be automatically determined if not set. In almost
     * all cases, it should not have to be set manually. That's why it's not in the example
     * config and in such a flat format. The user should usually not have to worry about it
     * and this is purely a fallback for edge cases where it needs to be set manually.
     */
    pub injection_interface_ip_address: Option<String>,
    pub injection_interface_mac_address: Option<String>
}

#[derive(Debug, Clone, Deserialize)]
pub struct WifiInterface {
    pub active: bool,
    #[serde(default)]
    pub channel_width_hopping_mode: ChannelWidthHoppingMode,
    pub disable_hopper: Option<bool>,
    pub channels_2g: Option<Vec<u16>>,
    pub channels_5g: Option<Vec<u16>>,
    pub channels_6g: Option<Vec<u16>>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct WiFiEngagementInterfaceConfiguration {
    pub active: bool,
    pub engage: Vec<EngagementTarget>,
    pub supported_channels_2g: Vec<u16>,
    pub supported_channels_5g: Vec<u16>,
    pub supported_channels_6g: Vec<u16>
}

#[derive(Debug, Clone, Eq, PartialEq, Deserialize)]
pub enum EngagementTarget {
    UAV
}

#[allow(non_camel_case_types)]
#[derive(Debug, Clone, Default, Deserialize, Eq, PartialEq)]
pub enum ChannelWidthHoppingMode {
    full,
    #[default]
    limited
}

#[derive(Debug, Clone, Deserialize)]
pub struct BluetoothInterface {
    pub active: bool,
    pub bt_classic_enabled: bool,
    pub bt_le_enabled: bool,
    pub discovery_period_seconds: i32,
    pub dbus_method_call_timeout_seconds: i32
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct PortalIntegrityConfiguration {
    pub active: bool,
    pub interface: String,
    pub mac: String,
    pub interval_minutes: u64,
    pub control_urls: Vec<String>,
    pub max_redirects: u32,
    pub ipv6: bool,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Performance {
    pub ethernet_brokers: i32,
    pub wifi_brokers: i32,
    pub wifi_broker_buffer_capacity: usize,
    pub ethernet_broker_buffer_capacity: usize,
    pub capture_buffer_size: i32,
    pub bluetooth_devices_pipeline_size: Option<i32>,
    pub shared_protocol_processors: Option<i32>
}

#[derive(Debug, Clone, Deserialize)]
pub struct Misc {
    pub context_mac_ip_retention_hours: i32,
    pub context_mac_hostname_retention_hours: i32,
    pub panic_log_file_path: Option<String>,
    pub cgnat_is_internal: Option<bool>,
    pub internal_networks: Vec<String>,
    pub accept_offloaded_checksums: bool
}

#[derive(Debug, Clone, Deserialize)]
pub struct Protocols {
    pub wifi: ProtocolsWiFi,
    pub tcp: ProtocolsTcp,
    pub udp: ProtocolsUdp,
    pub dns: ProtocolsDns,
    pub arp: ProtocolsArp,
    pub icmp: ProtocolsIcmp,
    pub ndp: ProtocolsNdp,
    pub remote_access: ProtocolsRemoteAccess,
    pub tls: ProtocolsTls,
    pub socks: ProtocolsSocks,
    pub dhcpv4: ProtocolsDhcpv4,
    pub dhcpv6: ProtocolsDhcpv6,
    pub ntp: ProtocolsNtp,
    pub rtsp: ProtocolsRtsp,
    pub stun: ProtocolsStun,
    pub webrtc: ProtocolsWebRtc,
    pub vpn: ProtocolsVpn,
    pub ipv6_transition: ProtocolsIpv6Transition,
    pub uav_remote_id: ProtocolsUavRemoteId,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsWiFi {
    pub pipeline_size: i32,
    pub processors: Option<i32>
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsTcp {
    pub pipeline_size: i32,
    pub processors: Option<i32>,
    pub reassembly_buffer_size: i32,
    pub session_timeout_seconds: i32,
    pub handshake_timeout_seconds: Option<i32>
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsUdp {
    pub pipeline_size: i32,
    pub processors: Option<i32>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsDns {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsArp {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsIcmp {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsNdp {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsRemoteAccess {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsTls {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsSocks {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsDhcpv4 {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsDhcpv6 {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsNtp {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsRtsp {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsStun {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsWebRtc {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsVpn {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsIpv6Transition {
    pub pipeline_size: i32
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProtocolsUavRemoteId {
    pub pipeline_size: i32
}

pub fn load(path: String) -> Result<Configuration, Error> {
    let config_str = match read_to_string(path) {
        Ok(c) => c,
        Err(e) => bail!("Could not read configuration file. {}", e),
    };

    let substituted_config_str = match substitute_environment_variables(&config_str) {
        Ok(scs) => scs,
        Err(e) => bail!("Could not substitute environment variables in configuration file: {}", e)
    };

    // The parser names a missing section with the first line of the file, which has helped nobody yet.
    if toml::from_str::<toml::Table>(&substituted_config_str).is_ok_and(|table| !table.contains_key("journal")) {
        bail!("Configuration section `[journal]` is missing. It is required and holds `directory` and \
            `max_size_bytes`. Copy it from the example configuration file. See https://go.nzyme.org/taps-journal-config");
    }

    let has_remote_access_section = toml::from_str::<toml::Table>(&substituted_config_str).ok()
        .map(|table| table.get("protocols")
            .and_then(|protocols| protocols.as_table())
            .is_some_and(|protocols| protocols.contains_key("remote_access")));
    if has_remote_access_section == Some(false) {
        bail!("Configuration section `[protocols.remote_access]` is missing. It is required, holds `pipeline_size` \
            and replaces `[protocols.ssh]`. Copy it from the example configuration file. \
            See https://go.nzyme.org/ethernet-remote-access-config");
    }

    let doc: Configuration = match toml::from_str(&substituted_config_str) {
        Ok(d) => d,
        Err(e) => bail!("Could not parse configuration. {}", e),
    };

    // TODO: The validations here suck and are repetitive. Refactor this.

    if doc.general.leader_secret.len() < 64 {
        bail!("Configuration variable `leader_secret` must be at least 64 characters long.");
    }

    if doc.misc.context_mac_ip_retention_hours < 0 {
        bail!("Configuration variable `context_mac_ip_retention_hours` must be set to a value \
            greater or equal to 0.");
    }

    if doc.misc.context_mac_hostname_retention_hours < 0 {
        bail!("Configuration variable `context_mac_hostname_retention_hours` must be set to a \
            value greater or equal to 0.");
    }

    if doc.performance.ethernet_brokers <= 0 {
        bail!("Configuration variable `ethernet_brokers` must be set to a value greater than 0.");
    }

    if doc.performance.wifi_brokers <= 0 {
        bail!("Configuration variable `wifi_brokers` must be set to a value greater than 0.");
    }

    if doc.performance.wifi_broker_buffer_capacity == 0 {
        bail!("Configuration variable `wifi_broker_buffer_capacity` must be set to a value \
            greater than 0.");
    }

    if doc.performance.ethernet_broker_buffer_capacity == 0 {
        bail!("Configuration variable `ethernet_broker_buffer_capacity` must be set to a value \
            greater than 0.");
    }

    if doc.performance.capture_buffer_size < CAPTURE_BUFFER_SIZE_MIN {
        bail!("Configuration variable `capture_buffer_size` must be set to a value of at least {}.",
            CAPTURE_BUFFER_SIZE_MIN);
    }

    if let Some(size) = doc.performance.bluetooth_devices_pipeline_size {
        if size <= 0 {
            bail!("Configuration variable `bluetooth_devices_pipeline_size` must be set to a \
                value greater than 0.");
        }
    }

    if !std::path::Path::new(&doc.journal.directory).is_absolute() {
        bail!("Configuration variable `journal.directory` must be an absolute path.");
    }

    if doc.journal.max_size_bytes < JOURNAL_MIN_SIZE_BYTES {
        bail!("Configuration variable `journal.max_size_bytes` must be set to a value of at least {}.",
            JOURNAL_MIN_SIZE_BYTES);
    }

    // Telemetry.
    if let Some(telemetry) = &doc.telemetry {
        let listen = telemetry.listen.as_deref().unwrap_or(TELEMETRY_DEFAULT_LISTEN);
        match SocketAddr::from_str(listen) {
            Ok(address) => {
                if !address.ip().is_loopback() {
                    bail!("Configuration variable `telemetry.listen` must be a loopback address \
                        like [{}]. The telemetry feed is unauthenticated. Use SSH port forwarding \
                        to reach it remotely.", TELEMETRY_DEFAULT_LISTEN);
                }
            },
            Err(e) => bail!("Configuration variable `telemetry.listen` [{}] is not a valid \
                socket address: {}", listen, e)
        }

        if let Some(tick_ms) = telemetry.tick_ms {
            if !(TELEMETRY_MIN_TICK_MS..=TELEMETRY_MAX_TICK_MS).contains(&tick_ms) {
                bail!("Configuration variable `telemetry.tick_ms` must be between {} and {}.",
                    TELEMETRY_MIN_TICK_MS, TELEMETRY_MAX_TICK_MS);
            }
        }
    }

    for network in &doc.misc.internal_networks {
        if !is_valid_cidr(network) {
            bail!("Internal network [{}] is not a valid CIDR.", network);
        }
    }

    // Ethernet captures.

    // Ensure CIDRs are valid.
    if let Some(ethernet_interfaces) = doc.clone().ethernet_interfaces {
        for (interface_name, interface) in ethernet_interfaces {
            if let Some(networks) = &interface.networks {
                for network in networks {
                    if !is_valid_cidr(&network.cidr) {
                        bail!("CIDR [{}] of ethernet interface [{}] is invalid.",
                            network.cidr, interface_name);
                    }
                }
            }

            if interface.tzsp_listen.is_some() && interface.vxlan_listen.is_some() {
                bail!("Ethernet interface [{}] has both `tzsp_listen` and `vxlan_listen`. Use a section for each.",
                    interface_name);
            }

            if interface.tzsp_senders.is_some() && interface.tzsp_listen.is_none() {
                bail!("Ethernet interface [{}] has `tzsp_senders` but no `tzsp_listen`.", interface_name);
            }

            if interface.vxlan_senders.is_some() && interface.vxlan_listen.is_none() {
                bail!("Ethernet interface [{}] has `vxlan_senders` but no `vxlan_listen`.", interface_name);
            }

            if let Some((encapsulation, listen, senders)) = interface.encapsulated() {
                if !encapsulated::is_valid_name(&interface_name) {
                    bail!("Ethernet interface [{}] listens for {} and is not an interface of this host. Give it a \
                        name of up to 32 letters, digits, hyphens or underscores.", interface_name, encapsulation);
                }

                if listen.port() == 0 {
                    bail!("Ethernet interface [{}] needs a port to listen on.", interface_name);
                }

                if senders.is_empty() {
                    bail!("Ethernet interface [{}] listens for {} and needs the addresses or networks that may \
                        send to it in `{}_senders`.",
                        interface_name, encapsulation, encapsulation.to_string().to_lowercase());
                }

                if let Err(e) = encapsulated::parse_senders(senders) {
                    bail!("Sender of Ethernet interface [{}] is invalid: {}", interface_name, e);
                }
            }
        }
    }

    if let Some(ethernet_interfaces) = &doc.ethernet_interfaces {
        let remote_mirrors: Vec<(&String, &EthernetInterface)> = ethernet_interfaces.iter()
            .filter(|(_, interface)| interface.encapsulated().is_some())
            .collect();

        // The node tells the captures of a tap apart by their name, whatever kind they are, and ignores case.
        let mut names: Vec<&String> = ethernet_interfaces.keys().collect();
        names.extend(doc.rawip_interfaces.iter().flat_map(|interfaces| interfaces.keys()));
        names.extend(doc.wifi_interfaces.iter().flat_map(|interfaces| interfaces.keys()));
        names.extend(doc.wifi_engagement_interfaces.iter().flat_map(|interfaces| interfaces.keys()));
        names.extend(doc.bluetooth_interfaces.iter().flat_map(|interfaces| interfaces.keys()));

        for (name, _) in &remote_mirrors {
            if names.iter().filter(|other| other.eq_ignore_ascii_case(name)).count() > 1 {
                bail!("Ethernet interface [{}] has the name of another interface in this configuration.", name);
            }
        }

        for (name, interface) in ethernet_interfaces {
            for network in interface.networks.iter().flatten() {
                if let Some(injection_interface) = &network.injection_interface {
                    if remote_mirrors.iter().any(|(mirror, _)| *mirror == injection_interface) {
                        bail!("Injection interface [{}] of Ethernet interface [{}] is a remote mirror. It has to \
                            be an interface of this host.", injection_interface, name);
                    }
                }
            }
        }

        let active: Vec<(&String, SocketAddr)> = remote_mirrors.iter()
            .filter(|(_, interface)| interface.active)
            .filter_map(|(name, interface)| interface.encapsulated().map(|(_, listen, _)| (*name, listen)))
            .collect();

        for (i, (name, listen)) in active.iter().enumerate() {
            for (other_name, other_listen) in &active[i+1..] {
                if encapsulated::listeners_overlap(*listen, *other_listen) {
                    bail!("Ethernet interfaces [{}] and [{}] cannot both listen on [{}] and [{}].",
                        name, other_name, listen, other_listen);
                }
            }
        }
    }

    // Engagement interfaces.
    // WiFi.
    if doc.wifi_interfaces.is_none() && doc.wifi_engagement_interfaces.is_some() {
        bail!("You must have at least one WiFi monitoring interface before configuring a WiFi \
            engagement interface.");
    }

    if let Some(engagement_interfaces) = doc.wifi_engagement_interfaces.clone() {
        for engagement_interface_name in engagement_interfaces.keys() {
            if doc.wifi_interfaces.clone().unwrap().contains_key(engagement_interface_name) {
                bail!("Engagement interface [{}] already configured as monitoring interface.",
                    engagement_interface_name);
            }
        }
    }

    // Protocols.

    // WiFi.
    if doc.protocols.wifi.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.wifi.pipeline_size` must be set to a value \
            greater than 0.");
    }
    if doc.protocols.wifi.processors.is_some() && doc.protocols.wifi.processors.unwrap() <= 0 {
        bail!("Configuration variable `protocols.wifi.processors` must be set to a value greater \
            than 0.");
    }

    // TCP.
    if doc.protocols.tcp.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.tcp.pipeline_size` must be set to a value \
            greater than 0.");
    }
    if doc.protocols.tcp.session_timeout_seconds <= 0 {
        bail!("Configuration variable `protocols.tcp.session_timeout_seconds` must be set to a \
            value greater than 0.");
    }
    if doc.protocols.tcp.reassembly_buffer_size <= 0 {
        bail!("Configuration variable `protocols.tcp.reassembly_buffer_size` must be set to a \
            value greater than 0.");
    }
    if let Some(handshake_timeout) = doc.protocols.tcp.handshake_timeout_seconds {
        if handshake_timeout <= 0 {
            bail!("Configuration variable `protocols.tcp.handshake_timeout_seconds` must be set \
                to a value greater than 0.");
        }
        if handshake_timeout > doc.protocols.tcp.session_timeout_seconds {
            bail!("Configuration variable `protocols.tcp.handshake_timeout_seconds` must not be \
                greater than `protocols.tcp.session_timeout_seconds`.");
        }
    }
    if doc.protocols.tcp.processors.is_some() && doc.protocols.tcp.processors.unwrap() <= 0 {
        bail!("Configuration variable `protocols.tcp.processors` must be set to a value greater \
            than 0.");
    }

    // UDP.
    if doc.protocols.udp.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.udp.pipeline_size` must be set to a value \
            greater than 0.");
    }
    if doc.protocols.udp.processors.is_some() && doc.protocols.udp.processors.unwrap() <= 0 {
        bail!("Configuration variable `protocols.tcp.processors` must be set to a value greater \
            than 0.");
    }

    // DNS.
    if doc.protocols.dns.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.dns.pipeline_size` must be set to a value \
            greater than 0.");
    }

    // ICMP.
    if doc.protocols.icmp.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.icmp.pipeline_size` must be set to a value \
            greater than 0.");
    }

    if doc.protocols.ndp.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.ndp.pipeline_size` must be set to a value \
            greater than 0.");
    }

    // ARP.
    if doc.protocols.arp.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.arp.pipeline_size` must be set to a value \
            greater than 0.");
    }

    // SSH, VNC, RDP, Telnet, rlogin, WinRM and IPMI.
    if doc.protocols.remote_access.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.remote_access.pipeline_size` must be set to a value \
            greater than 0.");
    }

    // TLS.
    if doc.protocols.tls.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.tls.pipeline_size` must be set to a value \
            greater than 0.");
    }

    // SOCKS.
    if doc.protocols.socks.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.socks.pipeline_size` must be set to a value \
            greater than 0.");
    }

    // DHCPv4.
    if doc.protocols.dhcpv4.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.dhcpv4.pipeline_size` must be set to a value \
            greater than 0.");
    }

    if doc.protocols.dhcpv6.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.dhcpv6.pipeline_size` must be set to a value \
            greater than 0.");
    }
    
    // NTP.
    if doc.protocols.ntp.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.ntp.pipeline_size` must be set to a value \
            greater than 0.");
    }

    // RTSP.
    if doc.protocols.rtsp.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.rtsp.pipeline_size` must be set to a value \
            greater than 0.");
    }

    // WebRTC.
    if doc.protocols.webrtc.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.webrtc.pipeline_size` must be set to a value \
            greater than 0.");
    }

    // VPN.
    if doc.protocols.vpn.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.vpn.pipeline_size` must be set to a value \
            greater than 0.");
    }

    if doc.protocols.ipv6_transition.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.ipv6_transition.pipeline_size` must be set to a value \
            greater than 0.");
    }

    // UAV Remote ID.
    if doc.protocols.uav_remote_id.pipeline_size <= 0 {
        bail!("Configuration variable `protocols.uav_remote_id.pipeline_size` must be set to a \
            value greater than 0.");
    }

    // Validate WiFi interfaces configuration
    if let Some(wifi_interfaces) = &doc.wifi_interfaces {
        let mut assigned_channels_2g: Vec<u16> = Vec::new();
        let mut assigned_channels_5g: Vec<u16> = Vec::new();
        let mut assigned_channels_6g: Vec<u16> = Vec::new();
        for interface in wifi_interfaces.values() {
            if !interface.active {
                continue;
            }

            // Make sure every channel is only assigned once.
            if let Some(channels) = &interface.channels_2g {
                for channel in channels {
                    if assigned_channels_2g.contains(&channel) {
                        bail!("WiFi channel <{}> on 2G band already assigned to another interface. \
                        Channels can only be assigned once.", channel);
                    } else {
                        assigned_channels_2g.push(*channel);
                    }
                }
            }

            if let Some(channels) = &interface.channels_5g {
                for channel in channels {
                    if assigned_channels_5g.contains(&channel) {
                        bail!("WiFi channel <{}> on 5G band already assigned to another interface. \
                        Channels can only be assigned once.", channel);
                    } else {
                        assigned_channels_5g.push(*channel);
                    }
                }
            }

            if let Some(channels) = &interface.channels_6g {
                for channel in channels {
                    if assigned_channels_6g.contains(channel) {
                        bail!("WiFi channel <{}> on 6G band already assigned to another interface. \
                        Channels can only be assigned once.", channel);
                    } else {
                        assigned_channels_6g.push(*channel);
                    }
                }
            }
        }
    }

    // Validate Bluetooth interfaces configuration.
    if let Some(bluetooth_interfaces) = &doc.bluetooth_interfaces {
        let mut selectors = Vec::new();
        for (interface_name, interface) in bluetooth_interfaces {
            let selector = AdapterSelector::from_interface_name(interface_name)?;
            if selectors.contains(&selector) {
                bail!("Bluetooth interface [{}] is configured more than once.", interface_name);
            }
            selectors.push(selector);

            if interface.discovery_period_seconds <= 0 {
                bail!("Configuration variable `bluetooth_interfaces.*.discovery_period_seconds` \
                    must be set to a value greater than 0.");
            }

            if interface.dbus_method_call_timeout_seconds <= 0 {
                bail!("Configuration variable \
                    `bluetooth_interfaces.*.dbus_method_call_timeout_seconds` must be set to a \
                        value greater than 0.");
            }

            if !interface.bt_classic_enabled && !interface.bt_le_enabled {
                bail!("Bluetooth interface cannot have both bluetooth classic and LE disabled.")
            }
        }
    }

    if let Some(portal_checks) = &doc.portal_integrity_checks {
        for check in portal_checks.values() {
            if check.interface.trim().is_empty() {
                bail!("portal_integrity.interface must not be empty");
            }
            if check.mac.trim().is_empty() {
                bail!("portal_integrity.mac must not be empty");
            }
            if check.control_urls.is_empty() {
                bail!("portal_integrity.control_urls must contain at least one URL");
            }
            if check.interval_minutes == 0 {
                bail!("portal_integrity.interval_minutes must be >= 1");
            }

        }
    }

    // Test if URL can be parsed.
    match Url::parse(&doc.general.leader_uri) {
        Ok(..) => {},
        Err(e) => {
            bail!("Could not parse configuration variable `leader_uri` into URL. {}", e);
        }
    };

    Ok(doc)
}

fn substitute_environment_variables(config_str: &String) -> Result<String, Error> {
    // Extract all environment variables to substitute.
    let regex = Regex::new(r"\$\{(.+)\}");
    let mut requested_env_names: Vec<String> = Vec::new();
    for (_, [id]) in regex.unwrap().captures_iter(config_str).map(|c| c. extract()) {
        requested_env_names.push(id.to_string());
    }

    let mut substituted_string: String = config_str.clone();
    for requested in requested_env_names {
        // Check if requested environment variable exists.
        let env_value = match env::var(requested.clone()) {
            Ok(v) => v,
            Err(e) => bail!("Cannot substitute environment variable [{}]: {}", requested, e)
        };

        // Avoid endless recursion if someone passes a ENV variable replacement string as replacement.
        if env_value.contains('$') {
            bail!("Invalid character [$] in value of environment variable [{}]",  requested);
        }

        let mut search_var = "${".to_string();
        search_var.push_str(&requested);
        search_var.push('}');

        substituted_string = substituted_string.replace(search_var.as_str(), &env_value);
    }

    Ok(substituted_string.clone())
}


fn is_valid_cidr(cidr_str: &str) -> bool {
    if !cidr_str.contains('/') {
        return false;
    }

    // Try parsing as IPv4 CIDR
    if Ipv4Cidr::from_str(cidr_str).is_ok() {
        return true;
    }

    // Try parsing as IPv6 CIDR
    if Ipv6Cidr::from_str(cidr_str).is_ok() {
        return true;
    }

    // If neither succeeded, it's not a valid CIDR
    false
}