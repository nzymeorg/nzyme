use std::collections::{HashMap, HashSet, VecDeque};
use std::net::IpAddr;
use std::sync::{Arc, LockResult, Mutex, MutexGuard};
use chrono::{DateTime, Duration, Utc};
use log::{error, info, warn};
use strum_macros::Display;
use crate::helpers::timer::{record_timer, Timer};
use crate::wired::packets::Datagram;
use crate::link::report_queue::ReportQueue;
use crate::link::reports::udp_conversations_report;
use crate::messagebus::bus::Bus;
use crate::metrics::Metrics;
use crate::protocols::detection::l7_tagger::{tag_udp_sessions, L7Tag};
use crate::protocols::detection::taggers::tagger_command::TaggerCommand;
use crate::protocols::detection::taggers::network_protocols::rdp_udp_tagger;
use crate::protocols::detection::taggers::remote_access::ipmi_tagger;
use crate::protocols::detection::taggers::remote_access::ipmi_tagger::IpmiSetupState;
use crate::protocols::detection::taggers::network_protocols::rdp_udp_tagger::{PausedRdpUdpTransports, RdpUdpTransportState};
use crate::protocols::detection::taggers::network_protocols::vpn_handshake_observer::VpnObservations;
use crate::protocols::parsers::l4_key::L4Key;
use crate::protocols::tools::ip_tools::is_site_local;
use crate::state::tables::vpn_table;
use crate::wired::traffic_direction::TrafficDirection;

const MAX_BYTES_PER_DIRECTION: usize = 256;
const RECENT_RING_MAX_DATAGRAMS: usize = 64;

/*
 * Longer than the VPN table keeps a tunnel, so that a tunnel there never outlives the orientation
 * its conversations were built with.
 */
const TUNNEL_ORIENTATION_RETENTION_MINUTES: i64 = vpn_table::RETENTION_MINUTES * 2;
/*
 * At the limit, new tunnels fall back to the client of the conversation they replace until the end of
 * the report cycle, which then removes the tunnels unused for the longest time, unconfirmed ones first.
 */
const MAX_TUNNEL_ORIENTATIONS: usize = 65_536;
const TUNNEL_ORIENTATIONS_AFTER_EVICTION: usize = MAX_TUNNEL_ORIENTATIONS / 4 * 3;

// Byte-heaviness orientation thresholds for WebRTC/media flows.
const ORIENT_BY_BYTES_MIN_TOTAL: u64 = 50_000;
// The heavier direction must be at least this fraction of total to decide.
const ORIENT_BY_BYTES_MAJORITY: f64 = 0.70;

pub struct UdpTable {
    reports: Arc<ReportQueue>,
    ethernet_bus: Arc<Bus>,
    metrics: Arc<Mutex<Metrics>>,
    conversations: Mutex<HashMap<L4Key, UdpConversation>>,
    // Always locked after the conversations.
    tunnel_orientations: Mutex<TunnelOrientations>,
    // Always locked after the conversations.
    rdp_udp_paused: Mutex<PausedRdpUdpTransports>
}

/*
 * The client of a VPN or IPv6 transition tunnel. A tunnel is split into many conversations and
 * either peer can send the first datagram of one, so every conversation of the tunnel takes its
 * client from here.
 */
#[derive(Debug, Clone)]
struct TunnelOrientation {
    client_address: IpAddr,
    client_port: u16,
    // The client was identified from a handshake and no longer changes.
    confirmed: bool,
    last_seen: DateTime<Utc>
}

#[derive(Default)]
struct TunnelOrientations {
    tunnels: HashMap<L4Key, TunnelOrientation>
}

impl TunnelOrientations {

    // The direction of a datagram in its tunnel, and if a handshake has confirmed the client.
    fn direction_of(&self, datagram: &Datagram) -> Option<(TrafficDirection, bool)> {
        self.tunnels.get(&datagram.session_key).map(|o| {
            let direction = if datagram.source_address == o.client_address && datagram.source_port == o.client_port {
                TrafficDirection::ClientToServer
            } else {
                TrafficDirection::ServerToClient
            };

            (direction, o.confirmed)
        })
    }

    // Runs before tagging, so that the taggers and the tunnels they report see the known client.
    fn apply(&self, conversations: &mut HashMap<L4Key, UdpConversation>) {
        for (key, c) in conversations.iter_mut().filter(|(_, c)| is_tunnel(c)) {
            if let Some(o) = self.tunnels.get(key) {
                TaggerCommand::OrientClientTo { address: o.client_address, port: o.client_port }.apply(c);
                c.orientation_confirmed = o.confirmed;
            }
        }
    }

    /*
     * Runs after tagging. Until a handshake confirms the client of a tunnel, it is the client of the
     * tunnel's current conversation, which the taggers may have turned. After that it stays.
     */
    fn learn(&mut self, conversations: &HashMap<L4Key, UdpConversation>, now: DateTime<Utc>) {
        for (key, c) in conversations.iter().filter(|(_, c)| is_tunnel(c)) {
            let full = self.tunnels.len() >= MAX_TUNNEL_ORIENTATIONS;

            match self.tunnels.get_mut(key) {
                Some(o) => {
                    if !o.confirmed {
                        o.client_address = c.source_address;
                        o.client_port = c.source_port;
                        o.confirmed = c.orientation_confirmed;
                    }
                    if c.most_recent_segment_time > o.last_seen {
                        o.last_seen = c.most_recent_segment_time;
                    }
                },
                None if !full => {
                    self.tunnels.insert(key.clone(), TunnelOrientation {
                        client_address: c.source_address,
                        client_port: c.source_port,
                        confirmed: c.orientation_confirmed,
                        last_seen: c.most_recent_segment_time
                    });
                },
                None => {}
            }
        }

        let cutoff = now - Duration::minutes(TUNNEL_ORIENTATION_RETENTION_MINUTES);
        self.tunnels.retain(|_, o| o.last_seen >= cutoff);

        if self.tunnels.len() >= MAX_TUNNEL_ORIENTATIONS {
            let mut oldest: Vec<(bool, DateTime<Utc>, L4Key)> = self.tunnels.iter()
                .map(|(key, o)| (o.confirmed, o.last_seen, key.clone()))
                .collect();
            oldest.sort_by_key(|(confirmed, last_seen, _)| (*confirmed, *last_seen));

            for (_, _, key) in oldest.iter().take(self.tunnels.len() - TUNNEL_ORIENTATIONS_AFTER_EVICTION) {
                self.tunnels.remove(key);
            }
        }
    }

}

/*
 * The direction of the datagram that starts a conversation, and if a handshake has confirmed the
 * client. The protocol of the datagram decides where it tells, then the tunnel the conversation
 * belongs to, then the conversation it replaces. Only then is the sender taken as the client.
 */
fn start_direction(datagram: &Datagram,
                   from_protocol: Option<TrafficDirection>,
                   tunnels: &TunnelOrientations,
                   predecessor: Option<&UdpConversation>) -> (TrafficDirection, bool) {
    if let Some(direction) = from_protocol {
        return (direction, false);
    }

    if let Some(known) = tunnels.direction_of(datagram) {
        return known;
    }

    /*
     * The same two sockets a moment later: the peer that was the client still is, also when
     * the other peer is the first to send again.
     */
    match predecessor {
        Some(c) => (datagram.determine_direction(c), c.orientation_confirmed),
        None => (TrafficDirection::ClientToServer, false)
    }
}

fn add_datagram(c: &mut UdpConversation, datagram: &Datagram, tags: HashSet<L7Tag>) {
    let traffic_direction = datagram.determine_direction(c);
    let (bytes_tx, bytes_rx) = datagram.get_directional_byte_counts(c);

    c.bytes_count_rx += bytes_rx;
    c.bytes_count_tx += bytes_tx;
    c.bytes_count_rx_incremental += bytes_rx;
    c.bytes_count_tx_incremental += bytes_tx;

    c.most_recent_segment_time = datagram.timestamp;
    c.datagrams_count += 1;
    c.datagrams_count_incremental += 1;

    match traffic_direction {
        TrafficDirection::ClientToServer =>
            push_bounded(&mut c.datagrams_client_to_server, datagram.payload.clone()),
        TrafficDirection::ServerToClient =>
            push_bounded(&mut c.datagrams_server_to_client, datagram.payload.clone()),
    }

    if c.capture_recent {
        match traffic_direction {
            TrafficDirection::ClientToServer =>
                push_recent(&mut c.recent_client_to_server, datagram.payload.clone()),
            TrafficDirection::ServerToClient =>
                push_recent(&mut c.recent_server_to_client, datagram.payload.clone()),
        }
    }

    c.vpn.observe(&datagram.payload, datagram.source_address, datagram.source_port);
    rdp_udp_tagger::observe(&mut c.rdp_udp, datagram, c.start_time);
    ipmi_tagger::observe(&mut c.ipmi_setup, datagram);

    c.tags.extend(tags);
}

pub(crate) fn new_conversation(datagram: &Datagram,
                               tags: HashSet<L7Tag>,
                               direction: TrafficDirection,
                               orientation_confirmed: bool) -> UdpConversation {
    let mut datagrams_client_to_server = VecDeque::new();
    let mut datagrams_server_to_client = VecDeque::new();

    let (source_mac, source_address, source_port,
        destination_mac, destination_address, destination_port,
        bytes_tx, bytes_rx) = match direction {
        TrafficDirection::ClientToServer => {
            push_bounded(&mut datagrams_client_to_server, datagram.payload.clone());

            (datagram.source_mac.clone(), datagram.source_address, datagram.source_port,
             datagram.destination_mac.clone(), datagram.destination_address, datagram.destination_port,
             datagram.size as u64, 0)
        },
        TrafficDirection::ServerToClient => {
            push_bounded(&mut datagrams_server_to_client, datagram.payload.clone());

            (datagram.destination_mac.clone(), datagram.destination_address, datagram.destination_port,
             datagram.source_mac.clone(), datagram.source_address, datagram.source_port,
             0, datagram.size as u64)
        }
    };

    let mut vpn = VpnObservations::default();
    vpn.observe(&datagram.payload, datagram.source_address, datagram.source_port);

    let mut rdp_udp = None;
    rdp_udp_tagger::observe(&mut rdp_udp, datagram, datagram.timestamp);

    let mut ipmi_setup = None;
    ipmi_tagger::observe(&mut ipmi_setup, datagram);

    UdpConversation {
        state: UdpConversationState::Active,
        source_mac,
        destination_mac,
        source_address,
        source_port,
        destination_address,
        destination_port,
        start_time: datagram.timestamp,
        end_time: None,
        most_recent_segment_time: datagram.timestamp,
        datagrams_count: 1,
        datagrams_count_incremental: 1,
        bytes_count_rx: bytes_rx,
        bytes_count_tx: bytes_tx,
        bytes_count_rx_incremental: bytes_rx,
        bytes_count_tx_incremental: bytes_tx,
        datagrams_client_to_server,
        datagrams_server_to_client,
        capture_recent: false,
        recent_client_to_server: VecDeque::new(),
        recent_server_to_client: VecDeque::new(),
        vpn,
        rdp_udp,
        ipmi_setup,
        orientation_confirmed,
        tags
    }
}

#[derive(Debug)]
pub struct UdpConversation {
    pub state: UdpConversationState,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub source_port: u16,
    pub destination_address: IpAddr,
    pub destination_port: u16,
    pub start_time: DateTime<Utc>,
    pub end_time: Option<DateTime<Utc>>,
    pub most_recent_segment_time: DateTime<Utc>,
    pub datagrams_count: u64,
    pub datagrams_count_incremental: u64, // New datagrams since last report.
    pub bytes_count_rx: u64,
    pub bytes_count_tx: u64,
    pub bytes_count_rx_incremental: u64, // New bytes since last report.
    pub bytes_count_tx_incremental: u64, // New bytes since last report.
    pub datagrams_client_to_server: VecDeque<Vec<u8>>,
    pub datagrams_server_to_client: VecDeque<Vec<u8>>,
    pub capture_recent: bool,
    pub recent_client_to_server: VecDeque<Vec<u8>>,
    pub recent_server_to_client: VecDeque<Vec<u8>>,
    // VPN handshake and transport facts seen on any datagram, independent of the bounded buffers above.
    pub vpn: VpnObservations,
    pub rdp_udp: Option<Box<RdpUdpTransportState>>,
    pub ipmi_setup: Option<Box<IpmiSetupState>>,
    // A handshake identified the client of this tunnel. Taggers must not turn the conversation around again.
    pub orientation_confirmed: bool,
    pub tags: HashSet<L7Tag>
}

#[derive(PartialEq, Debug, Display, Clone)]
pub enum UdpConversationState {
    Active,
    Closed
}

impl UdpTable {

    pub fn new(reports: Arc<ReportQueue>,
               ethernet_bus: Arc<Bus>,
               metrics: Arc<Mutex<Metrics>>) -> Self {
        Self {
            reports,
            ethernet_bus,
            metrics,
            conversations: Mutex::new(HashMap::new()),
            tunnel_orientations: Mutex::new(TunnelOrientations::default()),
            rdp_udp_paused: Mutex::new(PausedRdpUdpTransports::default())
        }
    }

    // `direction` is set when the protocol of the datagram tells which peer sent it.
    pub fn register_datagram(&mut self, datagram: Arc<Datagram>, direction: Option<TrafficDirection>) {
        let tags = match datagram.tags.lock() {
            Ok(tags) => tags.clone(),
            Err(e) => {
                error!("Could not acquire datagram tags mutex: {}", e);
                HashSet::new()
            }
        };
        let identified = !tags.is_empty();

        match self.conversations.lock() {
            Ok(mut conversations) => {
                match conversations.get_mut(&datagram.session_key) {
                    Some(c) => {
                        if c.most_recent_segment_time < Utc::now() - Duration::seconds(3) {
                            /*
                             * Stale: a new conversation replaces it. Tags of VPN and IPv6 transition
                             * tunnels carry over because the tunnel on this 5-tuple continues and its
                             * later datagrams may not allow a fresh identification. Not when the
                             * datagram was identified as another protocol: then the tunnel is over,
                             * or its tag came from a datagram that only looked like one.
                             */
                            let mut tags = tags;
                            if tags.is_empty() {
                                tags.extend(c.tags.iter().filter(|t| is_tunnel_tag(t)).cloned());
                            }

                            let mut replacement = self.start_conversation(&datagram, tags, direction, Some(c));

                            continue_rdp_udp_transport(c, &mut replacement, &datagram, identified);

                            // A handshake in a conversation that no report cycle has seen would be lost with it.
                            if c.datagrams_count == c.datagrams_count_incremental {
                                let mut vpn = std::mem::take(&mut c.vpn);
                                vpn.observe(&datagram.payload, datagram.source_address, datagram.source_port);
                                replacement.vpn = vpn;
                            }

                            *c = replacement;
                        } else {
                            let mut timer = Timer::new();
                            add_datagram(c, &datagram, tags);

                            timer.stop();
                            record_timer(
                                timer.elapsed_microseconds(),
                                "tables.udp.conversations.timer.register_existing",
                                &self.metrics
                            );
                        }
                    },
                    None => {
                        let mut conversation = self.start_conversation(&datagram, tags, direction, None);

                        if !identified {
                            match self.rdp_udp_paused.lock() {
                                Ok(mut paused) => {
                                    if let Some(transport) = paused.resume(&datagram.session_key, datagram.timestamp) {
                                        resume_rdp_udp_transport(transport, &mut conversation, &datagram);
                                    }
                                },
                                Err(e) => error!("Could not acquire paused RDP UDP transports mutex: {}", e)
                            }
                        }

                        conversations.insert(datagram.session_key.clone(), conversation);
                    }
                }
            }
            Err(e) => {
                error!("Could not acquire UDP conversations table mutex: {}", e);
            }
        }
    }

    fn start_conversation(&self,
                          datagram: &Datagram,
                          tags: HashSet<L7Tag>,
                          from_protocol: Option<TrafficDirection>,
                          predecessor: Option<&UdpConversation>) -> UdpConversation {
        let mut timer = Timer::new();

        let (direction, confirmed) = match self.tunnel_orientations.lock() {
            Ok(tunnels) => start_direction(datagram, from_protocol, &tunnels, predecessor),
            Err(e) => {
                error!("Could not acquire UDP tunnel orientations mutex: {}", e);
                start_direction(datagram, from_protocol, &TunnelOrientations::default(), predecessor)
            }
        };

        let conversation = new_conversation(datagram, tags, direction, confirmed);

        timer.stop();
        record_timer(
            timer.elapsed_microseconds(),
            "tables.udp.conversations.timer.register_new",
            &self.metrics
        );

        conversation
    }

    pub fn process_report(&self) {
        match self.conversations.lock() {
            Ok(mut conversations) => {
                // Set end time and state in all expired conversations.
                for c in conversations.values_mut() {
                    if Utc::now() - c.most_recent_segment_time >
                        Duration::try_seconds(60).unwrap() {

                        c.end_time = Some(c.most_recent_segment_time);
                        c.state = UdpConversationState::Closed;
                    }
                }

                match self.tunnel_orientations.lock() {
                    Ok(tunnels) => tunnels.apply(&mut conversations),
                    Err(e) => error!("Could not acquire UDP tunnel orientations mutex: {}", e)
                }

                // Scan session payloads and tag. (Sets STUN/RTP/etc tags and applies
                // the commands of the taggers.)
                let mut timer = Timer::new();
                tag_udp_sessions(&mut conversations, self.ethernet_bus.clone(), self.metrics.clone());
                timer.stop();
                record_timer(
                    timer.elapsed_microseconds(),
                    "tables.tcp.timer.sessions.tagging",
                    &self.metrics
                );

                // Further orientation where possible.
                for c in conversations.values_mut() {
                    orient_webrtc(c);
                }

                match self.tunnel_orientations.lock() {
                    Ok(mut tunnels) => tunnels.learn(&conversations, Utc::now()),
                    Err(e) => error!("Could not acquire UDP tunnel orientations mutex: {}", e)
                }

                // Generate JSON.
                let mut timer = Timer::new();
                let report = match serde_json::to_string(&udp_conversations_report::generate(&conversations)) {
                    Ok(report) => report,
                    Err(e) => {
                        error!("Could not serialize UDP conversations report: {}", e);
                        return;
                    }
                };
                timer.stop();
                record_timer(
                    timer.elapsed_microseconds(),
                    "tables.udp.timer.report_generation",
                    &self.metrics
                );

                // Send report.
                self.reports.submit("udp/conversations", report);

                match self.rdp_udp_paused.lock() {
                    Ok(mut paused) => {
                        for (sockets, c) in conversations.iter_mut() {
                            if c.state == UdpConversationState::Closed && let Some(transport) = c.rdp_udp.take() {
                                paused.pause(sockets.clone(), transport, c.most_recent_segment_time);
                            }
                        }

                        paused.expire(Utc::now());

                        let dropped = paused.take_dropped();
                        if dropped > 0 {
                            warn!("Table of paused RDP UDP transports was full. Did not keep <{}>.", dropped);
                        }
                    },
                    Err(e) => error!("Could not acquire paused RDP UDP transports mutex: {}", e)
                }

                // Delete all closed conversations.
                conversations.retain(|_key, c| c.state != UdpConversationState::Closed);
                // Reset all incremental counters.
                incremental_counter_sweep(&mut conversations);
            },
            Err(e) => {
                error!("Could not acquire UDP conversations table mutex for report \
                    generation and maintenance: {}", e);
            }
        }
    }

    pub fn calculate_metrics(&self) {
        let tunnel_orientations_size: i128 = match self.tunnel_orientations.lock() {
            Ok(o) => o.tunnels.len() as i128,
            Err(e) => {
                error!("Could not acquire mutex to calculate UDP tunnel orientations size: {}", e);

                -1
            }
        };

        let rdp_udp_paused_size: i128 = match self.rdp_udp_paused.lock() {
            Ok(p) => p.len() as i128,
            Err(e) => {
                error!("Could not acquire mutex to calculate paused RDP UDP transports size: {}", e);

                -1
            }
        };

        let conversations_size: i128 = match self.conversations.lock() {
            Ok(c) => c.len() as i128,
            Err(e) => {
                error!("Could not acquire mutex to calculate UDP conversation table size: {}", e);

                -1
            }
        };

        match self.metrics.lock() {
            Ok(mut metrics) => {
                metrics.set_gauge("tables.udp.conversations.size", conversations_size);
                metrics.set_gauge("tables.udp.tunnel_orientations.size", tunnel_orientations_size);
                metrics.set_gauge("tables.udp.rdp_udp_paused.size", rdp_udp_paused_size);
            },
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }
    }

}

/*
 * An idle RDP UDP transport pauses for longer than a conversation lasts, so it goes on in the conversation that
 * replaces its own. Not when the datagram starts another transport or was identified as another protocol.
 */
fn continue_rdp_udp_transport(stale: &mut UdpConversation,
                              replacement: &mut UdpConversation,
                              datagram: &Datagram,
                              identified: bool) {
    if identified {
        return;
    }

    if let Some(transport) = stale.rdp_udp.take() {
        resume_rdp_udp_transport(transport, replacement, datagram);
    }
}

// The datagram decides: it can start another transport on the same sockets.
fn resume_rdp_udp_transport(transport: Box<RdpUdpTransportState>, conversation: &mut UdpConversation, datagram: &Datagram) {
    let mut state = Some(transport);
    rdp_udp_tagger::observe(&mut state, datagram, conversation.start_time);
    conversation.rdp_udp = state;
}

fn is_tunnel_tag(tag: &L7Tag) -> bool {
    matches!(tag, L7Tag::WireGuard | L7Tag::OpenVPN | L7Tag::Teredo)
}

// Tagged as a tunnel and as nothing else: a tunnel tag next to another protocol is not trusted.
fn is_tunnel(c: &UdpConversation) -> bool {
    !c.tags.is_empty() && c.tags.iter().all(is_tunnel_tag)
}

fn incremental_counter_sweep(sessions: &mut MutexGuard<HashMap<L4Key, UdpConversation>>) {
    for session in sessions.values_mut() {
        session.datagrams_count_incremental = 0;
        session.bytes_count_rx_incremental = 0;
        session.bytes_count_tx_incremental = 0;
    }
}

fn push_bounded(q: &mut VecDeque<Vec<u8>>, payload: Vec<u8>) {
    // Current size.
    let size: usize = q.iter().map(|v| v.len()).sum();

    // If already full, exit.
    if size >= MAX_BYTES_PER_DIRECTION {
        return;
    }

    // If this datagram would exceed the maximum size, exit.
    if size + payload.len() > MAX_BYTES_PER_DIRECTION {
        return;
    }

    q.push_back(payload);
}

fn push_recent(q: &mut VecDeque<Vec<u8>>, payload: Vec<u8>) {
    q.push_back(payload);
    while q.len() > RECENT_RING_MAX_DATAGRAMS {
        q.pop_front();
    }
}

// Orient a WebRTC/media conversation so the meaningful endpoint is the source.
fn orient_webrtc(c: &mut UdpConversation) {
    // Only apply to WebRTC/media flows.
    if !c.tags.contains(&L7Tag::STUN) {
        return;
    }

    let total = c.bytes_count_tx + c.bytes_count_rx;

    // Level 1: Decisive byte imbalance. Heavy sender is source.
    if total >= ORIENT_BY_BYTES_MIN_TOTAL {
        // Bytes the current destination sent.
        let dest_sent = c.bytes_count_rx;
        // Bytes the current source sent.
        let src_sent = c.bytes_count_tx;
        let threshold = (total as f64) * ORIENT_BY_BYTES_MAJORITY;

        if (dest_sent as f64) >= threshold {
            // Destination is the heavy sender. Make it the source.
            TaggerCommand::OrientClientTo {
                address: c.destination_address,
                port: c.destination_port,
            }.apply(c);
            return;
        }
        if (src_sent as f64) >= threshold {
            // Source is already the heavy sender.
            return;
        }

        // Balanced despite volume. Fall through to heuristics.
    }

    // Level 2: site-local as source (internal asset) when there is a clear split.
    let src_local = is_site_local(c.source_address);
    let dst_local = is_site_local(c.destination_address);
    match (src_local, dst_local) {
        (true, false) => return, // Source is already the internal side.
        (false, true) => {
            TaggerCommand::OrientClientTo {
                address: c.destination_address,
                port: c.destination_port,
            }.apply(c);
            return;
        }
        _ => {} // Both or neither site-local. Fall through to Level 3
    }

    // Level 3: Canonical (lower endpoint as source)
    let src = (c.source_address, c.source_port);
    let dst = (c.destination_address, c.destination_port);
    if dst < src {
        TaggerCommand::OrientClientTo {
            address: c.destination_address,
            port: c.destination_port,
        }.apply(c);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::protocols::detection::taggers::network_protocols::wireguard_tagger;
    use crate::state::tables::vpn_table::VpnTunnelRecord;

    const CLIENT: (&str, u16) = ("192.168.1.10", 51820);
    const SERVER: (&str, u16) = ("203.0.113.5", 443);

    fn datagram(from: (&str, u16), to: (&str, u16), at: DateTime<Utc>) -> Datagram {
        datagram_with(from, to, at, vec![0xAB; 40])
    }

    fn datagram_with(from: (&str, u16), to: (&str, u16), at: DateTime<Utc>, payload: Vec<u8>) -> Datagram {
        let (source_address, destination_address): (IpAddr, IpAddr) = (from.0.parse().unwrap(), to.0.parse().unwrap());

        Datagram {
            session_key: L4Key::new(source_address, from.1, destination_address, to.1),
            source_mac: Some(format!("AA:AA:AA:AA:AA:{:02}", from.1 % 100)),
            destination_mac: Some(format!("AA:AA:AA:AA:AA:{:02}", to.1 % 100)),
            source_address,
            destination_address,
            source_port: from.1,
            destination_port: to.1,
            payload,
            size: 82,
            timestamp: at,
            tags: Mutex::new(HashSet::new())
        }
    }

    fn rdp_udp_syn() -> Vec<u8> {
        let mut m = vec![0u8; 1232];
        m[..16].copy_from_slice(&[0xff, 0xff, 0xff, 0xff, 0x00, 0x40, 0x00, 0x01, 0, 0, 0, 0x42, 0x04, 0xd0, 0x04, 0xd0]);
        m
    }

    fn rdp_udp_syn_ack() -> Vec<u8> {
        let mut m = vec![0u8; 1232];
        m[..16].copy_from_slice(&[0, 0, 0, 0x42, 0x00, 0x40, 0x00, 0x05, 0, 0, 0, 0x07, 0x04, 0xd0, 0x04, 0xd0]);
        m
    }

    #[test]
    fn rdp_udp_transport_continues_in_the_next_conversation() {
        let (client, server) = (("10.0.0.5", 50123), ("10.0.0.9", 3389));
        let start = Utc::now();

        let syn = datagram_with(client, server, start, rdp_udp_syn());
        let mut c = new_conversation(&syn, HashSet::new(), TrafficDirection::ClientToServer, false);
        add_datagram(&mut c, &datagram_with(server, client, start, rdp_udp_syn_ack()), HashSet::new());
        add_datagram(&mut c, &datagram_with(client, server, start, vec![1; 60]), HashSet::new());

        // A keepalive of the server after a pause.
        let later = start + Duration::seconds(16);
        let keepalive = datagram_with(server, client, later, vec![2; 20]);
        let mut replacement = new_conversation(&keepalive, HashSet::new(), keepalive.determine_direction(&c), false);
        assert!(replacement.rdp_udp.is_none());

        continue_rdp_udp_transport(&mut c, &mut replacement, &keepalive, false);

        let transport = rdp_udp_tagger::tag(&replacement).unwrap();
        assert_eq!(transport.established_at, start);
        assert_eq!(transport.most_recent_segment_time, later);
        assert_eq!(transport.bytes_count, 4 * 82);
        assert_eq!(transport.handshake.to_string(), "Completed");
        assert_eq!(transport.mode.unwrap().to_string(), "Reliable");
        assert_eq!((transport.source_address.to_string(), transport.source_port), ("10.0.0.5".to_string(), 50123));
        assert_eq!((transport.destination_address.to_string(), transport.destination_port), ("10.0.0.9".to_string(), 3389));
    }

    #[test]
    fn rdp_udp_transport_ends_with_another_protocol_or_another_handshake() {
        let (client, server) = (("10.0.0.5", 50123), ("10.0.0.9", 3389));
        let start = Utc::now();
        let later = start + Duration::seconds(16);

        let syn = datagram_with(client, server, start, rdp_udp_syn());

        let mut c = new_conversation(&syn, HashSet::new(), TrafficDirection::ClientToServer, false);
        let other = datagram_with(client, server, later, vec![3; 40]);
        let mut replacement = new_conversation(&other, HashSet::new(), TrafficDirection::ClientToServer, false);
        continue_rdp_udp_transport(&mut c, &mut replacement, &other, true);
        assert!(replacement.rdp_udp.is_none());

        let mut c = new_conversation(&syn, HashSet::new(), TrafficDirection::ClientToServer, false);
        let mut next_syn = rdp_udp_syn();
        next_syn[11] = 0x43;
        let next_syn = datagram_with(client, server, later, next_syn);
        let mut replacement = new_conversation(&next_syn, HashSet::new(), TrafficDirection::ClientToServer, false);
        continue_rdp_udp_transport(&mut c, &mut replacement, &next_syn, false);
        let transport = rdp_udp_tagger::tag(&replacement).unwrap();
        assert_eq!(transport.established_at, later);
        assert_eq!(transport.bytes_count, 82);
        assert_eq!(transport.handshake.to_string(), "Unanswered");

        // The same request again after a pause is still the first transport.
        let mut c = new_conversation(&syn, HashSet::new(), TrafficDirection::ClientToServer, false);
        let again = datagram_with(client, server, later, rdp_udp_syn());
        let mut replacement = new_conversation(&again, HashSet::new(), TrafficDirection::ClientToServer, false);
        continue_rdp_udp_transport(&mut c, &mut replacement, &again, false);
        let transport = rdp_udp_tagger::tag(&replacement).unwrap();
        assert_eq!(transport.established_at, start);
        assert_eq!(transport.bytes_count, 2 * 82);
    }

    #[test]
    fn rdp_udp_transport_resumes_in_a_conversation_the_server_starts() {
        let (client, server) = (("10.0.0.5", 50123), ("10.0.0.9", 3389));
        let start = Utc::now();

        let syn = datagram_with(client, server, start, rdp_udp_syn());
        let mut c = new_conversation(&syn, HashSet::new(), TrafficDirection::ClientToServer, false);
        add_datagram(&mut c, &datagram_with(server, client, start, rdp_udp_syn_ack()), HashSet::new());

        let mut paused = PausedRdpUdpTransports::default();
        paused.pause(syn.session_key.clone(), c.rdp_udp.take().unwrap(), c.most_recent_segment_time);

        let later = start + Duration::seconds(64);
        let keepalive = datagram_with(server, client, later, vec![2; 20]);
        assert_eq!(keepalive.session_key, syn.session_key);

        let mut next = new_conversation(&keepalive, HashSet::new(), TrafficDirection::ClientToServer, false);
        resume_rdp_udp_transport(paused.resume(&keepalive.session_key, later).unwrap(), &mut next, &keepalive);

        let transport = rdp_udp_tagger::tag(&next).unwrap();
        assert_eq!(transport.established_at, start);
        assert_eq!(transport.bytes_count, 3 * 82);
        assert_eq!(transport.handshake.to_string(), "Completed");
        assert_eq!((transport.source_port, transport.destination_port), (50123, 3389));
        assert_eq!(transport.terminated_at, None);
    }

    #[test]
    fn rdp_udp_transport_of_a_conversation_the_server_started() {
        let (client, server) = (("10.0.0.5", 50123), ("10.0.0.9", 3389));
        let start = Utc::now();

        // The request was not captured, so the server looks like the client of the conversation.
        let syn_ack = datagram_with(server, client, start, rdp_udp_syn_ack());
        let mut c = new_conversation(&syn_ack, HashSet::new(), TrafficDirection::ClientToServer, false);
        assert_eq!(c.source_port, 3389);

        let transport = rdp_udp_tagger::tag(&c).unwrap();
        assert_eq!((transport.source_port, transport.destination_port), (50123, 3389));
        assert_eq!(transport.source_mac.as_deref(), Some("AA:AA:AA:AA:AA:23"));
        assert_eq!(transport.handshake.to_string(), "NotObserved");
        assert!(transport.mode.is_none());

        TaggerCommand::OrientClientTo { address: transport.source_address, port: transport.source_port }.apply(&mut c);
        assert_eq!(c.source_port, 50123);
        assert_eq!(rdp_udp_tagger::tag(&c).unwrap().source_port, 50123);
    }

    fn initiation(sender_index: u32) -> Vec<u8> {
        let mut m = vec![0u8; 148];
        m[0] = 1;
        m[4..8].copy_from_slice(&sender_index.to_le_bytes());
        m
    }

    fn response(sender_index: u32, receiver_index: u32) -> Vec<u8> {
        let mut m = vec![0u8; 92];
        m[0] = 2;
        m[4..8].copy_from_slice(&sender_index.to_le_bytes());
        m[8..12].copy_from_slice(&receiver_index.to_le_bytes());
        m
    }

    fn transport(receiver_index: u32, counter: u64) -> Vec<u8> {
        let mut m = vec![0u8; 32];
        m[0] = 4;
        m[4..8].copy_from_slice(&receiver_index.to_le_bytes());
        m[8..16].copy_from_slice(&counter.to_le_bytes());
        m
    }

    fn tunnel(d: &Datagram, direction: TrafficDirection, confirmed: bool) -> UdpConversation {
        new_conversation(d, HashSet::from([L7Tag::WireGuard]), direction, confirmed)
    }

    fn is_client(c: &UdpConversation, endpoint: (&str, u16)) -> bool {
        c.source_address == endpoint.0.parse::<IpAddr>().unwrap() && c.source_port == endpoint.1
    }

    // A report cycle without taggers.
    fn cycle(tunnels: &mut TunnelOrientations, conversations: &mut HashMap<L4Key, UdpConversation>, now: DateTime<Utc>) {
        tunnels.apply(conversations);
        tunnels.learn(conversations, now);
    }

    /*
     * The table and a report cycle with the WireGuard tagger, the tunnel orientations and the record
     * of the VPN table, for one pair of endpoints.
     */
    struct Wire {
        conversations: HashMap<L4Key, UdpConversation>,
        tunnels: TunnelOrientations,
        record: Option<VpnTunnelRecord>,
        now: DateTime<Utc>
    }

    impl Wire {
        fn new() -> Self {
            Self { conversations: HashMap::new(), tunnels: TunnelOrientations::default(), record: None, now: Utc::now() }
        }

        fn send(&mut self, from: (&str, u16), to: (&str, u16), payload: Vec<u8>) {
            let d = datagram_with(from, to, self.now, payload);

            match self.conversations.get_mut(&d.session_key) {
                Some(c) if c.most_recent_segment_time < self.now - Duration::seconds(3) => {
                    let mut tags = HashSet::new();
                    tags.extend(c.tags.iter().filter(|t| is_tunnel_tag(t)).cloned());

                    let (direction, confirmed) = start_direction(&d, None, &self.tunnels, Some(c));
                    let mut replacement = new_conversation(&d, tags, direction, confirmed);
                    if c.datagrams_count == c.datagrams_count_incremental {
                        let mut vpn = std::mem::take(&mut c.vpn);
                        vpn.observe(&d.payload, d.source_address, d.source_port);
                        replacement.vpn = vpn;
                    }
                    *c = replacement;
                },
                Some(c) => add_datagram(c, &d, HashSet::new()),
                None => {
                    let (direction, confirmed) = start_direction(&d, None, &self.tunnels, None);
                    self.conversations.insert(d.session_key.clone(), new_conversation(&d, HashSet::new(), direction, confirmed));
                }
            }
        }

        fn wait(&mut self, seconds: i64) {
            self.now = self.now + Duration::seconds(seconds);
        }

        fn report(&mut self) {
            self.tunnels.apply(&mut self.conversations);

            for c in self.conversations.values_mut() {
                if let Some((tunnel, commands)) = wireguard_tagger::tag_udp(c) {
                    c.tags.insert(L7Tag::WireGuard);
                    for command in commands {
                        command.apply(c);
                    }

                    match self.record.as_mut() {
                        Some(record) => record.merge(&tunnel),
                        None => self.record = Some(VpnTunnelRecord::new(&tunnel))
                    }
                }
            }

            self.tunnels.learn(&self.conversations, self.now);

            let now = self.now;
            self.conversations.retain(|_, c| now - c.most_recent_segment_time <= Duration::seconds(60));
            for c in self.conversations.values_mut() {
                c.datagrams_count_incremental = 0;
            }
        }

        fn conversation(&self) -> &UdpConversation {
            self.conversations.values().next().unwrap()
        }

        // The client of the conversation, the tunnel orientation and the VPN table record, and if each is confirmed.
        fn clients(&self) -> [(IpAddr, bool); 3] {
            let c = self.conversation();
            let o = self.tunnels.tunnels.values().next().unwrap();
            let r = self.record.as_ref().unwrap();

            [(c.source_address, c.orientation_confirmed), (o.client_address, o.confirmed), (r.source_address, r.client_confirmed)]
        }

        fn all(&self, endpoint: (&str, u16), confirmed: bool) -> bool {
            self.clients().iter().all(|c| *c == (endpoint.0.parse::<IpAddr>().unwrap(), confirmed))
        }
    }

    #[test]
    fn sender_of_first_datagram_is_client_without_other_knowledge() {
        let d = datagram(CLIENT, SERVER, Utc::now());
        let (direction, confirmed) = start_direction(&d, None, &TunnelOrientations::default(), None);

        assert_eq!(direction, TrafficDirection::ClientToServer);
        assert!(!confirmed);
    }

    #[test]
    fn conversation_started_by_server_has_receiver_as_client() {
        let d = datagram(SERVER, CLIENT, Utc::now());
        let c = new_conversation(&d, HashSet::new(), TrafficDirection::ServerToClient, false);

        assert!(is_client(&c, CLIENT));
        assert_eq!(c.source_mac, d.destination_mac);
        assert_eq!(c.destination_mac, d.source_mac);
        assert_eq!((c.bytes_count_tx, c.bytes_count_rx), (0, 82));
        assert_eq!((c.bytes_count_tx_incremental, c.bytes_count_rx_incremental), (0, 82));
        assert!(c.datagrams_client_to_server.is_empty());
        assert_eq!(c.datagrams_server_to_client.len(), 1);
    }

    #[test]
    fn replacement_keeps_client_of_predecessor() {
        let now = Utc::now();
        let predecessor = new_conversation(
            &datagram(CLIENT, SERVER, now), HashSet::new(), TrafficDirection::ClientToServer, false
        );

        let late_reply = datagram(SERVER, CLIENT, now + Duration::seconds(5));
        let (direction, _) = start_direction(&late_reply, None, &TunnelOrientations::default(), Some(&predecessor));
        assert_eq!(direction, TrafficDirection::ServerToClient);

        let next_request = datagram(CLIENT, SERVER, now + Duration::seconds(5));
        let (direction, _) = start_direction(&next_request, None, &TunnelOrientations::default(), Some(&predecessor));
        assert_eq!(direction, TrafficDirection::ClientToServer);
    }

    #[test]
    fn replacement_keeps_confirmation_of_predecessor_without_tunnel_memory() {
        let now = Utc::now();
        let predecessor = tunnel(&datagram(CLIENT, SERVER, now), TrafficDirection::ClientToServer, true);

        let (direction, confirmed) = start_direction(
            &datagram(SERVER, CLIENT, now + Duration::seconds(5)), None, &TunnelOrientations::default(), Some(&predecessor)
        );

        assert_eq!(direction, TrafficDirection::ServerToClient);
        assert!(confirmed);
    }

    #[test]
    fn protocol_direction_wins_over_predecessor_and_tunnel() {
        let now = Utc::now();
        let d = datagram(CLIENT, SERVER, now);
        let mut conversations = HashMap::from([
            (d.session_key.clone(), tunnel(&d, TrafficDirection::ClientToServer, true))
        ]);
        let mut tunnels = TunnelOrientations::default();
        cycle(&mut tunnels, &mut conversations, now);

        let predecessor = conversations.get(&d.session_key);
        let (direction, confirmed) = start_direction(
            &datagram(CLIENT, SERVER, now), Some(TrafficDirection::ServerToClient), &tunnels, predecessor
        );

        assert_eq!(direction, TrafficDirection::ServerToClient);
        assert!(!confirmed);
    }

    #[test]
    fn tunnel_keeps_first_client_across_conversations() {
        let now = Utc::now();
        let mut tunnels = TunnelOrientations::default();

        // Mid-tunnel traffic, first seen from the server.
        let first = datagram(SERVER, CLIENT, now);
        let mut conversations = HashMap::from([
            (first.session_key.clone(), tunnel(&first, TrafficDirection::ClientToServer, false))
        ]);
        cycle(&mut tunnels, &mut conversations, now);
        assert!(is_client(&conversations[&first.session_key], SERVER));

        // The other peer starts the next conversation long after the first one is gone.
        let second = datagram(CLIENT, SERVER, now + Duration::minutes(5));
        let (direction, confirmed) = start_direction(&second, None, &tunnels, None);
        assert_eq!(direction, TrafficDirection::ServerToClient);
        assert!(!confirmed);
    }

    #[test]
    fn unconfirmed_tunnel_follows_a_conversation_the_tagger_turned() {
        let now = Utc::now();
        let mut tunnels = TunnelOrientations::default();

        let first = datagram(SERVER, CLIENT, now);
        let key = first.session_key.clone();
        let mut conversations = HashMap::from([(key.clone(), tunnel(&first, TrafficDirection::ClientToServer, false))]);
        cycle(&mut tunnels, &mut conversations, now);

        tunnels.apply(&mut conversations);
        let c = conversations.get_mut(&key).unwrap();
        TaggerCommand::OrientClientTo { address: CLIENT.0.parse().unwrap(), port: CLIENT.1 }.apply(c);
        tunnels.learn(&conversations, now);

        let (direction, confirmed) = start_direction(&datagram(SERVER, CLIENT, now), None, &tunnels, None);
        assert_eq!(direction, TrafficDirection::ServerToClient);
        assert!(!confirmed);
    }

    #[test]
    fn confirmed_tunnel_client_does_not_change_again() {
        let now = Utc::now();
        let mut tunnels = TunnelOrientations::default();

        let first = datagram(CLIENT, SERVER, now);
        let key = first.session_key.clone();
        let mut conversations = HashMap::from([(key.clone(), tunnel(&first, TrafficDirection::ClientToServer, true))]);
        cycle(&mut tunnels, &mut conversations, now);

        // A conversation of the same tunnel that claims the other peer.
        conversations.insert(key.clone(), tunnel(&datagram(SERVER, CLIENT, now), TrafficDirection::ClientToServer, true));
        cycle(&mut tunnels, &mut conversations, now);

        assert!(is_client(&conversations[&key], CLIENT));
        assert!(conversations[&key].orientation_confirmed);
    }

    #[test]
    fn conversations_without_tunnel_tag_are_not_remembered() {
        let now = Utc::now();
        let d = datagram(CLIENT, SERVER, now);
        let mut conversations = HashMap::from([
            (d.session_key.clone(), new_conversation(&d, HashSet::from([L7Tag::STUN]), TrafficDirection::ClientToServer, false))
        ]);

        let mut tunnels = TunnelOrientations::default();
        cycle(&mut tunnels, &mut conversations, now);

        assert!(tunnels.tunnels.is_empty());
    }

    #[test]
    fn tunnel_tag_next_to_another_protocol_is_neither_turned_nor_remembered() {
        let now = Utc::now();
        let mut tunnels = TunnelOrientations::default();

        // A datagram that looked like a tunnel pinned the server of an NTP pair as its client.
        let forged = datagram(SERVER, CLIENT, now);
        let key = forged.session_key.clone();
        let mut conversations = HashMap::from([(key.clone(), tunnel(&forged, TrafficDirection::ClientToServer, false))]);
        cycle(&mut tunnels, &mut conversations, now);

        let later = now + Duration::minutes(15);
        let ntp = new_conversation(
            &datagram(CLIENT, SERVER, later), HashSet::from([L7Tag::NTP, L7Tag::WireGuard]), TrafficDirection::ClientToServer, false
        );
        conversations.insert(key.clone(), ntp);
        cycle(&mut tunnels, &mut conversations, later);

        assert!(is_client(&conversations[&key], CLIENT));
        assert!(tunnels.tunnels[&key].last_seen < later);
    }

    #[test]
    fn tunnel_client_is_forgotten_after_retention() {
        let now = Utc::now();
        let d = datagram(CLIENT, SERVER, now);
        let mut conversations = HashMap::from([(d.session_key.clone(), tunnel(&d, TrafficDirection::ClientToServer, true))]);

        let mut tunnels = TunnelOrientations::default();
        cycle(&mut tunnels, &mut conversations, now);
        conversations.clear();

        cycle(&mut tunnels, &mut conversations, now + Duration::minutes(TUNNEL_ORIENTATION_RETENTION_MINUTES - 1));
        assert_eq!(tunnels.tunnels.len(), 1);

        cycle(&mut tunnels, &mut conversations, now + Duration::minutes(TUNNEL_ORIENTATION_RETENTION_MINUTES + 1));
        assert!(tunnels.tunnels.is_empty());
    }

    #[test]
    fn full_tunnel_memory_drops_the_longest_unused_unconfirmed_first() {
        let now = Utc::now();
        let mut tunnels = TunnelOrientations::default();
        let filler = |n: usize| -> L4Key {
            let address: IpAddr = format!("10.{}.{}.1", n / 256, n % 256).parse().unwrap();
            L4Key::new(address, 1, address, 2)
        };

        // The first half is confirmed and older than the unconfirmed second half.
        for n in 0..MAX_TUNNEL_ORIENTATIONS {
            let address: IpAddr = "10.0.0.1".parse().unwrap();
            let confirmed = n < MAX_TUNNEL_ORIENTATIONS / 2;
            tunnels.tunnels.insert(filler(n), TunnelOrientation {
                client_address: address, client_port: 1, confirmed,
                last_seen: now - Duration::seconds(if confirmed { 600 } else { 300 - (n % 300) as i64 })
            });
        }

        // A new tunnel is not taken while the memory is full, but the cycle makes room.
        let d = datagram(CLIENT, SERVER, now);
        let mut conversations = HashMap::from([(d.session_key.clone(), tunnel(&d, TrafficDirection::ClientToServer, false))]);
        cycle(&mut tunnels, &mut conversations, now);
        assert!(tunnels.direction_of(&d).is_none());
        assert_eq!(tunnels.tunnels.len(), TUNNEL_ORIENTATIONS_AFTER_EVICTION);

        // Only unconfirmed tunnels had to go, although the confirmed ones are older.
        assert!((0..MAX_TUNNEL_ORIENTATIONS / 2).all(|n| tunnels.tunnels.contains_key(&filler(n))));

        cycle(&mut tunnels, &mut conversations, now);
        assert!(tunnels.direction_of(&d).is_some());
    }

    #[test]
    fn unanswered_handshake_confirms_nothing() {
        let mut wire = Wire::new();

        // Anyone can send an initiation to any address.
        wire.send(SERVER, CLIENT, initiation(7));
        wire.report();

        assert!(wire.all(SERVER, false));
        assert!(wire.conversation().tags.contains(&L7Tag::WireGuard));
    }

    #[test]
    fn response_with_another_index_confirms_nothing() {
        let mut wire = Wire::new();

        wire.send(CLIENT, SERVER, initiation(7));
        wire.send(SERVER, CLIENT, response(9, 8));
        wire.report();

        assert!(wire.all(CLIENT, false));
    }

    #[test]
    fn answered_handshake_overrides_an_unanswered_one_and_stays() {
        let mut wire = Wire::new();

        // An initiation in the name of the server, before the first real handshake is seen.
        wire.send(SERVER, CLIENT, initiation(7));
        wire.report();
        assert!(wire.all(SERVER, false));

        // The real handshake, in a conversation that replaces the first.
        wire.wait(10);
        wire.send(CLIENT, SERVER, initiation(21));
        wire.send(SERVER, CLIENT, response(22, 21));
        wire.report();
        assert!(wire.all(CLIENT, true));

        // A later handshake the server starts, and the server sending first after silence.
        wire.wait(10);
        wire.send(SERVER, CLIENT, initiation(31));
        wire.send(CLIENT, SERVER, response(32, 31));
        wire.report();
        assert!(wire.all(CLIENT, true));

        wire.wait(10);
        wire.send(SERVER, CLIENT, transport(32, 1));
        wire.report();
        assert!(wire.all(CLIENT, true));
    }

    #[test]
    fn mid_tunnel_traffic_keeps_its_first_client_until_an_answered_handshake() {
        let mut wire = Wire::new();

        wire.send(SERVER, CLIENT, transport(5, 100));
        wire.send(CLIENT, SERVER, transport(6, 100));
        wire.report();
        assert!(wire.all(SERVER, false));

        wire.wait(10);
        wire.send(CLIENT, SERVER, transport(6, 101));
        wire.report();
        assert!(wire.all(SERVER, false));

        wire.wait(10);
        wire.send(CLIENT, SERVER, initiation(21));
        wire.send(SERVER, CLIENT, response(22, 21));
        wire.report();
        assert!(wire.all(CLIENT, true));
    }

    #[test]
    fn handshake_survives_a_conversation_replaced_before_its_first_report() {
        let mut wire = Wire::new();

        wire.send(CLIENT, SERVER, initiation(21));
        wire.send(SERVER, CLIENT, response(22, 21));
        wire.wait(4);
        wire.send(SERVER, CLIENT, transport(21, 0));
        wire.send(CLIENT, SERVER, transport(22, 0));
        wire.report();

        assert!(wire.all(CLIENT, true));
    }

    #[test]
    fn conversation_resumed_by_the_server_after_it_was_removed_keeps_the_client() {
        let mut wire = Wire::new();

        wire.send(CLIENT, SERVER, initiation(21));
        wire.send(SERVER, CLIENT, response(22, 21));
        wire.report();

        // Closed and removed, the record of the VPN table gone, the tunnel orientation still kept.
        wire.wait(15 * 60);
        wire.report();
        assert!(wire.conversations.is_empty());
        wire.record = None;

        wire.send(SERVER, CLIENT, transport(21, 50));
        wire.send(SERVER, CLIENT, transport(21, 51));
        wire.report();
        assert!(wire.all(CLIENT, true));
    }
}
