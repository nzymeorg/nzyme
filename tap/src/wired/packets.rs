use std::collections::{BTreeMap, HashMap, HashSet};
use std::mem;
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr};
use std::sync::Mutex;
use chrono::{DateTime, Utc, TimeZone};
use strum_macros::Display;
use crate::protocols::detection::l7_tagger::L7Tag;
use crate::protocols::parsers::l4_key::L4Key;
use crate::protocols::parsers::ntp_parser::NtpReferenceId;
use crate::state::tables::tcp_table::TcpSession;
use crate::state::tables::udp_table::UdpConversation;
use crate::wired::traffic_direction::TrafficDirection;

use crate::wired::types::{HardwareType, EtherType, ArpOpCode, DNSType, DNSClass, DNSDataType, Dhcpv4MessageType, Dhcpv4OpCode, Dhcp4TransactionType, NameResolutionProtocol};

#[derive(Debug)]
pub struct EthernetData {
    pub data: Vec<u8>,
    pub timestamp: DateTime<Utc>
}

#[derive(Debug)]
pub struct EthernetPacket {
    pub source_mac: String,
    pub destination_mac: String,
    pub data: Vec<u8>,
    pub packet_type: EtherType,
    pub size: u32,
    pub timestamp: DateTime<Utc>
}

#[derive(Debug)]
pub struct ArpPacket {
    pub ethernet_source_mac: String,
    pub ethernet_destination_mac: String,
    pub hardware_type: HardwareType,
    pub protocol_type: EtherType,
    pub operation: ArpOpCode,
    pub arp_sender_mac: String,
    pub arp_sender_address: IpAddr,
    pub arp_target_mac: String,
    pub arp_target_address: IpAddr,
    pub size: u32,
    pub timestamp: DateTime<Utc>
}

#[derive(Debug, Clone)]
pub struct IcmpQuotedHeader {
    pub protocol: Option<u8>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub ttl: Option<u8>,
    pub source_port: Option<u16>,
    pub destination_port: Option<u16>
}

#[derive(Debug)]
pub struct IcmpPacket {
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    // 4 for ICMP, 6 for ICMPv6. The type numbers of the two overlap.
    pub ip_version: u8,
    pub ip_ttl: u8,
    pub ip_tos: u8,
    pub ip_df: Option<bool>,
    pub icmp_type: u8,
    pub icmp_code: u8,
    // Echo, timestamp, information and address mask messages carry these. Errors do not.
    pub identifier: Option<u16>,
    pub sequence: Option<u16>,
    pub redirect_gateway: Option<IpAddr>,
    pub quoted: Option<IcmpQuotedHeader>,
    // Bytes after the 8 byte ICMP header.
    pub payload_size: u32,
    pub size: u32,
    pub timestamp: DateTime<Utc>
}

impl IcmpPacket {
    pub fn is_error(&self) -> bool {
        if self.ip_version == 6 {
            matches!(self.icmp_type, 1 | 2 | 3 | 4 | 137)
        } else {
            matches!(self.icmp_type, 3 | 4 | 5 | 11 | 12)
        }
    }
}

#[derive(Debug, Display, Clone, Copy, Eq, PartialEq, Hash)]
pub enum NdpMessageType {
    #[strum(serialize = "ROUTER_SOLICITATION")]
    RouterSolicitation,
    #[strum(serialize = "ROUTER_ADVERTISEMENT")]
    RouterAdvertisement,
    #[strum(serialize = "NEIGHBOR_SOLICITATION")]
    NeighborSolicitation,
    #[strum(serialize = "NEIGHBOR_ADVERTISEMENT")]
    NeighborAdvertisement
}

#[derive(Debug, Clone, Eq, PartialEq, Hash)]
pub struct NdpPrefix {
    pub prefix: IpAddr,
    pub prefix_length: u8,
    pub on_link: bool,
    pub autonomous: bool,
    pub valid_lifetime: u32,
    pub preferred_lifetime: u32
}

#[derive(Debug, Clone, Eq, PartialEq, Hash)]
pub struct NdpRoute {
    pub prefix: IpAddr,
    pub prefix_length: u8,
    pub preference: String,
    pub lifetime: u32
}

#[derive(Debug, Clone, Eq, PartialEq, Hash)]
pub struct NdpRouterAdvertisement {
    pub current_hop_limit: u8,
    pub managed: bool,
    pub other_configuration: bool,
    pub preference: String,
    pub router_lifetime: u16,
    pub reachable_time: u32,
    pub retransmit_timer: u32,
    pub mtu: Option<u32>,
    pub prefixes: Vec<NdpPrefix>,
    pub routes: Vec<NdpRoute>,
    pub dns_servers: Vec<IpAddr>,
    pub dns_servers_lifetime: Option<u32>,
    pub dns_search_list: Vec<String>
}

#[derive(Debug, Clone)]
pub struct NdpPacket {
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub hop_limit: u8,
    pub message_type: NdpMessageType,
    pub target_address: Option<IpAddr>,
    pub source_link_layer_address: Option<String>,
    pub target_link_layer_address: Option<String>,
    pub router: Option<bool>,
    pub solicited: Option<bool>,
    pub overrides: Option<bool>,
    pub router_advertisement: Option<NdpRouterAdvertisement>,
    pub size: u32,
    pub timestamp: DateTime<Utc>
}

// The addresses do not tell the version: IPv4-mapped IPv6 ones are recorded as IPv4.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum FragmentIdentification {
    Ipv4(u16),
    Ipv6(u32)
}

#[derive(Debug)]
pub struct IpPacket {
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub header_length: usize,
    pub total_length: usize,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub ttl: u8,
    pub ip_tos: u8,
    pub df: Option<bool>,
    pub more_fragments: bool,
    pub fragment_offset: u16,
    pub identification: Option<u16>,
    pub fragment_identification: Option<FragmentIdentification>,
    pub source_routed: bool,
    pub protocol: u8,
    pub payload: Vec<u8>,
    pub size: u32,
    pub timestamp: DateTime<Utc>
}

impl IpPacket {
    // Past reassembly, only the start of a packet that did not complete still has the marks of a fragment.
    pub fn is_incomplete(&self) -> bool {
        self.more_fragments
    }
}

#[derive(Debug)]
pub struct TcpSegment {
    pub sequence_number: u32,
    pub ack_number: u32,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub source_port: u16,
    pub destination_port: u16,
    pub session_key: L4Key,
    pub flags: TcpFlags,
    pub payload: Vec<u8>,
    pub ip_ttl: u8,
    pub ip_tos: u8,
    pub ip_df: Option<bool>,
    pub ip_id: Option<u16>,
    pub window_size: u16,
    pub maximum_segment_size: Option<u16>,
    pub window_scale_multiplier: Option<u8>,
    pub options: Vec<u8>,
    pub options_truncated: bool,
    pub timestamp_value: Option<u32>,
    pub timestamp_echo: Option<u32>,
    pub incomplete: bool,
    pub size: u32,
    pub timestamp: DateTime<Utc>
}

impl TcpSegment {
    pub fn determine_direction(&self, session: &TcpSession) -> TrafficDirection {
        if self.source_address == session.source_address
            && self.source_port == session.source_port {
            TrafficDirection::ClientToServer
        } else {
            TrafficDirection::ServerToClient
        }
    }

    pub fn get_directional_byte_counts(&self, session: &TcpSession) -> (u64, u64) {
        match self.determine_direction(session) {
            TrafficDirection::ClientToServer => (self.size as u64, 0),
            TrafficDirection::ServerToClient => (0, self.size as u64),
        }
    }
}

#[derive(Debug)]
pub struct TcpFlags {
    pub ack: bool,
    pub reset: bool,
    pub syn: bool,
    pub fin: bool,
    pub psh: bool,
    pub urg: bool,
    pub ece: bool,
    pub cwr: bool
}

impl TcpFlags {
    /// No flag set at all. Never sent by a real stack; the shape of NULL scans and the nmap T2 probe.
    pub fn is_null(&self) -> bool {
        !self.ack && !self.reset && !self.syn && !self.fin && !self.psh && !self.urg && !self.ece && !self.cwr
    }
}

#[derive(Debug)]
pub struct Datagram {
    pub session_key: L4Key,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub source_port: u16,
    pub destination_port: u16,
    pub payload: Vec<u8>,
    pub size: u32,
    pub timestamp: DateTime<Utc>,
    pub tags: Mutex<HashSet<L7Tag>>
}

impl Datagram {
    pub fn determine_direction(&self, conversation: &UdpConversation) -> TrafficDirection {
        if self.source_address == conversation.source_address
            && self.source_port == conversation.source_port {
            TrafficDirection::ClientToServer
        } else {
            TrafficDirection::ServerToClient
        }
    }

    pub fn get_directional_byte_counts(&self, conversation: &UdpConversation) -> (u64, u64) {
        match self.determine_direction(conversation) {
            TrafficDirection::ClientToServer => (self.size as u64, 0),
            TrafficDirection::ServerToClient => (0, self.size as u64),
        }
    }
}

#[derive(Debug)]
pub struct DNSPacket {
    pub transaction_id: Option<u16>,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub source_port: u16,
    pub destination_port: u16,
    pub dns_type: DNSType,
    pub question_count: u16,
    pub answer_count: u16,
    pub queries: Option<Vec<DNSData>>,
    pub responses: Option<Vec<DNSData>>,
    pub response_code: Option<String>,
    pub size: u32,
    pub timestamp: DateTime<Utc>
}

#[derive(Debug)]
pub struct DNSData {
    pub name: String,
    pub name_etld: Option<String>,
    pub dns_type: DNSDataType,
    pub class: DNSClass,
    pub value: Option<String>,
    pub value_etld: Option<String>,
    pub ttl: Option<u32>
}

#[derive(Debug, Display, Clone)]
pub enum SocksType {
    Socks4,
    Socks4A,
    Socks5
}

#[derive(Debug, PartialEq, Eq, Display, Clone)]
pub enum SocksAuthenticationResult {
    Success, Failure, Unknown
}

#[derive(Debug, PartialEq, Eq, Display, Clone)]
pub enum SocksConnectionHandshakeStatus {
    Granted,
    Rejected,
    FailedIdentdUnreachable,
    FailedIdentdAuth,
    Invalid,
    GeneralFailure,
    ConnectionNotAllowedByRuleset,
    NetworkUnreachable,
    HostUnreachable,
    ConnectionRefusedByDestination,
    Ttl,
    UnsupportedCommand,
    UnsupportedAddressType,
    NotReached
}

#[derive(Debug, Display, Clone)]
pub enum GenericConnectionStatus {
    Active, Inactive, InactiveTimeout
}

#[derive(Debug, Display, PartialEq, Eq)]
pub enum SocksAuthenticationMethod {
    None,
    NoneAcceptable,
    Gssapi,
    UsernamePassword,
    ChallengeHandshake,
    ChallengeResponse,
    Ssl,
    Nds,
    MultiAuthenticationFramework,
    JsonParameterBlock,
    Unknown
}

#[derive(Debug, Clone)]
pub struct SocksTunnel {
    pub socks_type: SocksType,
    pub authentication_status: SocksAuthenticationResult,
    pub handshake_status: SocksConnectionHandshakeStatus,
    pub connection_status: GenericConnectionStatus,
    pub username: Option<String>,
    pub tunneled_bytes: u64,
    pub tunneled_destination_address: Option<IpAddr>,
    pub tunneled_destination_host: Option<String>,
    pub tunneled_destination_port: u16,
    pub tcp_session_key: L4Key,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub source_port: u16,
    pub destination_port: u16,
    pub established_at: DateTime<Utc>,
    pub terminated_at: Option<DateTime<Utc>>,
    pub most_recent_segment_time: DateTime<Utc>
}

impl SocksTunnel {

    pub fn estimate_struct_size(&self) -> u32 {
        // Fixed size types
        let mut size = mem::size_of::<SocksType>() as u32             // socks_type
            + mem::size_of::<SocksAuthenticationResult>() as u32      // authentication_status
            + mem::size_of::<SocksConnectionHandshakeStatus>() as u32 // handshake_status
            + mem::size_of::<GenericConnectionStatus>() as u32        // connection_status
            + mem::size_of::<u64>() as u32                            // tunneled_bytes
            + mem::size_of::<u16>() as u32 * 3                        // tunneled_destination_port, source_port, destination_port
            + mem::size_of::<L4Key>() as u32                  // tcp_session_key
            + mem::size_of::<IpAddr>() as u32 * 2                     // source_address, destination_address
            + mem::size_of::<DateTime<Utc>>() as u32 * 2;             // established_at, most_recent_segment_time

        // Add size for terminated_at if it's present
        size += mem::size_of::<DateTime<Utc>>() as u32 * self.terminated_at.is_some() as u32;

        // Option<IpAddr> field (tunneled_destination_address)
        size += mem::size_of::<IpAddr>() as u32 * self.tunneled_destination_address.is_some() as u32;

        // Option<String> fields (username, tunneled_destination_host)
        if let Some(ref username) = self.username {
            size += username.len() as u32;
        }
        if let Some(ref tunneled_destination_host) = self.tunneled_destination_host {
            size += tunneled_destination_host.len() as u32;
        }

        // Strings (source_mac, destination_mac)
        if let Some(source_mac) = &self.source_mac {
            size += source_mac.len() as u32
        }
        if let Some(destination_mac) = &self.destination_mac {
            size += destination_mac.len() as u32
        }

        size
    }

}

#[derive(Debug, Clone, Display, PartialEq, Eq)]
pub enum VncAuthentication {
    NotObserved,
    Succeeded,
    Failed,
    Refused
}

#[derive(Debug, Clone)]
pub struct VncSession {
    pub client_version: String,
    pub server_version: String,
    pub security_types_offered: Vec<String>,
    pub security_type: Option<String>,
    pub authentication: VncAuthentication,
    pub failure_reason: Option<String>,
    pub desktop_name: Option<String>,
    pub framebuffer_width: Option<u16>,
    pub framebuffer_height: Option<u16>,
    // The side that shows its desktop opened the connection.
    pub reverse_connection: bool,
    pub connection_status: GenericConnectionStatus,
    pub bytes_count: u64,
    pub tcp_session_key: L4Key,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub source_port: u16,
    pub destination_port: u16,
    pub established_at: DateTime<Utc>,
    pub terminated_at: Option<DateTime<Utc>>,
    pub most_recent_segment_time: DateTime<Utc>
}

impl VncSession {

    pub fn estimate_struct_size(&self) -> u32 {
        (mem::size_of::<Self>()
            + self.client_version.len()
            + self.server_version.len()
            + self.security_types_offered.iter().map(|t| t.len()).sum::<usize>()
            + optional_len(&self.security_type)
            + optional_len(&self.failure_reason)
            + optional_len(&self.desktop_name)
            + optional_len(&self.source_mac)
            + optional_len(&self.destination_mac)) as u32
    }

}

#[derive(Debug, Clone, Display, PartialEq, Eq)]
pub enum RdpNegotiation {
    Succeeded,
    Failed
}

#[derive(Debug, Clone)]
pub struct RdpSession {
    pub cookie: Option<String>,
    pub routing_token: Option<String>,
    pub requested_protocols: Vec<String>,
    pub client_flags: Vec<String>,
    pub negotiation: RdpNegotiation,
    pub security_protocol: Option<String>,
    pub negotiation_failure: Option<String>,
    pub client_name: Option<String>,
    pub client_build: Option<u32>,
    pub keyboard_layout: Option<u32>,
    pub desktop_width: Option<u16>,
    pub desktop_height: Option<u16>,
    pub correlation_id: Option<String>,
    pub connection_status: GenericConnectionStatus,
    pub bytes_count: u64,
    pub tcp_session_key: L4Key,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub source_port: u16,
    pub destination_port: u16,
    pub established_at: DateTime<Utc>,
    pub terminated_at: Option<DateTime<Utc>>,
    pub most_recent_segment_time: DateTime<Utc>
}

impl RdpSession {

    pub fn estimate_struct_size(&self) -> u32 {
        (mem::size_of::<Self>()
            + optional_len(&self.cookie)
            + optional_len(&self.routing_token)
            + self.requested_protocols.iter().map(|p| p.len()).sum::<usize>()
            + self.client_flags.iter().map(|f| f.len()).sum::<usize>()
            + optional_len(&self.security_protocol)
            + optional_len(&self.negotiation_failure)
            + optional_len(&self.client_name)
            + optional_len(&self.correlation_id)
            + optional_len(&self.source_mac)
            + optional_len(&self.destination_mac)) as u32
    }

}

#[derive(Debug, Clone, Copy, Display, PartialEq, Eq)]
pub enum RdpUdpMode {
    Reliable,
    Lossy
}

#[derive(Debug, Clone, Copy, Display, PartialEq, Eq)]
pub enum RdpUdpHandshake {
    Completed,
    Unanswered,
    NotObserved
}

#[derive(Debug, Clone)]
pub struct RdpUdpTransport {
    pub mode: Option<RdpUdpMode>,
    pub handshake: RdpUdpHandshake,
    pub requested_version: Option<u8>,
    pub version: Option<u8>,
    pub upstream_mtu: u16,
    pub downstream_mtu: u16,
    pub correlation_id: Option<String>,
    pub connection_status: GenericConnectionStatus,
    pub bytes_count: u64,
    // Without a time: a transport outlives the conversation it started in.
    pub sockets: L4Key,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub source_port: u16,
    pub destination_port: u16,
    pub established_at: DateTime<Utc>,
    pub terminated_at: Option<DateTime<Utc>>,
    pub most_recent_segment_time: DateTime<Utc>
}

#[derive(Debug, Clone)]
pub enum RemoteAccessObservation {
    Ssh(SshSession),
    Vnc(VncSession),
    Rdp(RdpSession),
    // All transports of one tagging run, so that their number does not take the pipeline from the sessions.
    RdpUdpTransports(Vec<RdpUdpTransport>),
    Session(RemoteAccessSession)
}

impl RemoteAccessObservation {

    pub fn estimate_struct_size(&self) -> u32 {
        match self {
            RemoteAccessObservation::Ssh(session) => session.estimate_struct_size(),
            RemoteAccessObservation::Vnc(session) => session.estimate_struct_size(),
            RemoteAccessObservation::Rdp(session) => session.estimate_struct_size(),
            RemoteAccessObservation::RdpUdpTransports(transports) => transports.iter()
                .map(|transport| mem::size_of::<RdpUdpTransport>()
                    + optional_len(&transport.correlation_id)
                    + optional_len(&transport.source_mac)
                    + optional_len(&transport.destination_mac))
                .sum::<usize>() as u32,
            RemoteAccessObservation::Session(session) => session.estimate_struct_size()
        }
    }

}

fn optional_len(value: &Option<String>) -> usize {
    value.as_ref().map(|v| v.len()).unwrap_or(0)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum RemoteAccessProtocol {
    Telnet,
    Rlogin,
    WinRm,
    Ipmi
}

impl RemoteAccessProtocol {

    // The name the node knows the protocol by.
    pub fn name(&self) -> &'static str {
        match self {
            RemoteAccessProtocol::Telnet => "telnet",
            RemoteAccessProtocol::Rlogin => "rlogin",
            RemoteAccessProtocol::WinRm => "winrm",
            RemoteAccessProtocol::Ipmi => "ipmi"
        }
    }

}

#[derive(Debug, Clone, Copy, Display, PartialEq, Eq, Hash)]
pub enum RemoteAccessTransport {
    #[strum(serialize = "TCP")]
    Tcp,
    #[strum(serialize = "UDP")]
    Udp
}

// A session of one of the remote access protocols that have no table of their own. What was read from it is in
// the attributes, under names that the node knows for the protocol.
#[derive(Debug, Clone)]
pub struct RemoteAccessSession {
    pub protocol: RemoteAccessProtocol,
    pub transport: RemoteAccessTransport,
    pub attributes: serde_json::Map<String, serde_json::Value>,
    pub connection_status: GenericConnectionStatus,
    pub bytes_count: u64,
    pub session_key: L4Key,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub source_port: u16,
    pub destination_port: u16,
    pub established_at: DateTime<Utc>,
    pub terminated_at: Option<DateTime<Utc>>,
    pub most_recent_segment_time: DateTime<Utc>
}

impl RemoteAccessSession {

    pub fn estimate_struct_size(&self) -> u32 {
        let attributes: usize = self.attributes.iter()
            .map(|(name, value)| name.len() + match value {
                serde_json::Value::String(text) => text.len(),
                _ => mem::size_of::<serde_json::Value>()
            })
            .sum();

        (mem::size_of::<Self>()
            + attributes
            + optional_len(&self.source_mac)
            + optional_len(&self.destination_mac)) as u32
    }

}

#[derive(Debug, Clone)]
pub struct SshVersion {
    pub version: String,
    pub software: String,
    pub comments: Option<String>
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct SshAlgorithms {
    pub kex: Vec<String>,
    pub host_key: Vec<String>,
    pub encryption_client_to_server: Vec<String>,
    pub encryption_server_to_client: Vec<String>,
    pub mac_client_to_server: Vec<String>,
    pub mac_server_to_client: Vec<String>,
    pub compression_client_to_server: Vec<String>,
    pub compression_server_to_client: Vec<String>
}

impl SshAlgorithms {

    pub fn lists(&self) -> [&Vec<String>; 8] {
        [
            &self.kex, &self.host_key, &self.encryption_client_to_server, &self.encryption_server_to_client,
            &self.mac_client_to_server, &self.mac_server_to_client, &self.compression_client_to_server,
            &self.compression_server_to_client
        ]
    }

}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct SshNegotiatedAlgorithms {
    pub kex: Option<String>,
    pub host_key: Option<String>,
    pub encryption_client_to_server: Option<String>,
    pub encryption_server_to_client: Option<String>,
    // None with a cipher that authenticates on its own: the negotiated MAC is not used then.
    pub mac_client_to_server: Option<String>,
    pub mac_server_to_client: Option<String>,
    pub compression_client_to_server: Option<String>,
    pub compression_server_to_client: Option<String>
}

#[derive(Debug, Clone, PartialEq)]
pub struct SshHostKey {
    pub key_type: String,
    pub bits: Option<u32>,
    pub fingerprint: String,
    pub certificate: bool
}

#[derive(Debug, Clone)]
pub struct SshSession {
    pub client_version: SshVersion,
    pub server_version: SshVersion,
    pub client_algorithms: SshAlgorithms,
    pub server_algorithms: SshAlgorithms,
    pub negotiated_algorithms: SshNegotiatedAlgorithms,
    pub host_key: Option<SshHostKey>,
    pub kex_group_bits: Option<u32>,
    pub kex_dh_group: Option<&'static str>,
    pub connection_status: GenericConnectionStatus,
    pub tunneled_bytes: u64,
    pub tcp_session_key: L4Key,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub source_port: u16,
    pub destination_port: u16,
    pub established_at: DateTime<Utc>,
    pub terminated_at: Option<DateTime<Utc>>,
    pub most_recent_segment_time: DateTime<Utc>
}

impl SshSession {

    pub fn estimate_struct_size(&self) -> u32 {
        let mut size = mem::size_of::<SshVersion>() as u32 * 2
            + mem::size_of::<GenericConnectionStatus>() as u32
            + mem::size_of::<u64>() as u32
            + mem::size_of::<L4Key>() as u32
            + mem::size_of::<u16>() as u32 * 2
            + mem::size_of::<IpAddr>() as u32 * 2
            + mem::size_of::<DateTime<Utc>>() as u32 * 2;

        // Add size for terminated_at if it's present
        size += mem::size_of::<DateTime<Utc>>() as u32 * self.terminated_at.is_some() as u32;

        // Strings (source_mac, destination_mac)
        if let Some(source_mac) = &self.source_mac {
            size += source_mac.len() as u32
        }
        if let Some(destination_mac) = &self.destination_mac {
            size += destination_mac.len() as u32
        }

        for algorithms in [&self.client_algorithms, &self.server_algorithms] {
            size += mem::size_of::<SshAlgorithms>() as u32;
            for list in algorithms.lists() {
                size += list.iter().map(|name| (mem::size_of::<String>() + name.len()) as u32).sum::<u32>();
            }
        }

        size += mem::size_of::<SshNegotiatedAlgorithms>() as u32;
        if let Some(host_key) = &self.host_key {
            size += (mem::size_of::<SshHostKey>() + host_key.key_type.len() + host_key.fingerprint.len()) as u32;
        }

        size
    }

}

#[derive(Debug, Display, Clone, Copy, PartialEq, Eq)]
pub enum VpnType {
    WireGuard,
    OpenVPN,
    // Tailscale relay protocol: WireGuard carried over TLS to a DERP server.
    DERP
}

#[derive(Debug, Display, Clone, Copy, PartialEq, Eq)]
pub enum VpnTransport {
    TCP,
    UDP
}

#[derive(Debug, Display, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub enum VpnHandshakeStatus {
    NotObserved,
    Partial,
    Complete
}

#[derive(Debug, Clone)]
pub struct VpnTunnel {
    pub vpn_type: VpnType,
    pub transport: VpnTransport,
    pub handshake_status: VpnHandshakeStatus,
    // The source is known to be the client: from a handshake, or from the SYN of a TCP session.
    pub client_confirmed: bool,
    pub message_types: Vec<String>,
    pub provider: Option<String>,
    pub server_name: Option<String>,
    pub details: BTreeMap<String, String>,
    pub initiation_ids: Vec<u64>,
    pub response_to_ids: Vec<u64>,
    pub connection_status: GenericConnectionStatus,
    pub session_key: L4Key,
    pub conversation_start_time: DateTime<Utc>,
    pub conversation_bytes: u64,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub source_port: u16,
    pub destination_port: u16,
    pub terminated_at: Option<DateTime<Utc>>,
    pub most_recent_segment_time: DateTime<Utc>
}

impl VpnTunnel {

    pub fn estimate_struct_size(&self) -> u32 {
        let mut size = mem::size_of::<VpnType>() as u32
            + mem::size_of::<VpnTransport>() as u32
            + mem::size_of::<VpnHandshakeStatus>() as u32
            + mem::size_of::<GenericConnectionStatus>() as u32
            + mem::size_of::<L4Key>() as u32
            + mem::size_of::<u64>() as u32
            + mem::size_of::<u16>() as u32 * 2
            + mem::size_of::<IpAddr>() as u32 * 2
            + mem::size_of::<DateTime<Utc>>() as u32 * 2;

        size += mem::size_of::<DateTime<Utc>>() as u32 * self.terminated_at.is_some() as u32;

        for t in &self.message_types {
            size += t.len() as u32;
        }
        if let Some(provider) = &self.provider {
            size += provider.len() as u32
        }
        if let Some(server_name) = &self.server_name {
            size += server_name.len() as u32
        }
        for (k, v) in &self.details {
            size += (k.len() + v.len()) as u32;
        }
        size += mem::size_of::<u64>() as u32 * (self.initiation_ids.len() + self.response_to_ids.len()) as u32;
        if let Some(source_mac) = &self.source_mac {
            size += source_mac.len() as u32
        }
        if let Some(destination_mac) = &self.destination_mac {
            size += destination_mac.len() as u32
        }

        size
    }

}

#[derive(Debug, Display, Clone, Copy, PartialEq, Eq)]
pub enum RtspState {
    Probing,
    Describing,
    Establishing,
    Started
}

#[derive(Debug, Clone)]
pub enum RtspMediaLocator {
    Interleaved,

    Udp {
        client_rtp_port: u16,
        client_rtcp_port: Option<u16>,
        server_rtp_port: Option<u16>,
        server_rtcp_port: Option<u16>,
        redirect_destination: Option<IpAddr>,
    },

    Multicast { group: IpAddr, port: u16 }
}

#[derive(Debug, Display, Clone, Copy, PartialEq, Eq)]
pub enum RtspAuthPosture {
    Unknown,
    None,
    Basic,
    Digest
}

#[derive(Debug, Clone, Default)]
pub struct RtspMediaDescription {
    pub has_video: bool,
    pub has_audio: bool,
    pub video_codec: Option<String>,
    pub audio_codec: Option<String>,
    pub resolution: Option<String>
}

#[derive(Debug, Display, Clone, Copy, PartialEq, Eq)]
pub enum RtspFlag {
    UnauthenticatedStream,
    BasicAuthCleartext,
    AuthFailures,
    MediaRedirect,
    PublishAttempt,
    UnusualTransport
}

#[derive(Debug, Clone)]
pub struct RtspStream {
    pub setup_tcp_session_key: L4Key,
    pub setup_source_address: IpAddr,
    pub setup_source_port: u16,
    pub setup_destination_address: IpAddr,
    pub setup_destination_port: u16,
    pub setup_connection_status: GenericConnectionStatus,
    pub setup_established_at: DateTime<Utc>,
    pub setup_terminated_at: Option<DateTime<Utc>>,
    pub setup_most_recent_segment_time: DateTime<Utc>,
    pub state: RtspState,
    pub media: Option<RtspMediaLocator>,
    pub request_uri: Option<String>,
    pub client_agent: Option<String>,
    pub server_info: Option<String>,
    pub auth: RtspAuthPosture,
    pub media_desc: Option<RtspMediaDescription>,
    pub flags: Vec<RtspFlag>
}

impl RtspStream {

    pub fn estimate_struct_size(&self) -> u32 {
        let mut size = mem::size_of::<Self>() as u32;

        if let Some(uri) = &self.request_uri {
            size += uri.len() as u32;
        }
        if let Some(agent) = &self.client_agent {
            size += agent.len() as u32;
        }
        if let Some(server) = &self.server_info {
            size += server.len() as u32;
        }

        if let Some(desc) = &self.media_desc {
            if let Some(c) = &desc.video_codec { size += c.len() as u32; }
            if let Some(c) = &desc.audio_codec { size += c.len() as u32; }
            if let Some(r) = &desc.resolution  { size += r.len() as u32; }
        }

        size += self.flags.len() as u32 * mem::size_of::<RtspFlag>() as u32;

        size
    }

}

#[derive(Debug)]
pub struct Dhcpv4Packet {
    pub timestamp: DateTime<Utc>,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub source_port: u16,
    pub destination_port: u16,

    pub op_code: Dhcpv4OpCode,
    pub hardware_type: HardwareType,
    pub transaction_id: u32,
    pub seconds_elapsed: u16,
    pub dhcp_client_address: Option<IpAddr>,
    pub assigned_address: Option<IpAddr>,
    pub client_mac_address: String,

    pub options: Vec<u8>,
    pub vendor_class: Option<String>,

    // From DHCP options.
    pub message_type: Dhcpv4MessageType,
    pub requested_ip_address: Option<IpAddr>,
    pub hostname: Option<String>,
    pub parameter_request_list: Vec<u8>,
    // Option 61 as colon-separated hex bytes.
    pub client_identifier: Option<String>,
    pub fqdn: Option<String>,

    // Option 54 is also set by clients in REQUEST messages to name the server whose offer they accept.
    pub server_identifier: Option<IpAddr>,
    pub subnet_mask: Option<IpAddr>,
    pub routers: Vec<IpAddr>,
    pub dns_servers: Vec<IpAddr>,
    pub domain_name: Option<String>,
    pub lease_time_seconds: Option<u32>
}

impl Dhcpv4Packet {
    
    pub fn estimate_struct_size(&self) -> u32 {
        // Fixed size types
        let mut size = mem::size_of::<u16>() as u32 * 3 // source_port, destination_port, seconds_elapsed
            + mem::size_of::<u32>() as u32              // transaction_id
            + mem::size_of::<Dhcpv4OpCode>() as u32     // op_code
            + mem::size_of::<HardwareType>() as u32     // hardware_type
            + mem::size_of::<Dhcpv4MessageType>() as u32 // message_type
            + mem::size_of::<IpAddr>() as u32 * 2;      // source_address, destination_address

        // Strings (including client_mac_address)
        size += self.client_mac_address.len() as u32;
        if let Some(source_mac) = &self.source_mac {
            size += source_mac.len() as u32
        }
        if let Some(destination_mac) = &self.destination_mac {
            size += destination_mac.len() as u32
        }

        // Option<IpAddr> fields (dhcp_client_address, assigned_address, requested_ip_address)
        size += mem::size_of::<IpAddr>() as u32 * self.dhcp_client_address.is_some() as u32;
        size += mem::size_of::<IpAddr>() as u32 * self.assigned_address.is_some() as u32;
        size += mem::size_of::<IpAddr>() as u32 * self.requested_ip_address.is_some() as u32;

        // Option<String> fields (hostname, client identifier, FQDN)
        if let Some(ref hostname) = self.hostname {
            size += hostname.len() as u32;
        }
        if let Some(ref client_identifier) = self.client_identifier {
            size += client_identifier.len() as u32;
        }
        if let Some(ref fqdn) = self.fqdn {
            size += fqdn.len() as u32;
        }
        size += self.parameter_request_list.len() as u32;

        size += mem::size_of::<IpAddr>() as u32 * self.server_identifier.is_some() as u32;
        size += mem::size_of::<IpAddr>() as u32 * self.subnet_mask.is_some() as u32;
        size += mem::size_of::<IpAddr>() as u32 * (self.routers.len() + self.dns_servers.len()) as u32;
        if let Some(ref domain_name) = self.domain_name {
            size += domain_name.len() as u32;
        }
        size += mem::size_of::<u32>() as u32 * self.lease_time_seconds.is_some() as u32;

        size
    }
}

// One entry per message type, server and offered address. Retransmissions increment the count.
#[derive(Debug, Clone)]
pub struct Dhcpv4ServerResponse {
    pub message_type: Dhcpv4MessageType,
    pub server_mac: Option<String>,
    pub server_address: IpAddr,
    pub server_identifier: Option<IpAddr>,
    pub offered_address: Option<IpAddr>,
    pub subnet_mask: Option<IpAddr>,
    pub routers: Vec<IpAddr>,
    pub dns_servers: Vec<IpAddr>,
    pub domain_name: Option<String>,
    pub lease_time_seconds: Option<u32>,
    pub count: u32,
    pub first_seen: DateTime<Utc>,
    pub last_seen: DateTime<Utc>
}

#[derive(Debug)]
pub struct Dhcpv4Transaction {
    pub transaction_type: Dhcp4TransactionType,
    pub transaction_id: u32,
    pub client_mac: String,
    pub additional_client_macs: HashSet<String>,
    pub server_mac: Option<String>,
    pub additional_server_macs: HashSet<String>,
    pub offered_ip_addresses: HashSet<IpAddr>,
    pub requested_ip_address: Option<IpAddr>,
    pub timestamps: HashMap<Dhcpv4MessageType, Vec<DateTime<Utc>>>,
    pub first_packet: DateTime<Utc>,
    pub latest_packet: DateTime<Utc>,
    pub notes: HashSet<Dhcpv4TransactionNote>,
    pub options: Vec<u8>,
    pub additional_options: HashSet<Vec<u8>>,
    pub vendor_class: Option<String>,
    pub additional_vendor_classes: HashSet<String>,
    pub parameter_request_list: Vec<u8>,
    pub client_identifier: Option<String>,
    pub hostname: Option<String>,
    pub fqdn: Option<String>,
    pub server_responses: Vec<Dhcpv4ServerResponse>,
    pub selected_server_address: Option<IpAddr>,
    pub successful: Option<bool>,
    pub complete: bool
}

impl Dhcpv4Transaction {
    pub const MAX_SET_ENTRIES: usize = Dhcpv6Transaction::MAX_SET_ENTRIES;

    pub fn record_server_response(&mut self, dhcp: &Dhcpv4Packet) {
        let server_mac = match &dhcp.source_mac {
            Some(mac) if mac != "FF:FF:FF:FF:FF:FF" => Some(mac.clone()),
            _ => None
        };

        let full = self.server_responses.len() >= Self::MAX_SET_ENTRIES;
        let existing = self.server_responses.iter_mut().find(|r|
            r.message_type == dhcp.message_type
                && r.server_mac == server_mac
                && r.server_address == dhcp.source_address
                && r.offered_address == dhcp.assigned_address
        );

        match existing {
            Some(r) => {
                r.count += 1;
                r.last_seen = dhcp.timestamp;
                r.server_identifier = dhcp.server_identifier;
                r.subnet_mask = dhcp.subnet_mask;
                r.routers = dhcp.routers.clone();
                r.dns_servers = dhcp.dns_servers.clone();
                r.domain_name = dhcp.domain_name.clone();
                r.lease_time_seconds = dhcp.lease_time_seconds;
            },
            None if full => {},
            None => {
                self.server_responses.push(Dhcpv4ServerResponse {
                    message_type: dhcp.message_type.clone(),
                    server_mac,
                    server_address: dhcp.source_address,
                    server_identifier: dhcp.server_identifier,
                    offered_address: dhcp.assigned_address,
                    subnet_mask: dhcp.subnet_mask,
                    routers: dhcp.routers.clone(),
                    dns_servers: dhcp.dns_servers.clone(),
                    domain_name: dhcp.domain_name.clone(),
                    lease_time_seconds: dhcp.lease_time_seconds,
                    count: 1,
                    first_seen: dhcp.timestamp,
                    last_seen: dhcp.timestamp
                });
            }
        }
    }

    // Handles `server_mac` and `additional_server_macs`.
    pub fn record_server_mac(&mut self, new_mac: Option<String>) {
        if new_mac == Some("FF:FF:FF:FF:FF:FF".to_string()) {
            // Ignore broadcast packets.
            return;
        }
        
        match (&self.server_mac, new_mac) {
            // No server yet, take the first one we see.
            (None, Some(mac)) => {
                self.server_mac = Some(mac);
            }

            // We already have one, and we got a new, different one.
            (Some(existing), Some(mac)) if existing != &mac => {
                // Avoid duplicates in the “additional” list
                if self.additional_server_macs.len() < Self::MAX_SET_ENTRIES {
                    self.additional_server_macs.insert(mac);
                }

                // Note that there are multiple server MACs.
                self.notes.insert(Dhcpv4TransactionNote::ServerMacChanged);
            }

            // Either new_mac is None, or it’s the same as what we already have—do nothing.
            _ => {}
        }
    }

    // Handles `client_mac` and `additional_client_macs`.
    pub fn record_client_mac(&mut self, new_mac: Option<String>) {
        if new_mac.is_none() {
            return;
        }

        if !self.client_mac.eq(new_mac.as_ref().unwrap()) {
            if self.additional_client_macs.len() < Self::MAX_SET_ENTRIES {
                self.additional_client_macs.insert(new_mac.unwrap());
            }
            self.notes.insert(Dhcpv4TransactionNote::ClientMacChanged);
        } else {
            self.client_mac = new_mac.unwrap();
        }
    }

    // Handles `options` and `additional_client_options`.
    pub fn record_options(&mut self, new_options: Vec<u8>) {
        if new_options.is_empty() {
            return;
        }

        match &self.options.is_empty() {
            true => {
                // First time seeing the options. Record.
                self.options = new_options;
            },
            false => {
                if !self.options.eq(&new_options) {
                    // Options changed.
                    if self.additional_options.len() < Self::MAX_SET_ENTRIES {
                        self.additional_options.insert(new_options.clone());
                    }
                    self.notes.insert(Dhcpv4TransactionNote::OptionsChanged);
                }
            },
        }
    }

    pub fn record_timestamp(&mut self, msg_type: Dhcpv4MessageType, time: DateTime<Utc>) {
        let timestamps = self.timestamps.entry(msg_type).or_default();
        if timestamps.len() < Dhcpv6Transaction::MAX_TIMESTAMPS {
            timestamps.push(time);
        }
    }

    // The first value seen wins.
    pub fn record_client_identity(&mut self, dhcp: &Dhcpv4Packet) {
        if self.parameter_request_list.is_empty() && !dhcp.parameter_request_list.is_empty() {
            self.parameter_request_list = dhcp.parameter_request_list.clone();
        }

        if self.client_identifier.is_none() && dhcp.client_identifier.is_some() {
            self.client_identifier = dhcp.client_identifier.clone();
        }

        if self.hostname.is_none() && dhcp.hostname.is_some() {
            self.hostname = dhcp.hostname.clone();
        }

        if self.fqdn.is_none() && dhcp.fqdn.is_some() {
            self.fqdn = dhcp.fqdn.clone();
        }
    }

}

#[derive(Debug, Display, Hash, Eq, PartialEq)]
pub enum Dhcpv4TransactionNote {
    OfferNoYiaddr,
    ClientMacChanged,
    ServerMacChanged,
    OptionsChanged,
    VendorClassChanged
}

#[derive(Debug, Display, Clone, Copy, Eq, PartialEq, Hash)]
pub enum Dhcpv6MessageType {
    Solicit,
    Advertise,
    Request,
    Confirm,
    Renew,
    Rebind,
    Reply,
    Release,
    Decline,
    Reconfigure,
    InformationRequest
}

impl Dhcpv6MessageType {
    pub fn from_code(code: u8) -> Option<Self> {
        match code {
            1 => Some(Self::Solicit),
            2 => Some(Self::Advertise),
            3 => Some(Self::Request),
            4 => Some(Self::Confirm),
            5 => Some(Self::Renew),
            6 => Some(Self::Rebind),
            7 => Some(Self::Reply),
            8 => Some(Self::Release),
            9 => Some(Self::Decline),
            10 => Some(Self::Reconfigure),
            11 => Some(Self::InformationRequest),
            _ => None
        }
    }

    pub fn is_from_client(&self) -> bool {
        !matches!(self, Self::Advertise | Self::Reply | Self::Reconfigure)
    }
}

#[derive(Debug, Display, Clone, Copy, Eq, PartialEq, Hash)]
pub enum Dhcp6TransactionType {
    Initial,
    Renew,
    Rebind,
    Confirm,
    Release,
    Decline,
    Inform
}

#[derive(Debug, Clone, Eq, PartialEq, Hash)]
pub struct Dhcpv6Address {
    pub address: IpAddr,
    pub preferred_lifetime: u32,
    pub valid_lifetime: u32
}

#[derive(Debug, Clone, Eq, PartialEq, Hash)]
pub struct Dhcpv6Prefix {
    pub prefix: IpAddr,
    pub prefix_length: u8,
    pub preferred_lifetime: u32,
    pub valid_lifetime: u32
}

#[derive(Debug, Clone)]
pub struct Dhcpv6Packet {
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub message_type: Dhcpv6MessageType,
    pub transaction_id: u32,
    // Unwrapped from a relay message. The MAC addresses of the frame are then those of relay and server.
    pub relayed: bool,
    pub client_duid: Option<String>,
    pub server_duid: Option<String>,
    pub client_link_layer_address: Option<String>,
    pub addresses: Vec<Dhcpv6Address>,
    pub prefixes: Vec<Dhcpv6Prefix>,
    pub options: Vec<u16>,
    pub option_request_list: Vec<u16>,
    pub vendor_class: Option<String>,
    pub fqdn: Option<String>,
    pub dns_servers: Vec<IpAddr>,
    pub domain_search_list: Vec<String>,
    pub preference: Option<u8>,
    pub rapid_commit: bool,
    pub status_code: Option<u16>,
    pub size: u32,
    pub timestamp: DateTime<Utc>
}

#[derive(Debug, Clone)]
pub struct Dhcpv6ServerResponse {
    pub message_type: Dhcpv6MessageType,
    pub server_mac: Option<String>,
    pub server_address: IpAddr,
    pub server_duid: Option<String>,
    pub addresses: Vec<Dhcpv6Address>,
    pub prefixes: Vec<Dhcpv6Prefix>,
    pub dns_servers: Vec<IpAddr>,
    pub domain_search_list: Vec<String>,
    pub preference: Option<u8>,
    pub status_code: Option<u16>,
    pub count: u32,
    pub first_seen: DateTime<Utc>,
    pub last_seen: DateTime<Utc>
}

#[derive(Debug)]
pub struct Dhcpv6Transaction {
    pub transaction_type: Dhcp6TransactionType,
    // Of the first message. A request that follows a solicitation has an ID of its own.
    pub transaction_id: u32,
    pub transaction_ids: HashSet<u32>,
    pub client_key: String,
    pub client_mac: String,
    pub additional_client_macs: HashSet<String>,
    pub server_mac: Option<String>,
    pub additional_server_macs: HashSet<String>,
    pub client_duid: Option<String>,
    pub server_duid: Option<String>,
    pub offered_ip_addresses: HashSet<IpAddr>,
    pub requested_ip_address: Option<IpAddr>,
    pub addresses: Vec<Dhcpv6Address>,
    pub prefixes: Vec<Dhcpv6Prefix>,
    pub timestamps: HashMap<Dhcpv6MessageType, Vec<DateTime<Utc>>>,
    pub first_packet: DateTime<Utc>,
    pub latest_packet: DateTime<Utc>,
    pub notes: HashSet<String>,
    pub options: Vec<u16>,
    pub option_request_list: Vec<u16>,
    pub vendor_class: Option<String>,
    pub fqdn: Option<String>,
    pub server_responses: Vec<Dhcpv6ServerResponse>,
    pub selected_server_address: Option<IpAddr>,
    pub successful: Option<bool>,
    pub complete: bool
}

impl Dhcpv6Transaction {
    pub const MAX_SET_ENTRIES: usize = 64;

    pub const MAX_TIMESTAMPS: usize = 32;

    pub fn record_timestamp(&mut self, message_type: Dhcpv6MessageType, timestamp: DateTime<Utc>) {
        let timestamps = self.timestamps.entry(message_type).or_default();
        if timestamps.len() < Self::MAX_TIMESTAMPS {
            timestamps.push(timestamp);
        }

        if timestamp > self.latest_packet {
            self.latest_packet = timestamp;
        }
    }

    pub fn record_server_response(&mut self, dhcp: &Dhcpv6Packet) {
        let existing = self.server_responses.iter_mut().find(|r|
            r.message_type == dhcp.message_type
                && r.server_mac == dhcp.source_mac
                && r.server_address == dhcp.source_address
                && r.server_duid == dhcp.server_duid
                && r.addresses == dhcp.addresses
                && r.prefixes == dhcp.prefixes
        );

        match existing {
            Some(r) => {
                r.count += 1;
                r.last_seen = dhcp.timestamp;
            },
            None => {
                // Every server on the link answers a solicitation. More than a few is a flood.
                if self.server_responses.len() >= 16 {
                    return;
                }

                self.server_responses.push(Dhcpv6ServerResponse {
                    message_type: dhcp.message_type,
                    server_mac: dhcp.source_mac.clone(),
                    server_address: dhcp.source_address,
                    server_duid: dhcp.server_duid.clone(),
                    addresses: dhcp.addresses.clone(),
                    prefixes: dhcp.prefixes.clone(),
                    dns_servers: dhcp.dns_servers.clone(),
                    domain_search_list: dhcp.domain_search_list.clone(),
                    preference: dhcp.preference,
                    status_code: dhcp.status_code,
                    count: 1,
                    first_seen: dhcp.timestamp,
                    last_seen: dhcp.timestamp
                });
            }
        }
    }

    pub fn record_server_mac(&mut self, mac: &Option<String>) {
        let Some(mac) = mac else { return; };

        match &self.server_mac {
            None => self.server_mac = Some(mac.clone()),
            Some(known) if known != mac && self.additional_server_macs.len() < Self::MAX_SET_ENTRIES => {
                self.additional_server_macs.insert(mac.clone());
            },
            _ => {}
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum NtpPacketType {
    Client,
    Server
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct NtpTimestamp {
    pub seconds: u32,
    pub fraction: u32,
}

impl NtpTimestamp {
    pub fn is_zero(&self) -> bool {
        self.seconds == 0 && self.fraction == 0
    }

    pub fn to_datetime_utc(&self) -> Option<DateTime<Utc>> {
        if self.is_zero() {
            return None;
        }

        // NTP epoch (1900-01-01) to Unix epoch (1970-01-01) delta.
        const NTP_UNIX_EPOCH_DELTA: i64 = 2_208_988_800;
        let unix_secs = (self.seconds as i64).checked_sub(NTP_UNIX_EPOCH_DELTA)?;

        // Fraction is / 2^32 seconds. Convert to nanoseconds.
        // nanos = fraction * 1e9 / 2^32
        let nanos = ((self.fraction as u64) * 1_000_000_000u64) >> 32;

        // Chrono expects nanos < 1e9
        if nanos >= 1_000_000_000 {
            return None;
        }

        Some(Utc.timestamp_opt(unix_secs, nanos as u32).single()?)
    }
}

#[derive(Debug, Clone)]
pub struct NtpPacket {
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub source_port: u16,
    pub destination_port: u16,
    pub size: u32,
    pub timestamp: DateTime<Utc>, // Packet/Receive timestamp
    pub ntp_type: NtpPacketType,
    pub leap_indicator: u8,
    pub version: u8,
    pub mode: u8,
    pub stratum: u8,
    pub poll: i8,
    pub precision: i8,
    pub root_delay_seconds: f64,
    pub root_dispersion_seconds: f64,
    pub reference_id: NtpReferenceId,
    pub reference_timestamp: Option<NtpTimestamp>,
    pub origin_timestamp: Option<NtpTimestamp>,
    pub receive_timestamp: Option<NtpTimestamp>,
    pub transmit_timestamp: Option<NtpTimestamp>,
    pub transmit_time_utc: Option<DateTime<Utc>>,
}

impl NtpPacket {
    pub fn estimate_struct_size(&self) -> u32 {
        let mut size: u32 = 0;

        size += size_of::<IpAddr>() as u32 * 2;
        size += size_of::<u16>() as u32 * 2;
        size += size_of::<u32>() as u32 * 2;

        size += size_of::<NtpPacketType>() as u32;

        size += size_of::<u8>() as u32 * 4;
        size += size_of::<i8>() as u32 * 2;

        size += size_of::<f64>() as u32 * 2;

        size += size_of::<DateTime<Utc>>() as u32;

        const STRING_OVERHEAD: u32 = 0;

        if let Some(s) = &self.source_mac {
            size += STRING_OVERHEAD + s.len() as u32;
        }
        if let Some(s) = &self.destination_mac {
            size += STRING_OVERHEAD + s.len() as u32;
        }

        if self.reference_timestamp.is_some() {
            size += size_of::<NtpTimestamp>() as u32;
        }
        if self.origin_timestamp.is_some() {
            size += size_of::<NtpTimestamp>() as u32;
        }
        if self.receive_timestamp.is_some() {
            size += size_of::<NtpTimestamp>() as u32;
        }
        if self.transmit_timestamp.is_some() {
            size += size_of::<NtpTimestamp>() as u32;
        }

        if self.transmit_time_utc.is_some() {
            size += size_of::<DateTime<Utc>>() as u32;
        }

        size
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct MdnsServiceRecord {
    pub service_type: String,
    pub instance: Option<String>,
    pub host: Option<String>,
    pub port: Option<u16>,
    pub txt: Option<Vec<String>>
}

#[derive(Debug)]
pub struct NameResolutionPacket {
    pub protocol: NameResolutionProtocol,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub is_response: bool,
    pub queries: Vec<String>,
    pub answers: Vec<NameResolutionAnswer>,
    pub timestamp: DateTime<Utc>
}

#[derive(Debug, Clone)]
pub struct NameResolutionAnswer {
    pub name: String,
    pub address: IpAddr
}

impl NameResolutionPacket {

    // Only A and AAAA records matter: they are what a poisoner answers with. Service records are skipped.
    pub fn from_dns(dns: &DNSPacket, protocol: NameResolutionProtocol) -> Self {
        let queries = dns.queries.as_ref()
            .map(|q| q.iter().map(|d| d.name.clone()).collect())
            .unwrap_or_default();

        let mut answers = Vec::new();
        if let Some(responses) = &dns.responses {
            for r in responses {
                if r.dns_type != DNSDataType::A && r.dns_type != DNSDataType::AAAA {
                    continue;
                }

                if let Some(value) = &r.value {
                    if let Ok(address) = value.parse::<IpAddr>() {
                        answers.push(NameResolutionAnswer { name: r.name.clone(), address });
                    }
                }
            }
        }

        NameResolutionPacket {
            protocol,
            source_mac: dns.source_mac.clone(),
            destination_mac: dns.destination_mac.clone(),
            source_address: dns.source_address,
            destination_address: dns.destination_address,
            is_response: dns.dns_type == DNSType::QueryResponse,
            queries,
            answers,
            timestamp: dns.timestamp
        }
    }

}

#[derive(Debug, Display, Clone, Copy, PartialEq, Eq)]
pub enum Ipv6TransitionTunnelType {
    Teredo,
    #[strum(to_string = "6in4")]
    SixInFour,
    #[strum(to_string = "6to4")]
    SixToFour,
    #[strum(to_string = "ISATAP")]
    Isatap
}

#[derive(Debug, Display, Clone, Copy, PartialEq, Eq)]
pub enum Ipv6TransitionTransport {
    UDP,
    IP
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TeredoMessage {
    RouterSolicitation,
    RouterAdvertisement,
    Bubble,
    Data
}

impl TeredoMessage {
    pub fn name(&self) -> &'static str {
        match self {
            TeredoMessage::RouterSolicitation => "Router solicitation",
            TeredoMessage::RouterAdvertisement => "Router advertisement",
            TeredoMessage::Bubble => "Bubble",
            TeredoMessage::Data => "Data"
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub enum TeredoQualification {
    NotObserved,
    Partial,
    Complete
}

impl TeredoQualification {
    pub fn name(&self) -> &'static str {
        match self {
            TeredoQualification::NotObserved => "Not observed",
            TeredoQualification::Partial => "Partial",
            TeredoQualification::Complete => "Complete"
        }
    }
}

#[derive(Debug, Clone)]
pub struct TeredoConversation {
    pub session_key: L4Key,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub source_port: u16,
    pub destination_port: u16,
    pub messages: Vec<TeredoMessage>,
    pub qualification: TeredoQualification,
    pub start_time: DateTime<Utc>,
    pub end_time: Option<DateTime<Utc>>,
    pub most_recent_segment_time: DateTime<Utc>,
    pub bytes: u64
}

#[derive(Debug, Clone)]
pub struct Ipv6InIpv4Packet {
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: Ipv4Addr,
    pub destination_address: Ipv4Addr,
    // Source and destination of the tunneled packet. None for a fragment that does not start with its header.
    pub tunneled_addresses: Option<(Ipv6Addr, Ipv6Addr)>,
    pub tunneled_bytes: u32,
    pub size: u32,
    pub timestamp: DateTime<Utc>
}

#[derive(Debug, Clone)]
pub enum Ipv6TransitionObservation {
    Teredo(TeredoConversation),
    Ipv6InIpv4(Ipv6InIpv4Packet)
}

impl Ipv6TransitionObservation {

    pub fn estimate_struct_size(&self) -> u32 {
        match self {
            Ipv6TransitionObservation::Teredo(c) => {
                mem::size_of::<TeredoConversation>() as u32
                    + (c.messages.len() * mem::size_of::<TeredoMessage>()) as u32
                    + c.source_mac.as_ref().map_or(0, |m| m.len() as u32)
                    + c.destination_mac.as_ref().map_or(0, |m| m.len() as u32)
            },
            Ipv6TransitionObservation::Ipv6InIpv4(p) => {
                mem::size_of::<Ipv6InIpv4Packet>() as u32
                    + p.source_mac.as_ref().map_or(0, |m| m.len() as u32)
                    + p.destination_mac.as_ref().map_or(0, |m| m.len() as u32)
            }
        }
    }

}
