use std::{sync::{Arc}};
use std::collections::{HashMap, HashSet};
use std::net::IpAddr;
use std::sync::{Mutex, MutexGuard};
use std::sync::atomic::{AtomicU64, Ordering};
use chrono::{DateTime, Duration, Utc};
use log::{debug, error, trace, warn};
use strum_macros::Display;
use crate::protocols::detection::l7_tagger::{L7Tag, tag_tcp_sessions, TcpTaggingFingerprint};
use crate::wired::packets::{TcpSegment};
use crate::state::tables::tcp_stream::TcpStream;
use crate::state::tables::tcp_sequence::TcpSequence;
use crate::state::tables::tcp_table::TcpSessionState::{ClosedFin, ClosedRst, ClosedTimeout, Established, FinWait1, FinWait2, Refused, SynReceived, SynSent};
use crate::protocols::parsers::l4_key::L4Key;
use crate::wired::traffic_direction::TrafficDirection;
use crate::helpers::timer::{record_timer, Timer};
use crate::link::leaderlink::Leaderlink;
use crate::link::reports::{tcp_probes_report, tcp_sessions_report};
use crate::messagebus::bus::Bus;
use crate::metrics::Metrics;

pub struct TcpTable {
    leaderlink: Arc<Mutex<Leaderlink>>,
    ethernet_bus: Arc<Bus>,
    metrics: Arc<Mutex<Metrics>>,
    sessions: Mutex<HashMap<L4Key, TcpSession>>,
    probes: Mutex<HashMap<TcpProbeKey, TcpProbe>>,
    probe_triples: Mutex<HashMap<TcpProbeTriple, DateTime<Utc>>>,
    probe_replies: Mutex<HashMap<TcpProbeTriple, TcpProbeReply>>,
    probes_dropped: AtomicU64,
    // Handshake outcomes observed since the last report. Start over with every report.
    syn_retransmissions: AtomicU64,
    sessions_refused: AtomicU64,
    reassembly_buffer_size: i32,
    session_timeout_seconds: i32,
    handshake_timeout_seconds: i32
}

// Default for `protocols.tcp.handshake_timeout_seconds`. Real stacks stop retransmitting a SYN after ~1 minute.
pub const DEFAULT_HANDSHAKE_TIMEOUT_SECONDS: i32 = 60;

// Upper bound of distinct probe shapes held between two reports. A stealth scan of every port produces one
// shape per port, so this caps memory and report size under a flood. Overflow is counted in a metric.
pub const MAX_PROBES: usize = 25_000;

/*
 * A stateless TCP probe: A segment that does not belong to a known session and cannot be the start of one,
 * with a shape no real stack sends. These are what OS fingerprinting (nmap T2-T7) and stealth port scans
 * (NULL, FIN, Xmas, ACK scans) look like on the wire.
 */
#[derive(Debug, Clone, PartialEq, Eq, Hash)]
pub struct TcpProbeKey {
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub destination_port: u16,
    pub flag_syn: bool,
    pub flag_ack: bool,
    pub flag_fin: bool,
    pub flag_rst: bool,
    pub flag_psh: bool,
    pub flag_urg: bool,
    pub flag_ece: bool,
    pub flag_cwr: bool,
    pub window_size: u16,
    pub maximum_segment_size: Option<u16>,
    pub window_scale_multiplier: Option<u8>,
    pub options: Vec<u8>,
    pub ip_ttl: u8,
    pub ip_tos: u8,
    pub ip_df: Option<bool>
}

#[derive(Debug, Clone)]
pub struct TcpProbe {
    pub packet_count: u64,
    pub first_seen: DateTime<Utc>,
    pub last_seen: DateTime<Utc>
}

/*
 * A closed port answers a stateless probe with a reset, which arrives for an unknown session like the probe did.
 * Resets are matched to the probes they answer by the (scanner, target, port) triple, which is remembered for a
 * short while after the probe. The node joins replies to probes, so a reply landing in the next report still counts.
 */
#[derive(Debug, Clone, PartialEq, Eq, Hash)]
pub struct TcpProbeTriple {
    pub source_address: IpAddr,
    pub destination_address: IpAddr,
    pub destination_port: u16
}

#[derive(Debug, Clone)]
pub struct TcpProbeReply {
    pub packet_count: u64,
    pub first_seen: DateTime<Utc>,
    pub last_seen: DateTime<Utc>
}

pub const PROBE_TRIPLE_MEMORY_SECONDS: i64 = 60;

#[derive(Debug)]
pub struct TcpSession {
    pub session_key: L4Key,
    pub state: TcpSessionState,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: IpAddr,
    pub source_port: u16,
    pub destination_address: IpAddr,
    pub destination_port: u16,
    pub start_time: DateTime<Utc>,
    pub end_time: Option<DateTime<Utc>>,
    pub most_recent_segment_time: DateTime<Utc>,
    pub segments_count: u64,
    pub segments_count_incremental: u64, // New segments since last report.
    pub bytes_count_rx: u64,
    pub bytes_count_tx: u64,
    pub bytes_count_rx_incremental: u64, // New bytes since last report.
    pub bytes_count_tx_incremental: u64, // New bytes since last report.
    pub stream_client_to_server: TcpStream,
    pub stream_server_to_client: TcpStream,
    pub sequence_client_to_server: TcpSequence,
    pub sequence_server_to_client: TcpSequence,
    pub syn_ip_ttl: u8,
    pub syn_ip_tos: u8,
    pub syn_ip_df: Option<bool>,
    pub syn_cwr: bool,
    pub syn_ece: bool,
    pub syn_window_size: u16,
    pub syn_maximum_segment_size: Option<u16>,
    pub syn_window_scale_multiplier: Option<u8>,
    pub syn_options: Vec<u8>,
    pub syn_options_truncated: bool,
    pub syn_ip_id: Option<u16>,
    pub syn_timestamp_value: Option<u32>,
    pub syn_timestamp_echo: Option<u32>,
    pub latest_client_timestamp_value: Option<u32>,
    pub latest_client_timestamp_time: Option<DateTime<Utc>>,
    pub latest_client_ip_id: Option<u16>,
    pub segments_count_client_to_server: u64,
    pub syn_ack: Option<TcpSynAck>,
    pub tags: HashSet<L7Tag>,
    /*
     * Session attributes as seen by the L7 taggers at the last tagging run. Used to decide
     * if attributes changed and a new tagging run is required.
     */
    pub tagging_fingerprint: Option<TcpTaggingFingerprint>
}

#[derive(Debug, Clone)]
pub struct TcpSynAck {
    pub ip_ttl: u8,
    pub ip_tos: u8,
    pub ip_df: Option<bool>,
    pub ip_id: Option<u16>,
    pub cwr: bool,
    pub ece: bool,
    pub window_size: u16,
    pub maximum_segment_size: Option<u16>,
    pub window_scale_multiplier: Option<u8>,
    pub options: Vec<u8>,
    pub options_truncated: bool,
    pub timestamp_value: Option<u32>,
    pub timestamp_echo: Option<u32>
}

impl TcpSynAck {
    pub fn from_segment(segment: &TcpSegment) -> Self {
        TcpSynAck {
            ip_ttl: segment.ip_ttl,
            ip_tos: segment.ip_tos,
            ip_df: segment.ip_df,
            ip_id: segment.ip_id,
            cwr: segment.flags.cwr,
            ece: segment.flags.ece,
            window_size: segment.window_size,
            maximum_segment_size: segment.maximum_segment_size,
            window_scale_multiplier: segment.window_scale_multiplier,
            options: segment.options.clone(),
            options_truncated: segment.options_truncated,
            timestamp_value: segment.timestamp_value,
            timestamp_echo: segment.timestamp_echo
        }
    }
}

impl TcpSession {

    pub fn bytes_count(&self) -> u64 {
        self.bytes_count_rx + self.bytes_count_tx
    }

    fn register_sequence_numbers(&mut self, segment: &TcpSegment) {
        let (sent, received) = match segment.determine_direction(self) {
            TrafficDirection::ClientToServer => {
                (&mut self.sequence_client_to_server, &mut self.sequence_server_to_client)
            },
            TrafficDirection::ServerToClient => {
                (&mut self.sequence_server_to_client, &mut self.sequence_client_to_server)
            }
        };

        sent.register(segment);

        if segment.flags.ack && !segment.flags.reset {
            received.acknowledged(segment.ack_number, segment.timestamp);
        }
    }

    fn has_ignored_reset(&self) -> bool {
        self.sequence_client_to_server.has_ignored_reset() || self.sequence_server_to_client.has_ignored_reset()
    }

}

#[derive(PartialEq, Debug, Display, Clone)]
pub enum TcpSessionState {
    SynSent,
    SynReceived,
    Established,
    FinWait1,
    FinWait2,
    ClosedFin,
    ClosedRst,
    ClosedTimeout,
    Refused
}

impl TcpTable {

    pub fn new(leaderlink: Arc<Mutex<Leaderlink>>,
               ethernet_bus: Arc<Bus>,
               metrics: Arc<Mutex<Metrics>>,
               reassembly_buffer_size: i32,
               session_timeout_seconds: i32,
               handshake_timeout_seconds: i32) -> Self {
        Self {
            leaderlink,
            ethernet_bus,
            metrics,
            sessions: Mutex::new(HashMap::new()),
            probes: Mutex::new(HashMap::new()),
            probe_triples: Mutex::new(HashMap::new()),
            probe_replies: Mutex::new(HashMap::new()),
            probes_dropped: AtomicU64::new(0),
            syn_retransmissions: AtomicU64::new(0),
            sessions_refused: AtomicU64::new(0),
            reassembly_buffer_size,
            session_timeout_seconds,
            handshake_timeout_seconds
        }
    }

    pub fn register_segment(&mut self, segment: &Arc<TcpSegment>) {
        match self.sessions.lock() {
            Ok(mut sessions) => {
                match sessions.get_mut(&segment.session_key) {
                    Some(session) => {
                        // No receiver read it, so it does not move a session. Without one, it is still an attempt or a probe.
                        if segment.incomplete {
                            return;
                        }

                        let mut timer = Timer::new();

                        if !is_terminal_state(&session.state) {
                            session.register_sequence_numbers(segment);
                        }

                        let session_state = Self::determine_session_state(segment, Some(session));

                        if is_syn_retransmission(segment, session) {
                            self.syn_retransmissions.fetch_add(1, Ordering::Relaxed);
                        }

                        if session_state == Refused && session.state != Refused {
                            self.sessions_refused.fetch_add(1, Ordering::Relaxed);
                        }

                        session.most_recent_segment_time = segment.timestamp;
                        session.state = session_state.clone();
                        session.segments_count += 1;
                        session.segments_count_incremental += 1;

                        let (bytes_tx, bytes_rx) = segment.get_directional_byte_counts(session);

                        session.bytes_count_rx += bytes_rx;
                        session.bytes_count_tx += bytes_tx;
                        session.bytes_count_rx_incremental += bytes_rx;
                        session.bytes_count_tx_incremental += bytes_tx;

                        if session.end_time.is_none()
                            && (session_state == ClosedFin || session_state == ClosedRst || session_state == Refused) {
                            session.end_time = Some(segment.timestamp);
                        }

                        let stream_limit = self.reassembly_buffer_size as usize;

                        match segment.determine_direction(session) {
                            TrafficDirection::ClientToServer => {
                                session.stream_client_to_server.register(segment, stream_limit);
                                session.segments_count_client_to_server += 1;
                                session.latest_client_ip_id = segment.ip_id;

                                if segment.timestamp_value.is_some() {
                                    session.latest_client_timestamp_value = segment.timestamp_value;
                                    session.latest_client_timestamp_time = Some(segment.timestamp);
                                }
                            },
                            TrafficDirection::ServerToClient => {
                                session.stream_server_to_client.register(segment, stream_limit);

                                if segment.flags.syn && segment.flags.ack {
                                    session.stream_client_to_server.syn_acknowledged(segment.ack_number, stream_limit);

                                    if session.syn_ack.is_none() {
                                        session.syn_ack = Some(TcpSynAck::from_segment(segment));
                                    }
                                }
                            }
                        }

                        trace!("Segment of existing TCP Session: {:?}, State: {:?}, Flags: {:?}",
                            segment.session_key, session_state, segment.flags);

                        timer.stop();
                        record_timer(
                            timer.elapsed_microseconds(),
                            "tables.tcp.sessions.timer.register_existing",
                            &self.metrics
                        );
                    },
                    None => {
                        // First time seeing this session.
                        let mut timer = Timer::new();

                        let session_state = Self::determine_session_state(segment, None);

                        // We only record new sessions, not mid-session. A SYN with FIN is not a connection
                        // attempt but a probe (nmap T3) and is recorded as such below.
                        if session_state == SynSent && !segment.flags.fin {
                            /*
                             * This branch only runs for a bare SYN, which is by definition
                             * the client opening segment, so direction is always ClientToServer.
                             */
                            let (bytes_tx, bytes_rx) = (segment.size as u64, 0);

                            let mut stream_client_to_server = TcpStream::default();
                            stream_client_to_server.register(segment, self.reassembly_buffer_size as usize);

                            let mut sequence_client_to_server = TcpSequence::default();
                            sequence_client_to_server.register(segment);

                            let new_session = TcpSession {
                                session_key: segment.session_key.clone(),
                                state: session_state.clone(),
                                start_time: segment.timestamp,
                                end_time: None,
                                most_recent_segment_time: segment.timestamp,
                                source_mac: segment.source_mac.clone(),
                                destination_mac: segment.destination_mac.clone(),
                                source_address: segment.source_address,
                                source_port: segment.source_port,
                                destination_address: segment.destination_address,
                                destination_port: segment.destination_port,
                                segments_count: 1,
                                segments_count_incremental: 1,
                                bytes_count_rx: bytes_rx,
                                bytes_count_tx: bytes_tx,
                                bytes_count_rx_incremental: bytes_rx,
                                bytes_count_tx_incremental: bytes_tx,
                                stream_client_to_server,
                                stream_server_to_client: TcpStream::default(),
                                sequence_client_to_server,
                                sequence_server_to_client: TcpSequence::default(),
                                syn_ip_ttl: segment.ip_ttl,
                                syn_ip_tos: segment.ip_tos,
                                syn_ip_df: segment.ip_df,
                                syn_cwr: segment.flags.cwr,
                                syn_ece: segment.flags.ece,
                                syn_window_size: segment.window_size,
                                syn_maximum_segment_size: segment.maximum_segment_size,
                                syn_window_scale_multiplier: segment.window_scale_multiplier,
                                syn_options: segment.options.clone(),
                                syn_options_truncated: segment.options_truncated,
                                syn_ip_id: segment.ip_id,
                                syn_timestamp_value: segment.timestamp_value,
                                syn_timestamp_echo: segment.timestamp_echo,
                                latest_client_timestamp_value: segment.timestamp_value,
                                latest_client_timestamp_time: segment.timestamp_value.map(|_| segment.timestamp),
                                latest_client_ip_id: segment.ip_id,
                                segments_count_client_to_server: 1,
                                syn_ack: None,
                                tags: HashSet::new(),
                                tagging_fingerprint: None
                            };

                            trace!("New TCP Session: {:?}, State: {:?}, Flags: {:?}",
                            segment.session_key, session_state, segment.flags);

                            sessions.insert(segment.session_key.clone(), new_session);

                            timer.stop();
                            record_timer(
                                timer.elapsed_microseconds(),
                                "tables.tcp.sessions.timer.register_new",
                                &self.metrics
                            );
                        } else if is_probe_reply(segment) {
                            self.register_probe_reply(segment);
                        } else if is_probe_segment(segment) {
                            self.register_probe(segment);
                        }
                    }
                }
            },
            Err(e) => {
                error!("Could not acquire TCP sessions table mutex: {}", e);
            }
        }
    }

    fn register_probe(&self, segment: &Arc<TcpSegment>) {
        let key = TcpProbeKey {
            source_mac: segment.source_mac.clone(),
            destination_mac: segment.destination_mac.clone(),
            source_address: segment.source_address,
            destination_address: segment.destination_address,
            destination_port: segment.destination_port,
            flag_syn: segment.flags.syn,
            flag_ack: segment.flags.ack,
            flag_fin: segment.flags.fin,
            flag_rst: segment.flags.reset,
            flag_psh: segment.flags.psh,
            flag_urg: segment.flags.urg,
            flag_ece: segment.flags.ece,
            flag_cwr: segment.flags.cwr,
            window_size: segment.window_size,
            maximum_segment_size: segment.maximum_segment_size,
            window_scale_multiplier: segment.window_scale_multiplier,
            options: segment.options.clone(),
            ip_ttl: segment.ip_ttl,
            ip_tos: segment.ip_tos,
            ip_df: segment.ip_df
        };

        match self.probes.lock() {
            Ok(mut probes) => {
                match probes.get_mut(&key) {
                    Some(probe) => {
                        probe.packet_count += 1;
                        probe.last_seen = segment.timestamp;
                    },
                    None => {
                        if probes.len() >= MAX_PROBES {
                            trace!("TCP probe table is full. Dropping probe: {:?}", key);
                            self.probes_dropped.fetch_add(1, Ordering::Relaxed);
                            return;
                        }

                        trace!("New TCP probe: {:?}, Flags: {:?}", segment.session_key, segment.flags);

                        probes.insert(key, TcpProbe {
                            packet_count: 1,
                            first_seen: segment.timestamp,
                            last_seen: segment.timestamp
                        });
                    }
                }
            },
            Err(e) => {
                error!("Could not acquire TCP probes table mutex: {}", e);
                return;
            }
        }

        match self.probe_triples.lock() {
            Ok(mut triples) => {
                let triple = probe_triple(segment);
                if triples.len() < MAX_PROBES || triples.contains_key(&triple) {
                    triples.insert(triple, segment.timestamp);
                }
            },
            Err(e) => error!("Could not acquire TCP probe triples mutex: {}", e)
        }
    }

    fn register_probe_reply(&self, segment: &Arc<TcpSegment>) {
        let triple = reply_probe_triple(segment);

        match self.probe_triples.lock() {
            Ok(triples) => {
                if !triples.contains_key(&triple) {
                    return;
                }
            },
            Err(e) => {
                error!("Could not acquire TCP probe triples mutex: {}", e);
                return;
            }
        }

        match self.probe_replies.lock() {
            Ok(mut replies) => {
                match replies.get_mut(&triple) {
                    Some(reply) => {
                        reply.packet_count += 1;
                        reply.last_seen = segment.timestamp;
                    },
                    None => {
                        if replies.len() >= MAX_PROBES {
                            return;
                        }

                        replies.insert(triple, TcpProbeReply {
                            packet_count: 1,
                            first_seen: segment.timestamp,
                            last_seen: segment.timestamp
                        });
                    }
                }
            },
            Err(e) => error!("Could not acquire TCP probe replies mutex: {}", e)
        }
    }

    pub fn process_report(&self) {
        match self.sessions.lock() {
            Ok(mut sessions) => {
                // Mark all timed out sessions in table as ClosedTimeout.
                let mut timer = Timer::new();
                let handshakes_timed_out = timeout_sweep(
                    &mut sessions,
                    self.session_timeout_seconds as i64,
                    self.handshake_timeout_seconds as i64
                );
                timer.stop();
                record_timer(
                    timer.elapsed_microseconds(),
                    "tables.tcp.timer.sessions.timeout_sweep",
                    &self.metrics
                );

                self.record_handshake_metrics(handshakes_timed_out);

                // Scan session payloads and tag.
                let mut timer = Timer::new();
                tag_tcp_sessions(&mut sessions, self.ethernet_bus.clone(), self.metrics.clone());
                timer.stop();
                record_timer(
                    timer.elapsed_microseconds(),
                    "tables.tcp.timer.sessions.tagging",
                    &self.metrics
                );

                // Generate JSON.
                let mut timer = Timer::new();
                let report = match serde_json::to_string(&tcp_sessions_report::generate(&sessions)) {
                    Ok(report) => report,
                    Err(e) => {
                        error!("Could not serialize TCP sessions report: {}", e);
                        return;
                    }
                };
                timer.stop();
                record_timer(
                    timer.elapsed_microseconds(),
                    "tables.tcp.timer.report_generation",
                    &self.metrics
                );

                // Send report.
                match self.leaderlink.lock() {
                    Ok(link) => {
                        if let Err(e) = link.send_report("tcp/sessions", report) {
                            error!("Could not submit TCP sessions report: {}", e);
                        }
                    },
                    Err(e) => error!("Could not acquire leader link lock for TCP report submission: {}", e)
                }

                // Delete all timed out, refused and closedfin/closedrst sessions in table.
                retention_sweep(&mut sessions);

                // Reset all incremental counters.
                incremental_counter_sweep(&mut sessions);
            },
            Err(e) => {
                error!("Could not acquire TCP sessions table mutex for report generation: {}", e);
            }
        }

        self.process_probes_report();
    }

    // Probes are reported once and then forgotten.
    fn process_probes_report(&self) {
        let probes: Vec<(TcpProbeKey, TcpProbe)> = match self.probes.lock() {
            Ok(mut probes) => probes.drain().collect(),
            Err(e) => {
                error!("Could not acquire TCP probes table mutex for report generation: {}", e);
                return;
            }
        };

        let replies: Vec<(TcpProbeTriple, TcpProbeReply)> = match self.probe_replies.lock() {
            Ok(mut replies) => replies.drain().collect(),
            Err(e) => {
                error!("Could not acquire TCP probe replies mutex for report generation: {}", e);
                return;
            }
        };

        match self.probe_triples.lock() {
            Ok(mut triples) => {
                let cutoff = Utc::now() - Duration::seconds(PROBE_TRIPLE_MEMORY_SECONDS);
                triples.retain(|_, seen| *seen > cutoff);
            },
            Err(e) => error!("Could not acquire TCP probe triples mutex for pruning: {}", e)
        }

        if probes.is_empty() && replies.is_empty() {
            return;
        }

        let mut timer = Timer::new();
        let report = match serde_json::to_string(&tcp_probes_report::generate(&probes, &replies)) {
            Ok(report) => report,
            Err(e) => {
                error!("Could not serialize TCP probes report: {}", e);
                return;
            }
        };
        timer.stop();
        record_timer(
            timer.elapsed_microseconds(),
            "tables.tcp.timer.probes_report_generation",
            &self.metrics
        );

        match self.leaderlink.lock() {
            Ok(link) => {
                if let Err(e) = link.send_report("tcp/probes", report) {
                    error!("Could not submit TCP probes report: {}", e);
                }
            },
            Err(e) => error!("Could not acquire leader link lock for TCP probes report submission: {}", e)
        }
    }

    pub fn calculate_metrics(&self) {
        let (sessions_size, sessions_bytes, sessions_with_hole, sessions_with_ignored_reset): (i128, i128, i128, i128) = match self.sessions.lock() {
            Ok(sessions) => {
                let mut bytes: i128 = 0;
                let mut with_hole: i128 = 0;
                let mut with_ignored_reset: i128 = 0;
                for s in sessions.values() {
                    bytes += s.bytes_count() as i128;
                    if s.stream_client_to_server.has_hole() || s.stream_server_to_client.has_hole() {
                        with_hole += 1;
                    }
                    if !is_terminal_state(&s.state) && s.has_ignored_reset() {
                        with_ignored_reset += 1;
                    }
                }
                (sessions.len() as i128, bytes, with_hole, with_ignored_reset)
            },
            Err(e) => {
                error!("Could not acquire mutex to calculate TCP session table sizes: {}", e);

                (-1, -1, -1, -1)
            }
        };

        let probes_size: i128 = match self.probes.lock() {
            Ok(probes) => probes.len() as i128,
            Err(e) => {
                error!("Could not acquire mutex to calculate TCP probes table size: {}", e);
                -1
            }
        };

        match self.metrics.lock() {
            Ok(mut metrics) => {
                metrics.set_gauge("tables.tcp.sessions.size", sessions_size);
                metrics.set_gauge("tables.tcp.sessions.bytes", sessions_bytes);
                metrics.set_gauge("tables.tcp.sessions.reassembly.with_hole", sessions_with_hole);
                metrics.set_gauge("tables.tcp.sessions.resets.ignored", sessions_with_ignored_reset);
                metrics.set_gauge("tables.tcp.probes.size", probes_size);
                metrics.set_gauge("tables.tcp.probes.dropped", self.probes_dropped.load(Ordering::Relaxed) as i128);
            },
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }
    }

    fn record_handshake_metrics(&self, handshakes_timed_out: u64) {
        let syn_retransmissions = self.syn_retransmissions.swap(0, Ordering::Relaxed);
        let sessions_refused = self.sessions_refused.swap(0, Ordering::Relaxed);

        match self.metrics.lock() {
            Ok(mut metrics) => {
                metrics.set_gauge("tables.tcp.sessions.handshake.syn_retransmissions", syn_retransmissions as i128);
                metrics.set_gauge("tables.tcp.sessions.handshake.refused", sessions_refused as i128);
                metrics.set_gauge("tables.tcp.sessions.handshake.timed_out", handshakes_timed_out as i128);
            },
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }
    }

    fn determine_session_state(segment: &TcpSegment, session: Option<&TcpSession>)
        -> TcpSessionState {
        match session {
            Some(session) => {
                // Do not re-open closed connections in case of out-of-order segments.
                if session.state == ClosedFin { return ClosedFin }
                if session.state == ClosedRst { return ClosedRst }
                if session.state == ClosedTimeout { return ClosedTimeout }

                // A rejected attempt stays rejected. Some stacks send the SYN again after the reset.
                if session.state == Refused { return Refused }

                /*
                 * Resets are evaluated before any ACK-based transition. A reset usually carries
                 * the ACK flag as well and would be taken for the final ACK of the handshake.
                 *
                 * A reset can also start to count with a segment that was captured before it and is processed
                 * after it.
                 */
                let reset_by_server = session.sequence_server_to_client.is_reset() || answers_syn_with_reset(segment, session);

                if reset_by_server && session.state == SynSent {
                    // SYN got a RST response from the server and no SYN ACK. Connection rejected by host.
                    Refused
                } else if reset_by_server || session.sequence_client_to_server.is_reset() {
                    ClosedRst
                } else if segment.flags.reset {
                    session.state.clone()
                } else if segment.flags.syn && !segment.flags.ack {
                    // Retransmitted SYN. Never advances the state.
                    session.state.clone()
                } else if segment.flags.syn && segment.flags.ack {
                    if session.state == SynSent || session.state == SynReceived {
                        // SYN ACK.
                        SynReceived
                    } else {
                        session.state.clone()
                    }
                } else if segment.flags.ack && session.state == SynReceived {
                    // Final ACK. Handshake complete.
                    Established
                } else if segment.flags.fin && session.state == Established {
                    // Initial FIN
                    FinWait1
                } else if segment.flags.ack && session.state == FinWait1 {
                    // FIN ACK
                    FinWait2
                } else if segment.flags.ack && session.state == FinWait2 {
                    // Final FIN.
                    ClosedFin
                } else {
                    Established
                }
            },
            None => {
                // First time we see this session.
                if segment.flags.syn && !segment.flags.ack {
                    SynSent
                } else if segment.flags.syn && segment.flags.ack {
                    SynReceived
                } else if !segment.flags.syn && segment.flags.ack {
                    /*
                     * Either normal segment flow in established connection or final
                     * ACK in handshake or final ACK in FIN process. Considering that there was
                     * no previous segment recorded, we assume the likeliest case: A segment
                     * exchanged during an established connection.
                     *
                     * We'd falsely mark this connection as ESTABLISHED and have it time out if
                     * this was a FIN ACK and accept that risk, as it can only happen right after
                     * capture start.
                     *
                     * Additionally, the processing logic is only recording newly established
                     * connections and discarding anything else.
                     */
                    Established
                } else if segment.flags.fin {
                    FinWait1
                } else if segment.flags.reset {
                    ClosedRst
                } else {
                    warn!("Unexpected flags for new TCP session: <{:?}> {:?}",
                        segment.session_key, segment.flags);

                    Established
                }
            }
        }
    }
}

pub fn is_probe_segment(segment: &TcpSegment) -> bool {
    let flags = &segment.flags;

    if flags.is_null() {
        return true;
    }

    if flags.syn && flags.fin {
        return true;
    }

    if (flags.fin || flags.urg) && !flags.ack {
        return true;
    }

    if !flags.syn && segment.options.iter().any(|kind| *kind == 2 || *kind == 3 || *kind == 4) {
        return true;
    }

    false
}

/// A reset without SYN to an unknown session. Only counts when it answers a probe that was seen shortly before.
pub fn is_probe_reply(segment: &TcpSegment) -> bool {
    segment.flags.reset && !segment.flags.syn
}

pub fn probe_triple(segment: &TcpSegment) -> TcpProbeTriple {
    TcpProbeTriple {
        source_address: segment.source_address,
        destination_address: segment.destination_address,
        destination_port: segment.destination_port
    }
}

/// The triple of the probe a reply answers: the reply travels from the probed port back to the scanner.
pub fn reply_probe_triple(segment: &TcpSegment) -> TcpProbeTriple {
    TcpProbeTriple {
        source_address: segment.destination_address,
        destination_address: segment.source_address,
        destination_port: segment.source_port
    }
}

fn answers_syn_with_reset(segment: &TcpSegment, session: &TcpSession) -> bool {
    segment.flags.reset && segment.flags.ack
        && session.state == SynSent
        && matches!(segment.determine_direction(session), TrafficDirection::ServerToClient)
        && session.sequence_client_to_server.syn_is_acknowledged_by(segment.ack_number)
}

fn is_terminal_state(state: &TcpSessionState) -> bool {
    matches!(state, ClosedFin | ClosedRst | ClosedTimeout | Refused)
}

fn is_syn_retransmission(segment: &TcpSegment, session: &TcpSession) -> bool {
    segment.flags.syn && !segment.flags.ack && !segment.flags.reset
        && matches!(session.state, SynSent | SynReceived | Refused)
        && matches!(segment.determine_direction(session), TrafficDirection::ClientToServer)
}

fn timeout_sweep(sessions: &mut MutexGuard<HashMap<L4Key, TcpSession>>,
                 session_timeout: i64,
                 handshake_timeout: i64) -> u64 {
    let now = Utc::now();
    let session_timeout = Duration::try_seconds(session_timeout).unwrap();
    let handshake_timeout = Duration::try_seconds(handshake_timeout).unwrap();
    let mut handshakes_timed_out: u64 = 0;

    for session in sessions.values_mut() {
        // Never overwrite a state that is already final. (Would turn Refused into ClosedTimeout.)
        if is_terminal_state(&session.state) {
            continue;
        }

        let idle = now - session.most_recent_segment_time;

        // Sessions that never completed the handshake time out early.
        let timeout = match session.state {
            SynSent | SynReceived => handshake_timeout,
            _ => session_timeout
        };

        if idle > timeout {
            debug!("Timeout sweep for TCP session: {:?}", session);

            if matches!(session.state, SynSent | SynReceived) {
                handshakes_timed_out += 1;
            }

            session.state = ClosedTimeout;
            session.end_time = Some(now);
        }
    }

    handshakes_timed_out
}

fn retention_sweep(sessions: &mut MutexGuard<HashMap<L4Key, TcpSession>>) {
    sessions.retain(|_, s| !is_terminal_state(&s.state))
}

fn incremental_counter_sweep(sessions: &mut MutexGuard<HashMap<L4Key, TcpSession>>) {
    for session in sessions.values_mut() {
        session.segments_count_incremental = 0;
        session.bytes_count_rx_incremental = 0;
        session.bytes_count_tx_incremental = 0;
    }
}
#[cfg(test)]
pub mod tests {
    use super::*;
    use crate::wired::packets::TcpFlags;
    use std::net::Ipv4Addr;
    use std::sync::atomic::AtomicI64;

    const CLIENT_SYN: u32 = 1000;
    const SERVER_SYN: u32 = 5000;

    static CLOCK: AtomicI64 = AtomicI64::new(0);

    // No two segments of a test are captured at the same time.
    fn capture_time() -> DateTime<Utc> {
        Utc::now() + Duration::microseconds(CLOCK.fetch_add(1, Ordering::Relaxed))
    }

    fn session(port: u16, state: TcpSessionState, idle_seconds: i64) -> (L4Key, TcpSession) {
        let (key, mut session) = session_without_handshake(port, state, idle_seconds);

        let mut client_syn = segment_of(&session, TrafficDirection::ClientToServer, syn());
        client_syn.sequence_number = CLIENT_SYN;
        client_syn.timestamp = session.start_time;
        session.register_sequence_numbers(&client_syn);

        if session.state != SynSent {
            let mut server_syn = segment_of(&session, TrafficDirection::ServerToClient, syn_ack());
            server_syn.sequence_number = SERVER_SYN;
            server_syn.ack_number = CLIENT_SYN + 1;
            server_syn.timestamp = session.start_time;
            session.register_sequence_numbers(&server_syn);
        }

        (key, session)
    }

    fn session_without_handshake(port: u16, state: TcpSessionState, idle_seconds: i64) -> (L4Key, TcpSession) {
        let src = IpAddr::V4(Ipv4Addr::new(10, 0, 0, 1));
        let dst = IpAddr::V4(Ipv4Addr::new(10, 0, 0, 2));
        let key = L4Key::new(src, 40000, dst, port);
        let last = Utc::now() - Duration::try_seconds(idle_seconds).unwrap();

        (key.clone(), TcpSession {
            session_key: key,
            state,
            source_mac: None,
            destination_mac: None,
            source_address: src,
            source_port: 40000,
            destination_address: dst,
            destination_port: port,
            start_time: last,
            end_time: None,
            most_recent_segment_time: last,
            segments_count: 1,
            segments_count_incremental: 1,
            bytes_count_rx: 0,
            bytes_count_tx: 60,
            bytes_count_rx_incremental: 0,
            bytes_count_tx_incremental: 60,
            stream_client_to_server: TcpStream::default(),
            stream_server_to_client: TcpStream::default(),
            sequence_client_to_server: TcpSequence::default(),
            sequence_server_to_client: TcpSequence::default(),
            syn_ip_ttl: 64,
            syn_ip_tos: 0,
            syn_ip_df: Some(true),
            syn_cwr: false,
            syn_ece: false,
            syn_window_size: 1024,
            syn_maximum_segment_size: None,
            syn_window_scale_multiplier: None,
            syn_options: Vec::new(),
            syn_options_truncated: false,
            syn_ip_id: Some(0),
            syn_timestamp_value: None,
            syn_timestamp_echo: None,
            latest_client_timestamp_value: None,
            latest_client_timestamp_time: None,
            latest_client_ip_id: None,
            segments_count_client_to_server: 1,
            syn_ack: None,
            tags: HashSet::new(),
            tagging_fingerprint: None
        })
    }

    fn table(entries: Vec<(L4Key, TcpSession)>) -> Mutex<HashMap<L4Key, TcpSession>> {
        Mutex::new(entries.into_iter().collect())
    }

    fn state_of(sessions: &MutexGuard<HashMap<L4Key, TcpSession>>, port: u16) -> TcpSessionState {
        let key = L4Key::new(
            IpAddr::V4(Ipv4Addr::new(10, 0, 0, 1)), 40000,
            IpAddr::V4(Ipv4Addr::new(10, 0, 0, 2)), port
        );
        sessions.get(&key).unwrap().state.clone()
    }

    pub fn segment(flags: TcpFlags, options: Vec<u8>) -> TcpSegment {
        TcpSegment {
            sequence_number: 1,
            ack_number: 0,
            source_mac: None,
            destination_mac: None,
            source_address: "192.168.0.10".parse().unwrap(),
            destination_address: "192.168.0.1".parse().unwrap(),
            source_port: 40000,
            destination_port: 22,
            session_key: L4Key::new("192.168.0.10".parse().unwrap(), 40000, "192.168.0.1".parse().unwrap(), 22),
            flags,
            payload: Vec::new(),
            ip_ttl: 64,
            ip_tos: 0,
            ip_df: Some(true),
            ip_id: Some(0),
            window_size: 1024,
            maximum_segment_size: None,
            window_scale_multiplier: None,
            options,
            options_truncated: false,
            timestamp_value: None,
            timestamp_echo: None,
            incomplete: false,
            size: 54,
            timestamp: capture_time()
        }
    }

    pub fn flags(syn: bool, ack: bool, fin: bool, reset: bool, psh: bool, urg: bool) -> TcpFlags {
        TcpFlags { syn, ack, fin, reset, psh, urg, ece: false, cwr: false }
    }

    fn syn() -> TcpFlags { flags(true, false, false, false, false, false) }
    fn syn_ack() -> TcpFlags { flags(true, true, false, false, false, false) }
    fn ack() -> TcpFlags { flags(false, true, false, false, false, false) }
    fn psh_ack() -> TcpFlags { flags(false, true, false, false, true, false) }
    fn fin_ack() -> TcpFlags { flags(false, true, true, false, false, false) }
    fn rst() -> TcpFlags { flags(false, false, false, true, false, false) }
    fn rst_ack() -> TcpFlags { flags(false, true, false, true, false, false) }

    fn segment_of(session: &TcpSession, direction: TrafficDirection, flags: TcpFlags) -> TcpSegment {
        let client = (session.source_address, session.source_port);
        let server = (session.destination_address, session.destination_port);
        let (source, destination) = match direction {
            TrafficDirection::ClientToServer => (client, server),
            TrafficDirection::ServerToClient => (server, client)
        };

        let mut segment = segment(flags, vec![]);
        segment.source_address = source.0;
        segment.source_port = source.1;
        segment.destination_address = destination.0;
        segment.destination_port = destination.1;
        segment.session_key = L4Key::new(source.0, source.1, destination.0, destination.1);

        segment
    }

    fn client(flags: TcpFlags) -> (TrafficDirection, TcpFlags) {
        (TrafficDirection::ClientToServer, flags)
    }

    fn server(flags: TcpFlags) -> (TrafficDirection, TcpFlags) {
        (TrafficDirection::ServerToClient, flags)
    }

    fn drive(session: &mut TcpSession, segments: Vec<(TrafficDirection, TcpFlags)>) -> TcpSessionState {
        for (direction, flags) in segments {
            let (sent, received, syn) = match direction {
                TrafficDirection::ClientToServer => {
                    (&session.sequence_client_to_server, &session.sequence_server_to_client, CLIENT_SYN)
                },
                TrafficDirection::ServerToClient => {
                    (&session.sequence_server_to_client, &session.sequence_client_to_server, SERVER_SYN)
                }
            };

            let sequence_number = if flags.syn { syn } else { sent.next().unwrap_or(0) };
            let ack_number = if flags.ack { received.next().unwrap_or(0) } else { 0 };

            let mut segment = segment_of(session, direction, flags);
            segment.sequence_number = sequence_number;
            segment.ack_number = ack_number;

            process(session, &segment);
        }

        session.state.clone()
    }

    fn process_next(session: &mut TcpSession, next: impl Fn(&TcpSession) -> TcpSegment) -> TcpSessionState {
        let segment = next(session);
        process(session, &segment)
    }

    fn process(session: &mut TcpSession, segment: &TcpSegment) -> TcpSessionState {
        if !is_terminal_state(&session.state) {
            session.register_sequence_numbers(segment);
        }

        session.state = TcpTable::determine_session_state(segment, Some(session));
        session.state.clone()
    }

    fn after_syn(segments: Vec<(TrafficDirection, TcpFlags)>) -> TcpSessionState {
        assert_eq!(TcpTable::determine_session_state(&segment(syn(), vec![]), None), SynSent);

        let (_, mut s) = session(1, SynSent, 0);
        drive(&mut s, segments)
    }

    #[test]
    fn probe_detection_matches_crafted_shapes() {
        // nmap T2 / NULL scan.
        assert!(is_probe_segment(&segment(flags(false, false, false, false, false, false), vec![3, 1, 2, 8, 4])));
        // nmap T3.
        assert!(is_probe_segment(&segment(flags(true, false, true, false, true, true), vec![3, 1, 2, 8, 4])));
        // nmap T4 / T6: bare ACK with SYN-only options.
        assert!(is_probe_segment(&segment(flags(false, true, false, false, false, false), vec![3, 1, 2, 8, 4])));
        // nmap T7 / Xmas scan.
        assert!(is_probe_segment(&segment(flags(false, false, true, false, true, true), vec![3, 1, 2, 8, 4])));
        // FIN scan.
        assert!(is_probe_segment(&segment(flags(false, false, true, false, false, false), vec![])));
    }

    #[test]
    fn probe_replies_are_resets_matched_to_the_probe_they_answer() {
        let probe = segment(flags(false, false, true, false, false, false), vec![]);
        assert!(!is_probe_reply(&probe));

        let mut reply = segment(flags(false, true, false, true, false, false), vec![]);
        reply.source_address = probe.destination_address;
        reply.source_port = probe.destination_port;
        reply.destination_address = probe.source_address;
        reply.destination_port = probe.source_port;
        assert!(is_probe_reply(&reply));
        assert_eq!(reply_probe_triple(&reply), probe_triple(&probe));

        // A SYN/RST is not a reply, and a reset from somewhere else answers no probe.
        assert!(!is_probe_reply(&segment(flags(true, false, false, true, false, false), vec![])));
        assert_ne!(reply_probe_triple(&segment(flags(false, true, false, true, false, false), vec![])), probe_triple(&probe));
    }

    #[test]
    fn probe_detection_ignores_regular_traffic() {
        // Plain SYN: a session, not a probe.
        assert!(!is_probe_segment(&segment(flags(true, false, false, false, false, false), vec![2, 4, 8, 1, 3])));
        // SYN/ACK with options.
        assert!(!is_probe_segment(&segment(flags(true, true, false, false, false, false), vec![2, 4, 8, 1, 3])));
        // Mid-session data with timestamps and SACK blocks (kinds 8, 5), seen after capture start.
        assert!(!is_probe_segment(&segment(flags(false, true, false, false, true, false), vec![1, 1, 8])));
        assert!(!is_probe_segment(&segment(flags(false, true, false, false, false, false), vec![1, 1, 5])));
        // Regular FIN/ACK and RST.
        assert!(!is_probe_segment(&segment(flags(false, true, true, false, false, false), vec![1, 1, 8])));
        assert!(!is_probe_segment(&segment(flags(false, false, false, true, false, false), vec![])));
    }

    #[test]
    fn handshake_sessions_time_out_early() {
        let t = table(vec![
            session(1, SynSent, 90),
            session(2, SynReceived, 90),
            session(3, SynSent, 30),
            session(4, Established, 90)
        ]);
        let mut sessions = t.lock().unwrap();

        timeout_sweep(&mut sessions, 1800, 60);

        assert_eq!(state_of(&sessions, 1), ClosedTimeout);
        assert_eq!(state_of(&sessions, 2), ClosedTimeout);
        assert_eq!(state_of(&sessions, 3), SynSent);
        assert_eq!(state_of(&sessions, 4), Established);
        assert!(sessions.get(&session(1, SynSent, 0).0).unwrap().end_time.is_some());
    }

    #[test]
    fn established_sessions_use_session_timeout() {
        let t = table(vec![
            session(1, Established, 1700),
            session(2, Established, 1900),
            session(3, FinWait1, 1900)
        ]);
        let mut sessions = t.lock().unwrap();

        timeout_sweep(&mut sessions, 1800, 60);

        assert_eq!(state_of(&sessions, 1), Established);
        assert_eq!(state_of(&sessions, 2), ClosedTimeout);
        assert_eq!(state_of(&sessions, 3), ClosedTimeout);
    }

    #[test]
    fn terminal_states_are_never_overwritten() {
        let t = table(vec![
            session(1, Refused, 5000),
            session(2, ClosedFin, 5000),
            session(3, ClosedRst, 5000)
        ]);
        let mut sessions = t.lock().unwrap();

        timeout_sweep(&mut sessions, 1800, 60);

        assert_eq!(state_of(&sessions, 1), Refused);
        assert_eq!(state_of(&sessions, 2), ClosedFin);
        assert_eq!(state_of(&sessions, 3), ClosedRst);
    }

    #[test]
    fn retention_sweep_drops_refused_and_closed_sessions() {
        let t = table(vec![
            session(1, Refused, 0),
            session(2, ClosedFin, 0),
            session(3, ClosedRst, 0),
            session(4, ClosedTimeout, 0),
            session(5, SynSent, 0),
            session(6, Established, 0),
            session(7, FinWait2, 0)
        ]);
        let mut sessions = t.lock().unwrap();

        retention_sweep(&mut sessions);

        assert_eq!(sessions.len(), 3);
        assert_eq!(state_of(&sessions, 5), SynSent);
        assert_eq!(state_of(&sessions, 6), Established);
        assert_eq!(state_of(&sessions, 7), FinWait2);
    }

    #[test]
    fn test_segments_travel_in_both_directions_of_a_session() {
        let (key, s) = session(1, SynSent, 0);
        let request = segment_of(&s, TrafficDirection::ClientToServer, syn());
        let response = segment_of(&s, TrafficDirection::ServerToClient, rst_ack());

        assert!(matches!(request.determine_direction(&s), TrafficDirection::ClientToServer));
        assert!(matches!(response.determine_direction(&s), TrafficDirection::ServerToClient));
        assert_eq!(request.session_key, key);
        assert_eq!(response.session_key, key);
    }

    #[test]
    fn retransmitted_syn_stays_syn_sent_and_times_out_as_handshake() {
        let (key, mut s) = session(1, SynSent, 90);
        assert_eq!(drive(&mut s, vec![client(syn())]), SynSent);
        assert_eq!(drive(&mut s, vec![client(syn())]), SynSent);

        let t = table(vec![(key, s)]);
        let mut sessions = t.lock().unwrap();

        timeout_sweep(&mut sessions, 1800, 60);

        assert_eq!(state_of(&sessions, 1), ClosedTimeout);
    }

    #[test]
    fn reset_from_server_refuses_syn() {
        assert_eq!(after_syn(vec![server(rst_ack())]), Refused);
        assert_eq!(after_syn(vec![client(syn()), server(rst_ack())]), Refused);
    }

    #[test]
    fn reset_that_does_not_acknowledge_the_syn_is_no_refusal() {
        assert_eq!(after_syn(vec![server(rst())]), SynSent);

        for acknowledged in [0, CLIENT_SYN, CLIENT_SYN + 2] {
            let (_, mut s) = session(1, SynSent, 0);
            let mut reset = segment_of(&s, TrafficDirection::ServerToClient, rst_ack());
            reset.ack_number = acknowledged;

            assert_eq!(process(&mut s, &reset), SynSent);
            assert!(s.has_ignored_reset());
        }
    }

    #[test]
    fn reset_that_acknowledges_payload_of_the_syn_refuses() {
        let (_, mut s) = session_without_handshake(1, SynSent, 0);
        let mut syn_with_payload = segment_of(&s, TrafficDirection::ClientToServer, syn());
        syn_with_payload.sequence_number = CLIENT_SYN;
        syn_with_payload.payload = b"hello".to_vec();
        s.register_sequence_numbers(&syn_with_payload);

        let mut reset = segment_of(&s, TrafficDirection::ServerToClient, rst_ack());
        reset.ack_number = CLIENT_SYN + 6;

        assert_eq!(process(&mut s, &reset), Refused);
    }

    #[test]
    fn refused_stays_refused_when_client_retries() {
        assert_eq!(after_syn(vec![server(rst_ack()), client(syn())]), Refused);
        assert_eq!(after_syn(vec![server(rst_ack()), client(syn()), server(rst_ack())]), Refused);
        assert_eq!(
            after_syn(vec![
                server(rst_ack()), client(syn()), server(rst_ack()), client(syn()), server(rst_ack())
            ]),
            Refused
        );
    }

    #[test]
    fn reset_after_syn_ack_is_closed_rst() {
        assert_eq!(after_syn(vec![server(syn_ack()), server(rst_ack())]), ClosedRst);
        assert_eq!(after_syn(vec![server(syn_ack()), server(rst())]), ClosedRst);

        assert_eq!(after_syn(vec![server(syn_ack()), client(rst())]), ClosedRst);
        assert_eq!(after_syn(vec![server(syn_ack()), client(rst_ack())]), ClosedRst);
    }

    #[test]
    fn reset_from_client_is_not_a_refusal() {
        assert_eq!(after_syn(vec![client(rst())]), ClosedRst);
        assert_eq!(after_syn(vec![client(rst_ack())]), ClosedRst);
        assert_eq!(after_syn(vec![client(syn()), client(rst())]), ClosedRst);
    }

    #[test]
    fn reset_of_established_session_is_closed_rst() {
        assert_eq!(after_syn(vec![server(syn_ack()), client(ack()), server(rst())]), ClosedRst);
        assert_eq!(after_syn(vec![server(syn_ack()), client(ack()), server(rst_ack())]), ClosedRst);
        assert_eq!(after_syn(vec![server(syn_ack()), client(ack()), client(rst_ack())]), ClosedRst);
    }

    fn reset_of(session: &TcpSession, direction: TrafficDirection, sequence_number: u32) -> TcpSegment {
        let mut reset = segment_of(session, direction, rst());
        reset.sequence_number = sequence_number;
        reset
    }

    fn data_of(session: &TcpSession, direction: TrafficDirection, sequence_number: u32, payload: &[u8]) -> TcpSegment {
        let mut data = segment_of(session, direction, psh_ack());
        data.sequence_number = sequence_number;
        data.ack_number = match direction {
            TrafficDirection::ClientToServer => SERVER_SYN + 1,
            TrafficDirection::ServerToClient => CLIENT_SYN + 1
        };
        data.payload = payload.to_vec();
        data
    }

    #[test]
    fn reset_with_another_sequence_number_keeps_the_session() {
        let first = CLIENT_SYN + 1;

        for sequence_number in [first + 1, first + 1000, first - 1, CLIENT_SYN, 0, first.wrapping_add(1 << 31)] {
            let (_, mut s) = session(1, Established, 0);

            assert_eq!(process_next(&mut s, |s| reset_of(s, TrafficDirection::ClientToServer, sequence_number)), Established);
            assert!(s.has_ignored_reset());

            assert_eq!(process_next(&mut s, |s| data_of(s, TrafficDirection::ClientToServer, first, b"GET /")), Established);
            assert_eq!(process_next(&mut s, |s| reset_of(s, TrafficDirection::ClientToServer, first + 5)), ClosedRst);
            assert!(!s.has_ignored_reset());
        }
    }

    #[test]
    fn reset_from_the_server_with_another_sequence_number_keeps_the_session() {
        let (_, mut s) = session(1, Established, 0);

        assert_eq!(process_next(&mut s, |s| reset_of(s, TrafficDirection::ServerToClient, SERVER_SYN + 100)), Established);
        assert_eq!(process_next(&mut s, |s| reset_of(s, TrafficDirection::ServerToClient, CLIENT_SYN + 1)), Established);
        assert_eq!(process_next(&mut s, |s| reset_of(s, TrafficDirection::ServerToClient, SERVER_SYN + 1)), ClosedRst);
    }

    #[test]
    fn reset_counts_once_the_segment_sent_ahead_of_it_is_processed() {
        let (_, mut s) = session(1, Established, 0);
        let first = CLIENT_SYN + 1;

        let data = data_of(&s, TrafficDirection::ClientToServer, first, b"GET /");
        let reset = reset_of(&s, TrafficDirection::ClientToServer, first + 5);

        assert_eq!(process(&mut s, &reset), Established);
        assert_eq!(process(&mut s, &data), ClosedRst);
    }

    #[test]
    fn reset_does_not_count_by_a_segment_sent_after_it() {
        let first = CLIENT_SYN + 1;

        for reset_first in [true, false] {
            let (_, mut s) = session(1, Established, 0);

            let reset = reset_of(&s, TrafficDirection::ClientToServer, first + 5);
            let data = data_of(&s, TrafficDirection::ClientToServer, first, b"GET /");

            if reset_first {
                assert_eq!(process(&mut s, &reset), Established);
                assert_eq!(process(&mut s, &data), Established);
            } else {
                assert_eq!(process(&mut s, &data), Established);
                assert_eq!(process(&mut s, &reset), Established);
            }

            assert!(s.has_ignored_reset());
        }
    }

    #[test]
    fn reset_in_a_segment_with_an_acknowledgment_does_not_move_the_other_direction() {
        let (_, mut s) = session(1, Established, 0);

        let mut decoy = segment_of(&s, TrafficDirection::ClientToServer, rst_ack());
        decoy.sequence_number = CLIENT_SYN + 500;
        decoy.ack_number = SERVER_SYN + 900;
        assert_eq!(process(&mut s, &decoy), Established);

        assert_eq!(process_next(&mut s, |s| reset_of(s, TrafficDirection::ServerToClient, SERVER_SYN + 1)), ClosedRst);
    }

    #[test]
    fn retransmitted_syn_ack_stays_syn_received() {
        assert_eq!(after_syn(vec![server(syn_ack()), server(syn_ack())]), SynReceived);

        assert_eq!(after_syn(vec![server(syn_ack()), client(syn())]), SynReceived);
    }

    #[test]
    fn late_syn_ack_does_not_reopen_the_handshake() {
        assert_eq!(after_syn(vec![server(syn_ack()), client(ack()), server(syn_ack())]), Established);

        for state in [Established, FinWait1, FinWait2] {
            let (_, mut s) = session(1, state.clone(), 0);
            assert_eq!(drive(&mut s, vec![server(syn_ack())]), state);
        }
    }

    #[test]
    fn handshake_and_fin_sequence_complete() {
        let (_, mut s) = session(1, SynSent, 0);

        assert_eq!(drive(&mut s, vec![server(syn_ack())]), SynReceived);
        assert_eq!(drive(&mut s, vec![client(ack())]), Established);
        assert_eq!(drive(&mut s, vec![client(psh_ack()), server(ack()), server(psh_ack())]), Established);

        assert_eq!(drive(&mut s, vec![client(fin_ack())]), FinWait1);
        assert_eq!(drive(&mut s, vec![server(ack())]), FinWait2);
        assert_eq!(drive(&mut s, vec![server(ack())]), ClosedFin);

        assert_eq!(
            after_syn(vec![
                server(syn_ack()), client(ack()), client(fin_ack()), server(ack()), server(fin_ack()), client(ack())
            ]),
            ClosedFin
        );
        assert_eq!(
            after_syn(vec![server(syn_ack()), client(ack()), client(fin_ack()), server(fin_ack()), client(ack())]),
            ClosedFin
        );
    }

    #[test]
    fn client_data_without_syn_ack_establishes() {
        // The tap may have missed the SYN ACK.
        assert_eq!(after_syn(vec![client(ack())]), Established);
        assert_eq!(after_syn(vec![client(psh_ack())]), Established);
    }

    #[test]
    fn syn_never_advances_an_existing_session() {
        for state in [SynSent, SynReceived, Established, FinWait1, FinWait2] {
            let (_, mut s) = session(1, state.clone(), 0);
            assert_eq!(drive(&mut s, vec![client(syn())]), state);
        }
    }

    #[test]
    fn syn_retransmissions_are_recognized() {
        let (_, unanswered) = session(1, SynSent, 0);
        let (_, answered) = session(2, SynReceived, 0);
        let (_, refused) = session(3, Refused, 0);
        let (_, established) = session(4, Established, 0);

        for s in [&unanswered, &answered, &refused] {
            assert!(is_syn_retransmission(&segment_of(s, TrafficDirection::ClientToServer, syn()), s));
        }

        assert!(!is_syn_retransmission(&segment_of(&unanswered, TrafficDirection::ClientToServer, ack()), &unanswered));
        assert!(!is_syn_retransmission(&segment_of(&unanswered, TrafficDirection::ServerToClient, syn_ack()), &unanswered));
        assert!(!is_syn_retransmission(&segment_of(&unanswered, TrafficDirection::ServerToClient, rst_ack()), &unanswered));
        assert!(!is_syn_retransmission(&segment_of(&unanswered, TrafficDirection::ServerToClient, syn()), &unanswered));
        assert!(!is_syn_retransmission(&segment_of(&established, TrafficDirection::ClientToServer, syn()), &established));
    }

    #[test]
    fn timeout_sweep_counts_timed_out_handshakes() {
        let t = table(vec![
            session(1, SynSent, 90),
            session(2, SynReceived, 90),
            session(3, SynSent, 30),
            session(4, Established, 1900),
            session(5, Refused, 5000)
        ]);
        let mut sessions = t.lock().unwrap();

        assert_eq!(timeout_sweep(&mut sessions, 1800, 60), 2);
        assert_eq!(state_of(&sessions, 4), ClosedTimeout);

        assert_eq!(timeout_sweep(&mut sessions, 1800, 60), 0);
    }

    #[test]
    fn closed_sessions_are_not_reopened() {
        let shapes: [fn() -> TcpFlags; 7] = [syn, syn_ack, ack, psh_ack, fin_ack, rst, rst_ack];

        for state in [ClosedFin, ClosedRst, ClosedTimeout, Refused] {
            for shape in shapes {
                let (_, mut s) = session(1, state.clone(), 0);
                assert_eq!(drive(&mut s, vec![client(shape())]), state);
                assert_eq!(drive(&mut s, vec![server(shape())]), state);
            }
        }
    }
}
