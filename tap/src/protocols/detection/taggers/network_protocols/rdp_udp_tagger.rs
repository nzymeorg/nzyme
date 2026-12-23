use std::collections::HashMap;
use std::net::IpAddr;
use byteorder::{BigEndian, ByteOrder};
use chrono::{DateTime, Duration, Utc};
use crate::helpers::encoding::to_hex;
use crate::protocols::parsers::l4_key::L4Key;
use crate::state::tables::udp_table::{UdpConversation, UdpConversationState};
use crate::wired::packets::{Datagram, GenericConnectionStatus, RdpUdpHandshake, RdpUdpMode, RdpUdpTransport};

const FEC_HEADER_LENGTH: usize = 8;
const SYNDATA_LENGTH: usize = 8;
const CORRELATION_ID_LENGTH: usize = 16;
const CORRELATION_ID_RESERVED_LENGTH: usize = 16;
const SYNDATAEX_LENGTH: usize = 4;
const COOKIE_HASH_LENGTH: usize = 32;

const MINIMUM_MTU: usize = 1132;
const MAXIMUM_MTU: usize = 1232;

const SOURCE_ACK_OF_SYN: u32 = 0xFFFF_FFFF;

const FLAG_SYN: u16 = 0x0001;
const FLAG_ACK: u16 = 0x0004;
const FLAG_SYNLOSSY: u16 = 0x0200;
const FLAG_CORRELATION_ID: u16 = 0x0800;
const FLAG_SYNEX: u16 = 0x1000;

// Congestion and delay notifications. They add nothing to a datagram.
const FLAGS_WITHOUT_PAYLOAD: u16 = 0x0020 | 0x0040 | 0x0400;

const VERSION_INFO_VALID: u16 = 0x0001;
const VERSION_1: u16 = 0x0001;
const VERSION_2: u16 = 0x0002;
const VERSION_3: u16 = 0x0101;

#[derive(Debug, Clone, PartialEq)]
pub enum RdpUdpHandshakeMessage {
    Syn(RdpUdpSyn),
    // With the sequence number of the SYN it answers.
    SynAck(RdpUdpSyn, u32)
}

#[derive(Debug, Clone, PartialEq)]
pub struct RdpUdpSyn {
    pub initial_sequence_number: u32,
    pub lossy: bool,
    pub upstream_mtu: u16,
    pub downstream_mtu: u16,
    pub correlation_id: Option<String>,
    // None for a version this parser does not know.
    pub version: Option<u8>
}

/*
 * A transport of RDP over UDP (MS-RDPEUDP) on the two sockets of a conversation. It lives on the conversation
 * because the handshake datagrams are too large for its buffers, and it moves to the next conversation of the same
 * sockets because an idle transport only sends a keepalive every few seconds, which the UDP table cuts apart.
 */
#[derive(Debug, Clone)]
pub struct RdpUdpTransportState {
    pub client_address: IpAddr,
    pub client_port: u16,
    pub syn: Option<RdpUdpSyn>,
    pub syn_ack: Option<RdpUdpSyn>,
    // The sequence number of the request the server answered.
    pub answered: Option<u32>,
    // Start of the conversation that had the handshake.
    pub established_at: DateTime<Utc>,
    pub bytes_count: u64,
    // What the last report of this transport said. A transport is reported again when it changed.
    pub reported: Option<RdpUdpTransportFingerprint>
}

pub type RdpUdpTransportFingerprint = (u64, RdpUdpHandshake, bool);

pub fn fingerprint(transport: &RdpUdpTransport) -> RdpUdpTransportFingerprint {
    (transport.bytes_count, transport.handshake, transport.terminated_at.is_some())
}

const MAX_TRANSPORTS_PER_REPORT: usize = 10_000;
// A single forged datagram asks for a transport, so that those nobody answered only get a part of a report.
const MAX_INCOMPLETE_TRANSPORTS_PER_REPORT: usize = 1_000;

// The transports that changed since they were reported last, for one report.
#[derive(Default)]
pub struct ChangedRdpUdpTransports {
    pub transports: Vec<RdpUdpTransport>,
    pub left_out: u64,
    incomplete: usize
}

impl ChangedRdpUdpTransports {

    // A transport that does not fit stays unreported, and is offered again with the next run.
    pub fn offer(&mut self, transport: RdpUdpTransport, state: &mut RdpUdpTransportState) {
        let fingerprint = fingerprint(&transport);
        if state.reported == Some(fingerprint) {
            return;
        }

        let incomplete = transport.handshake != RdpUdpHandshake::Completed;
        if self.transports.len() >= MAX_TRANSPORTS_PER_REPORT
            || (incomplete && self.incomplete >= MAX_INCOMPLETE_TRANSPORTS_PER_REPORT) {
            self.left_out += 1;
            return;
        }

        if incomplete {
            self.incomplete += 1;
        }

        state.reported = Some(fingerprint);
        self.transports.push(transport);
    }

}

impl RdpUdpTransportState {

    fn new(client_address: IpAddr, client_port: u16, established_at: DateTime<Utc>) -> Self {
        Self {
            client_address, client_port, syn: None, syn_ack: None, answered: None, established_at, bytes_count: 0,
            reported: None
        }
    }

    fn is_client(&self, address: IpAddr, port: u16) -> bool {
        self.client_address == address && self.client_port == port
    }

}

/*
 * Transports of conversations that ended. The UDP table ends a conversation after a minute of silence and the
 * protocol gives up on a peer after 65 seconds, so a transport can be alive when its conversation is gone.
 */
#[derive(Default)]
pub struct PausedRdpUdpTransports {
    transports: HashMap<L4Key, (Box<RdpUdpTransportState>, DateTime<Utc>)>,
    dropped: u64
}

impl PausedRdpUdpTransports {

    const LONGEST_PAUSE_SECONDS: i64 = 90;
    const MAX_TRANSPORTS: usize = 10_000;

    pub fn pause(&mut self, sockets: L4Key, transport: Box<RdpUdpTransportState>, last_datagram: DateTime<Utc>) {
        if self.transports.len() < Self::MAX_TRANSPORTS {
            self.transports.insert(sockets, (transport, last_datagram));
        } else {
            self.dropped += 1;
        }
    }

    // Transports that were not kept because the table was full, since the last call.
    pub fn take_dropped(&mut self) -> u64 {
        std::mem::take(&mut self.dropped)
    }

    pub fn resume(&mut self, sockets: &L4Key, now: DateTime<Utc>) -> Option<Box<RdpUdpTransportState>> {
        if self.transports.is_empty() {
            return None;
        }

        let (transport, last_datagram) = self.transports.remove(sockets)?;

        Self::alive(last_datagram, now).then_some(transport)
    }

    pub fn expire(&mut self, now: DateTime<Utc>) {
        self.transports.retain(|_, (_, last_datagram)| Self::alive(*last_datagram, now));
    }

    pub fn len(&self) -> usize {
        self.transports.len()
    }

    fn alive(last_datagram: DateTime<Utc>, now: DateTime<Utc>) -> bool {
        now - last_datagram <= Duration::seconds(Self::LONGEST_PAUSE_SECONDS)
    }

}

// Called for every datagram of a conversation, the first included.
pub fn observe(state: &mut Option<Box<RdpUdpTransportState>>,
               datagram: &Datagram,
               conversation_start: DateTime<Utc>) {
    match parse(&datagram.payload) {
        Some(RdpUdpHandshakeMessage::Syn(syn)) => {
            /*
             * The request again, or the request of an answer that is known already: datagrams of both directions
             * do not always arrive here in the order they were sent in.
             */
            let known = state.as_mut().filter(|s| {
                s.is_client(datagram.source_address, datagram.source_port) && match &s.syn {
                    Some(known) => known.initial_sequence_number == syn.initial_sequence_number,
                    None => s.answered == Some(syn.initial_sequence_number)
                }
            });

            match known {
                Some(transport) => {
                    transport.syn.get_or_insert(syn);
                },
                None => {
                    let mut transport = RdpUdpTransportState::new(
                        datagram.source_address, datagram.source_port, conversation_start
                    );
                    transport.syn = Some(syn);
                    *state = Some(Box::new(transport));
                }
            }
        },
        Some(RdpUdpHandshakeMessage::SynAck(syn_ack, acknowledged)) => {
            match state {
                Some(transport) => {
                    let answers = transport.is_client(datagram.destination_address, datagram.destination_port)
                        && transport.syn.as_ref().is_none_or(|syn| syn.initial_sequence_number == acknowledged);

                    if answers && transport.syn_ack.is_none() {
                        transport.syn_ack = Some(syn_ack);
                        transport.answered = Some(acknowledged);
                    }
                },
                None => {
                    let mut transport = RdpUdpTransportState::new(
                        datagram.destination_address, datagram.destination_port, conversation_start
                    );
                    transport.syn_ack = Some(syn_ack);
                    transport.answered = Some(acknowledged);
                    *state = Some(Box::new(transport));
                }
            }
        },
        None => {}
    }

    if let Some(transport) = state {
        transport.bytes_count += datagram.size as u64;
    }
}

pub fn tag(conversation: &UdpConversation) -> Option<RdpUdpTransport> {
    let state = conversation.rdp_udp.as_ref()?;

    let client_is_source = state.is_client(conversation.source_address, conversation.source_port);
    if !client_is_source && !state.is_client(conversation.destination_address, conversation.destination_port) {
        return None;
    }

    let (client_mac, server_mac, server_address, server_port) = if client_is_source {
        (&conversation.source_mac, &conversation.destination_mac,
         conversation.destination_address, conversation.destination_port)
    } else {
        (&conversation.destination_mac, &conversation.source_mac,
         conversation.source_address, conversation.source_port)
    };

    let handshake = match (&state.syn, &state.syn_ack) {
        (Some(_), Some(_)) => RdpUdpHandshake::Completed,
        (Some(_), None) => RdpUdpHandshake::Unanswered,
        _ => RdpUdpHandshake::NotObserved
    };

    // The client asks for a lossy transport. Without its request, an answer says so only when it repeats the flag.
    let mode = match (&state.syn, &state.syn_ack) {
        (Some(syn), _) => Some(if syn.lossy { RdpUdpMode::Lossy } else { RdpUdpMode::Reliable }),
        (None, Some(syn_ack)) if syn_ack.lossy => Some(RdpUdpMode::Lossy),
        _ => None
    };

    // The answer of the server holds what both sides use.
    let negotiated = state.syn_ack.as_ref().or(state.syn.as_ref())?;

    let connection_status = match conversation.state {
        UdpConversationState::Active => GenericConnectionStatus::Active,
        UdpConversationState::Closed => GenericConnectionStatus::Inactive
    };

    Some(RdpUdpTransport {
        mode,
        handshake,
        requested_version: state.syn.as_ref().and_then(|syn| syn.version),
        version: state.syn_ack.as_ref().and_then(|syn_ack| syn_ack.version),
        upstream_mtu: negotiated.upstream_mtu,
        downstream_mtu: negotiated.downstream_mtu,
        correlation_id: state.syn.as_ref().and_then(|syn| syn.correlation_id.clone()),
        connection_status,
        bytes_count: state.bytes_count,
        sockets: L4Key::new(state.client_address, state.client_port, server_address, server_port),
        source_mac: client_mac.clone(),
        destination_mac: server_mac.clone(),
        source_address: state.client_address,
        destination_address: server_address,
        source_port: state.client_port,
        destination_port: server_port,
        established_at: state.established_at,
        terminated_at: conversation.end_time,
        most_recent_segment_time: conversation.most_recent_segment_time
    })
}

/*
 * A SYN or SYN+ACK datagram: the header, the SYN data, a correlation identifier and version information where the
 * flags name them, and nothing but zeros up to the size both sides agreed to test the path with.
 */
pub fn parse(payload: &[u8]) -> Option<RdpUdpHandshakeMessage> {
    if payload.len() < MINIMUM_MTU || payload.len() > MAXIMUM_MTU {
        return None;
    }

    let source_ack = BigEndian::read_u32(&payload[0..4]);
    let flags = BigEndian::read_u16(&payload[6..8]);

    let known = FLAG_SYN | FLAG_ACK | FLAG_SYNLOSSY | FLAG_CORRELATION_ID | FLAG_SYNEX | FLAGS_WITHOUT_PAYLOAD;
    if flags & FLAG_SYN == 0 || flags & !known != 0 {
        return None;
    }

    let answer = flags & FLAG_ACK != 0;
    if !answer && source_ack != SOURCE_ACK_OF_SYN {
        return None;
    }

    let syn_data = &payload[FEC_HEADER_LENGTH..FEC_HEADER_LENGTH + SYNDATA_LENGTH];
    let initial_sequence_number = BigEndian::read_u32(&syn_data[0..4]);
    let upstream_mtu = BigEndian::read_u16(&syn_data[4..6]);
    let downstream_mtu = BigEndian::read_u16(&syn_data[6..8]);

    if !is_mtu(upstream_mtu) || !is_mtu(downstream_mtu) {
        return None;
    }

    let mut rest = &payload[FEC_HEADER_LENGTH + SYNDATA_LENGTH..];

    let mut correlation_id = None;
    if flags & FLAG_CORRELATION_ID != 0 {
        let (id, after) = rest.split_at(CORRELATION_ID_LENGTH);
        let (reserved, after) = after.split_at(CORRELATION_ID_RESERVED_LENGTH);

        if !is_zero(reserved) {
            return None;
        }

        correlation_id = Some(to_hex(id));
        rest = after;
    }

    let mut version = Some(1);
    if flags & FLAG_SYNEX != 0 {
        let (extended, after) = rest.split_at(SYNDATAEX_LENGTH);
        rest = after;

        if BigEndian::read_u16(&extended[0..2]) & VERSION_INFO_VALID != 0 {
            version = match BigEndian::read_u16(&extended[2..4]) {
                VERSION_1 => Some(1),
                VERSION_2 => Some(2),
                VERSION_3 => {
                    // A client proves with a hash that it knows the cookie the server sent it over TCP.
                    if !answer {
                        rest = &rest[COOKIE_HASH_LENGTH..];
                    }

                    Some(3)
                },
                _ => None
            };
        }
    }

    // Padding. A version this parser does not know may have put something in front of it.
    if version.is_some() && !is_zero(rest) {
        return None;
    }

    let syn = RdpUdpSyn {
        initial_sequence_number,
        lossy: flags & FLAG_SYNLOSSY != 0,
        upstream_mtu,
        downstream_mtu,
        correlation_id,
        version
    };

    Some(if answer {
        RdpUdpHandshakeMessage::SynAck(syn, source_ack)
    } else {
        RdpUdpHandshakeMessage::Syn(syn)
    })
}

fn is_mtu(value: u16) -> bool {
    (MINIMUM_MTU..=MAXIMUM_MTU).contains(&(value as usize))
}

fn is_zero(bytes: &[u8]) -> bool {
    bytes.iter().all(|byte| *byte == 0)
}

#[cfg(test)]
mod tests {
    use std::collections::HashSet;
    use std::sync::Mutex;
    use super::*;

    const CLIENT: (&str, u16) = ("10.0.0.5", 50123);
    const SERVER: (&str, u16) = ("10.0.0.9", 3389);

    fn padded(head: &str, length: usize) -> Vec<u8> {
        let mut datagram: Vec<u8> = head.split_whitespace()
            .flat_map(|part| (0..part.len()).step_by(2).map(move |i| u8::from_str_radix(&part[i..i + 2], 16).unwrap()))
            .collect();
        datagram.resize(length, 0);
        datagram
    }

    // The example datagrams of the specification, sections 4.1.1 and 4.1.2.
    fn example_syn() -> Vec<u8> {
        padded("ffffffff 0400 0a01 00000042 04d0 04d0 d235ac43894142dab10edd6887f7f9fb", 1232)
    }

    fn example_syn_ack() -> Vec<u8> {
        padded("00000042 0400 0005 00000042 04d0 04d0", 1232)
    }

    fn datagram(from: (&str, u16), to: (&str, u16), payload: Vec<u8>) -> Datagram {
        let (source_address, destination_address): (IpAddr, IpAddr) = (from.0.parse().unwrap(), to.0.parse().unwrap());

        Datagram {
            session_key: L4Key::new(source_address, from.1, destination_address, to.1),
            source_mac: None,
            destination_mac: None,
            source_address,
            destination_address,
            source_port: from.1,
            destination_port: to.1,
            size: payload.len() as u32 + 42,
            payload,
            timestamp: Utc::now(),
            tags: Mutex::new(HashSet::new())
        }
    }

    fn observed(datagrams: Vec<Datagram>) -> Option<Box<RdpUdpTransportState>> {
        let mut state = None;
        for d in &datagrams {
            observe(&mut state, d, d.timestamp);
        }

        state
    }

    #[test]
    fn syn_of_the_specification() {
        assert_eq!(parse(&example_syn()), Some(RdpUdpHandshakeMessage::Syn(RdpUdpSyn {
            initial_sequence_number: 0x42,
            lossy: true,
            upstream_mtu: 1232,
            downstream_mtu: 1232,
            correlation_id: Some("d235ac43894142dab10edd6887f7f9fb".to_string()),
            version: Some(1)
        })));
    }

    #[test]
    fn syn_ack_of_the_specification() {
        assert_eq!(parse(&example_syn_ack()), Some(RdpUdpHandshakeMessage::SynAck(RdpUdpSyn {
            initial_sequence_number: 0x42,
            lossy: false,
            upstream_mtu: 1232,
            downstream_mtu: 1232,
            correlation_id: None,
            version: Some(1)
        }, 0x42)));
    }

    #[test]
    fn versions() {
        let version = |head: &str| match parse(&padded(head, 1232)) {
            Some(RdpUdpHandshakeMessage::Syn(syn)) | Some(RdpUdpHandshakeMessage::SynAck(syn, _)) => syn.version,
            None => panic!("Not a handshake datagram.")
        };

        assert_eq!(version("ffffffff 0040 1001 00000001 04d0 04d0 0001 0002"), Some(2));
        assert_eq!(version("ffffffff 0040 1001 00000001 04d0 04d0 0000 0002"), Some(1));
        assert_eq!(version(&format!("ffffffff 0040 1001 00000001 04d0 04d0 0001 0101 {}", "ab".repeat(32))), Some(3));
        assert_eq!(version("00000001 0040 1005 00000007 04d0 04d0 0001 0101"), Some(3));
        assert_eq!(version("ffffffff 0040 1001 00000001 04d0 04d0 0001 0102 aabbccdd"), None);

        // The hash of the cookie belongs to the request of a client only.
        assert!(parse(&padded(&format!("00000001 0040 1005 00000007 04d0 04d0 0001 0101 {}", "ab".repeat(32)), 1232))
            .is_none());
    }

    #[test]
    fn smaller_path_sizes() {
        assert!(parse(&padded("ffffffff 0040 0001 00000001 046c 04d0", 1132)).is_some());
        assert!(parse(&padded("ffffffff 0040 0001 00000001 046c 04d0", 1131)).is_none());
        assert!(parse(&padded("ffffffff 0040 0001 00000001 04d0 04d0", 1233)).is_none());
        assert!(parse(&padded("ffffffff 0040 0001 00000001 046b 04d0", 1232)).is_none());
        assert!(parse(&padded("ffffffff 0040 0001 00000001 04d0 04d1", 1232)).is_none());
    }

    #[test]
    fn other_datagrams_are_no_handshake() {
        // An acknowledgment and data.
        assert!(parse(&padded("00000042 0040 000c 0001 0000 00000043 00000043", 1232)).is_none());

        // A request without the sequence number that marks one.
        assert!(parse(&padded("00000000 0040 0001 00000001 04d0 04d0", 1232)).is_none());

        // Data behind the SYN data that no flag names.
        let mut noise = example_syn_ack();
        noise[700] = 1;
        assert!(parse(&noise).is_none());

        let mut reserved = example_syn();
        reserved[40] = 1;
        assert!(parse(&reserved).is_none());

        // Flags that put other structures into a datagram.
        assert!(parse(&padded("ffffffff 0040 0009 00000001 04d0 04d0", 1232)).is_none());
        assert!(parse(&padded("ffffffff 0040 0101 00000001 04d0 04d0", 1232)).is_none());

        assert!(parse(&[]).is_none());
        assert!(parse(&[0xff; 1232]).is_none());
        assert!(parse(&[0x00; 1232]).is_none());
    }

    #[test]
    fn answered_request_is_a_transport_of_the_client() {
        let state = observed(vec![
            datagram(CLIENT, SERVER, example_syn()),
            datagram(SERVER, CLIENT, example_syn_ack()),
            datagram(CLIENT, SERVER, vec![1; 60])
        ]).unwrap();

        assert_eq!((state.client_address.to_string(), state.client_port), ("10.0.0.5".to_string(), 50123));
        assert!(state.syn.is_some() && state.syn_ack.is_some());
        assert_eq!(state.bytes_count, 1274 + 1274 + 102);
    }

    #[test]
    fn repeated_request_is_the_same_transport() {
        let first = datagram(CLIENT, SERVER, example_syn());
        let mut state = None;
        observe(&mut state, &first, first.timestamp);
        let established_at = state.as_ref().unwrap().established_at;

        let again = datagram(CLIENT, SERVER, example_syn());
        observe(&mut state, &again, again.timestamp + chrono::Duration::seconds(1));
        observe(&mut state, &datagram(SERVER, CLIENT, example_syn_ack()), again.timestamp);

        let state = state.unwrap();
        assert_eq!(state.established_at, established_at);
        assert_eq!(state.bytes_count, 3 * 1274);
        assert!(state.syn_ack.is_some());
    }

    #[test]
    fn another_request_starts_another_transport() {
        let state = observed(vec![
            datagram(CLIENT, SERVER, example_syn()),
            datagram(SERVER, CLIENT, example_syn_ack()),
            datagram(CLIENT, SERVER, padded("ffffffff 0040 0001 00000099 04d0 04d0", 1232))
        ]).unwrap();

        assert_eq!(state.syn.unwrap().initial_sequence_number, 0x99);
        assert!(state.syn_ack.is_none());
        assert_eq!(state.bytes_count, 1274);
    }

    #[test]
    fn answer_to_another_request_is_not_taken() {
        let state = observed(vec![
            datagram(CLIENT, SERVER, example_syn()),
            datagram(SERVER, CLIENT, padded("00000041 0400 0005 00000042 04d0 04d0", 1232)),
            datagram(CLIENT, SERVER, example_syn_ack())
        ]).unwrap();

        assert!(state.syn_ack.is_none());
    }

    #[test]
    fn answer_alone_names_the_client() {
        let state = observed(vec![datagram(SERVER, CLIENT, example_syn_ack())]).unwrap();

        assert_eq!((state.client_address.to_string(), state.client_port), ("10.0.0.5".to_string(), 50123));
        assert!(state.syn.is_none());
    }

    #[test]
    fn answer_that_arrives_before_its_request() {
        let state = observed(vec![
            datagram(SERVER, CLIENT, example_syn_ack()),
            datagram(CLIENT, SERVER, example_syn()),
            datagram(CLIENT, SERVER, vec![1; 60])
        ]).unwrap();

        assert_eq!((state.client_address.to_string(), state.client_port), ("10.0.0.5".to_string(), 50123));
        assert!(state.syn.is_some() && state.syn_ack.is_some());
        assert_eq!(state.bytes_count, 1274 + 1274 + 102);

        // An answer to another request stays alone.
        let state = observed(vec![
            datagram(SERVER, CLIENT, padded("00000041 0400 0005 00000042 04d0 04d0", 1232)),
            datagram(CLIENT, SERVER, example_syn())
        ]).unwrap();

        assert!(state.syn.is_some() && state.syn_ack.is_none());
        assert_eq!(state.bytes_count, 1274);
    }

    #[test]
    fn nothing_without_a_handshake() {
        assert!(observed(vec![datagram(CLIENT, SERVER, vec![7; 1232]), datagram(SERVER, CLIENT, vec![0; 20])]).is_none());
    }

    #[test]
    fn paused_transport_is_kept_for_as_long_as_the_protocol_keeps_it() {
        let d = datagram(CLIENT, SERVER, example_syn());
        let transport = || observed(vec![datagram(CLIENT, SERVER, example_syn())]).unwrap();
        let start = d.timestamp;

        let mut paused = PausedRdpUdpTransports::default();
        paused.pause(d.session_key.clone(), transport(), start);
        assert!(paused.resume(&d.session_key, start + Duration::seconds(66)).is_some());
        assert_eq!(paused.len(), 0);

        paused.pause(d.session_key.clone(), transport(), start);
        assert!(paused.resume(&d.session_key, start + Duration::seconds(91)).is_none());
        assert_eq!(paused.len(), 0);

        paused.pause(d.session_key.clone(), transport(), start);
        paused.expire(start + Duration::seconds(90));
        assert_eq!(paused.len(), 1);
        paused.expire(start + Duration::seconds(91));
        assert_eq!(paused.len(), 0);

        let other = datagram(("10.0.0.6", 50123), SERVER, example_syn());
        paused.pause(d.session_key.clone(), transport(), start);
        assert!(paused.resume(&other.session_key, start).is_none());
        assert_eq!(paused.len(), 1);
    }

    fn transport(handshake: RdpUdpHandshake, bytes_count: u64) -> RdpUdpTransport {
        let (source_address, destination_address): (IpAddr, IpAddr) = (CLIENT.0.parse().unwrap(), SERVER.0.parse().unwrap());

        RdpUdpTransport {
            mode: None,
            handshake,
            requested_version: None,
            version: None,
            upstream_mtu: 1232,
            downstream_mtu: 1232,
            correlation_id: None,
            connection_status: GenericConnectionStatus::Active,
            bytes_count,
            sockets: L4Key::new(source_address, CLIENT.1, destination_address, SERVER.1),
            source_mac: None,
            destination_mac: None,
            source_address,
            destination_address,
            source_port: CLIENT.1,
            destination_port: SERVER.1,
            established_at: Utc::now(),
            terminated_at: None,
            most_recent_segment_time: Utc::now()
        }
    }

    #[test]
    fn a_transport_is_reported_when_it_changed() {
        let mut state = observed(vec![datagram(CLIENT, SERVER, example_syn())]).unwrap();

        let mut first = ChangedRdpUdpTransports::default();
        first.offer(transport(RdpUdpHandshake::Unanswered, 1232), &mut state);
        assert_eq!(first.transports.len(), 1);

        let mut second = ChangedRdpUdpTransports::default();
        second.offer(transport(RdpUdpHandshake::Unanswered, 1232), &mut state);
        assert!(second.transports.is_empty());
        assert_eq!(second.left_out, 0);

        second.offer(transport(RdpUdpHandshake::Completed, 1232), &mut state);
        second.offer(transport(RdpUdpHandshake::Completed, 5000), &mut state);
        let mut closed = transport(RdpUdpHandshake::Completed, 5000);
        closed.terminated_at = Some(Utc::now());
        second.offer(closed, &mut state);
        assert_eq!(second.transports.len(), 3);
    }

    #[test]
    fn requests_nobody_answered_leave_room_for_transports_that_exist() {
        let state = || *observed(vec![datagram(CLIENT, SERVER, example_syn())]).unwrap();
        let mut changed = ChangedRdpUdpTransports::default();

        let mut unanswered: Vec<RdpUdpTransportState> = (0..MAX_INCOMPLETE_TRANSPORTS_PER_REPORT + 5).map(|_| state()).collect();
        for state in unanswered.iter_mut() {
            changed.offer(transport(RdpUdpHandshake::Unanswered, 1232), state);
        }

        assert_eq!(changed.transports.len(), MAX_INCOMPLETE_TRANSPORTS_PER_REPORT);
        assert_eq!(changed.left_out, 5);
        // What was left out is offered again by the next run.
        assert_eq!(unanswered.iter().filter(|state| state.reported.is_none()).count(), 5);

        let mut completed: Vec<RdpUdpTransportState> = (0..MAX_TRANSPORTS_PER_REPORT).map(|_| state()).collect();
        for state in completed.iter_mut() {
            changed.offer(transport(RdpUdpHandshake::Completed, 1232), state);
        }

        assert_eq!(changed.transports.len(), MAX_TRANSPORTS_PER_REPORT);
        assert_eq!(changed.left_out, 5 + MAX_INCOMPLETE_TRANSPORTS_PER_REPORT as u64);
    }

    #[test]
    fn parser_survives_arbitrary_datagrams() {
        let mut seed: u64 = 0x9E3779B97F4A7C15;
        let mut next = move || {
            seed = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
            (seed >> 33) as u32
        };

        for _ in 0..200_000 {
            let mut d = if next() % 2 == 0 { example_syn() } else { example_syn_ack() };
            d.truncate(1100 + (next() % 140) as usize);

            for _ in 0..(next() % 6) {
                let position = if next() % 2 == 0 { next() as usize % 96 } else { next() as usize % d.len() };
                if position < d.len() {
                    d[position] = next() as u8;
                }
            }

            parse(&d);
        }
    }

}
