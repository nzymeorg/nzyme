use std::collections::{BTreeMap, BTreeSet, HashMap, VecDeque};
use std::hash::{BuildHasher, RandomState};
use std::mem;
use std::net::{IpAddr, Ipv6Addr};
use std::ops::Bound::Excluded;
use chrono::{DateTime, Duration, Utc};
use crate::protocols::parsers::ipv6_parser;
use crate::wired::packets::{FragmentIdentification, IpPacket};

// Not shorter than receivers wait (Linux 30 s for IPv4, 60 s for IPv6), or a late fragment gets past the tap only.
const TIMEOUT_SECONDS: i64 = 60;
const MAX_PACKETS: usize = 4096;
const MAX_PACKET_LENGTH: usize = 65_535;

const MAX_BUFFERED_BYTES: usize = 16 * 1024 * 1024;
const PACKET_COST: usize = 1024;
const RANGE_COST: usize = 128;

const FLOOD_SHARE: usize = MAX_BUFFERED_BYTES / 64;

// A mirror port can deliver every fragment twice. The second copy of the one that completed a packet comes too late.
const COPY_WINDOW_SECONDS: i64 = 2;
const MAX_REMEMBERED_PACKETS: usize = 1024;
const MAX_REMEMBERED_FRAGMENTS: usize = 64;

#[derive(Debug, Clone, PartialEq, Eq, Hash)]
struct Key {
    source: IpAddr,
    destination: IpAddr,
    // Always 0 for IPv6, where the fragments of a packet can name different next headers (RFC 8200, 4.5).
    protocol: u8,
    identification: FragmentIdentification
}

// Offset and hash of the payload of a fragment.
type Piece = (usize, u64);

struct Pending {
    sequence: u64,
    started: DateTime<Utc>,
    head: Option<IpPacket>,
    ranges: BTreeMap<usize, Vec<u8>>,
    length: Option<usize>,
    buffered: usize,
    fragments: u64,
    // None for a packet in more fragments than are remembered.
    pieces: Option<Vec<Piece>>
}

struct Completed {
    at: DateTime<Utc>,
    pieces: Vec<Piece>
}

enum Fit {
    New,
    Duplicate,
    Conflict
}

enum End {
    TimedOut,
    Evicted,
    Discarded
}

#[derive(Default)]
struct Sender {
    cost: usize,
    packets: BTreeSet<u64>
}

#[derive(Debug, Default, Clone, PartialEq, Eq)]
pub struct ReassemblyCounters {
    pub completed: u64,
    pub timed_out: u64,
    pub evicted: u64,
    pub discarded: u64,
    pub dropped_fragments_ipv4: u64,
    pub dropped_fragments_ipv6: u64
}

#[derive(Debug, Default, Clone, PartialEq, Eq)]
pub struct ReassemblyMetrics {
    pub counters: ReassemblyCounters,
    pub pending_packets: usize,
    pub pending_bytes: usize
}

#[derive(Default)]
pub struct IpReassembler {
    pending: HashMap<Key, Pending>,
    order: BTreeMap<u64, Key>,
    next_sequence: u64,
    cost: usize,
    senders: HashMap<IpAddr, Sender>,
    senders_by_cost: BTreeSet<(usize, IpAddr)>,
    incomplete: Vec<IpPacket>,
    completed: HashMap<Key, Completed>,
    completed_order: VecDeque<(DateTime<Utc>, Key)>,
    // Keyed per process, so that nobody can prepare two payloads with the same hash.
    hasher: RandomState,
    counters: ReassemblyCounters
}

impl IpReassembler {

    pub fn offer(&mut self, mut fragment: IpPacket) -> Option<IpPacket> {
        let now = fragment.timestamp;
        self.expire(now);

        let Some(identification) = fragment.fragment_identification else {
            self.count_dropped_fragments(fragment.source_address.is_ipv6(), 1);
            return None;
        };

        let ipv6 = matches!(identification, FragmentIdentification::Ipv6(_));
        let key = Key {
            source: fragment.source_address,
            destination: fragment.destination_address,
            protocol: if ipv6 { 0 } else { fragment.protocol },
            identification
        };

        let last = !fragment.more_fragments;
        let offset = usize::from(fragment.fragment_offset) * 8;
        let mut data = mem::take(&mut fragment.payload);
        let empty = data.is_empty();

        // Every fragment but the last carries a multiple of eight bytes. Linux cuts an IPv4 one down and drops an IPv6 one.
        if !last && data.len() % 8 != 0 {
            if ipv6 {
                data.clear();
            } else {
                data.truncate(data.len() & !7);
            }
        }

        let end = offset + data.len();
        let too_long = end + if ipv6 { 0 } else { fragment.header_length } > MAX_PACKET_LENGTH;

        if data.is_empty() || too_long {
            self.count_dropped_fragments(ipv6, 1);

            // Linux ends an IPv4 packet over such a fragment. An IPv6 packet only ends over a fragment without payload.
            if !ipv6 || empty {
                self.give_up(&key, End::Discarded);
            }

            return None;
        }

        let piece: Piece = (offset, self.hasher.hash_one((&data, last)));

        match self.pending.get_mut(&key) {
            Some(pending) => match pending.fit(offset, end, last) {
                Fit::Duplicate => {
                    // Like Linux: a copy can tell where the packet ends, but does not complete it.
                    if last {
                        pending.length = Some(end);
                    }

                    return None;
                },
                Fit::Conflict => {
                    self.count_dropped_fragments(ipv6, 1);
                    self.give_up(&key, End::Discarded);
                    return None;
                },
                Fit::New => {}
            },
            None => {
                if self.completed.get(&key).is_some_and(|completed| completed.pieces.contains(&piece)) {
                    return None;
                }
            }
        }

        let for_new_packet = !self.pending.contains_key(&key);
        self.make_room(data.len() + RANGE_COST + if for_new_packet { PACKET_COST } else { 0 }, for_new_packet);

        // Making room can end the packet of this fragment as well.
        if !self.pending.contains_key(&key) {
            let sequence = self.next_sequence;
            self.next_sequence += 1;
            self.order.insert(sequence, key.clone());

            self.pending.insert(key.clone(), Pending {
                sequence,
                started: now,
                head: None,
                ranges: BTreeMap::new(),
                length: None,
                buffered: 0,
                fragments: 0,
                pieces: Some(Vec::new())
            });
            self.account(&key, sequence, 0, PACKET_COST);
        }

        let pending = self.pending.get_mut(&key)?;
        let cost_before = pending.cost();

        pending.insert(offset, data);
        pending.fragments += 1;

        match &mut pending.pieces {
            Some(pieces) if pieces.len() < MAX_REMEMBERED_FRAGMENTS => pieces.push(piece),
            _ => pending.pieces = None
        }

        if last {
            pending.length = Some(end);
        }

        if offset == 0 && pending.head.is_none() {
            pending.head = Some(fragment);
        }

        let (sequence, cost_after, complete) = (pending.sequence, pending.cost(), pending.is_complete());
        self.account(&key, sequence, cost_before, cost_after);

        if complete {
            self.finish(&key, now)
        } else {
            None
        }
    }

    pub fn expire(&mut self, now: DateTime<Utc>) {
        let cutoff = now - Duration::seconds(TIMEOUT_SECONDS);

        while let Some((_, key)) = self.order.first_key_value() {
            if self.pending.get(key).is_some_and(|pending| pending.started > cutoff) {
                break;
            }

            let key = key.clone();
            if !self.give_up(&key, End::TimedOut) {
                self.start_over();
                break;
            }
        }

        let cutoff = now - Duration::seconds(COPY_WINDOW_SECONDS);

        while let Some((at, _)) = self.completed_order.front() {
            if *at > cutoff && self.completed_order.len() <= MAX_REMEMBERED_PACKETS {
                break;
            }

            if let Some((at, key)) = self.completed_order.pop_front() {
                // A packet with the same key may have completed since.
                if self.completed.get(&key).is_some_and(|completed| completed.at == at) {
                    self.completed.remove(&key);
                }
            }
        }
    }

    pub fn metrics(&mut self, now: DateTime<Utc>) -> ReassemblyMetrics {
        self.expire(now);

        ReassemblyMetrics {
            counters: self.counters.clone(),
            pending_packets: self.pending.len(),
            pending_bytes: self.cost
        }
    }

    pub fn start_over(&mut self) {
        let counters = mem::take(&mut self.counters);
        *self = Self::default();
        self.counters = counters;
    }

    pub fn take_incomplete(&mut self) -> Vec<IpPacket> {
        mem::take(&mut self.incomplete)
    }

    // Unix milliseconds from which there is something to do without a new fragment.
    pub fn due(&self) -> i64 {
        if !self.incomplete.is_empty() {
            return i64::MIN;
        }

        self.order.first_key_value()
            .and_then(|(_, key)| self.pending.get(key))
            .map_or(i64::MAX, |oldest| (oldest.started + Duration::seconds(TIMEOUT_SECONDS)).timestamp_millis())
    }

    fn make_room(&mut self, cost: usize, for_new_packet: bool) {
        while (for_new_packet && self.pending.len() >= MAX_PACKETS) || self.cost + cost > MAX_BUFFERED_BYTES {
            let Some(key) = self.next_to_evict() else {
                break;
            };

            if !self.give_up(&key, End::Evicted) {
                self.start_over();
                break;
            }
        }
    }

    fn next_to_evict(&self) -> Option<Key> {
        let of_flooding_sender = self.senders_by_cost.last()
            .filter(|(cost, _)| *cost > FLOOD_SHARE)
            .and_then(|(_, address)| self.senders.get(address))
            .and_then(|sender| sender.packets.first());

        let sequence = of_flooding_sender.or_else(|| self.order.first_key_value().map(|(sequence, _)| sequence))?;

        self.order.get(sequence).cloned()
    }

    // False without a pending packet of that key. The loops over the order and the senders end on it.
    fn give_up(&mut self, key: &Key, end: End) -> bool {
        let Some(pending) = self.remove(key) else {
            return false;
        };

        match end {
            End::TimedOut => self.counters.timed_out += 1,
            End::Evicted => self.counters.evicted += 1,
            End::Discarded => self.counters.discarded += 1
        }

        self.count_dropped_fragments(key.is_ipv6(), pending.fragments);

        if let Some(incomplete) = Self::incomplete(key, pending) {
            self.incomplete.push(incomplete);
        }

        true
    }

    /*
     * What is held from the start of a packet that did not complete. It keeps the marks of a first fragment, and
     * the parsers tell by them that it is not what a receiver read.
     */
    fn incomplete(key: &Key, mut pending: Pending) -> Option<IpPacket> {
        let mut packet = pending.head.take()?;
        let mut data = pending.ranges.remove(&0)?;

        if key.is_ipv6() {
            let upper_layer = ipv6_parser::upper_layer_of_reassembled(packet.protocol, &data).ok()?;
            packet.protocol = upper_layer.protocol;
            packet.header_length += upper_layer.payload_start;
            data.drain(..upper_layer.payload_start);
        }

        packet.total_length = packet.header_length + data.len();
        packet.size = packet.total_length as u32;
        packet.payload = data;

        Some(packet)
    }

    fn account(&mut self, key: &Key, sequence: u64, before: usize, after: usize) {
        self.cost = self.cost.saturating_sub(before) + after;

        let address = sender_of(key.source);
        let sender = self.senders.entry(address).or_default();
        self.senders_by_cost.remove(&(sender.cost, address));
        sender.cost = sender.cost.saturating_sub(before) + after;

        if after == 0 {
            sender.packets.remove(&sequence);
        } else {
            sender.packets.insert(sequence);
        }

        if sender.packets.is_empty() {
            self.senders.remove(&address);
        } else {
            self.senders_by_cost.insert((sender.cost, address));
        }
    }

    fn finish(&mut self, key: &Key, timestamp: DateTime<Utc>) -> Option<IpPacket> {
        let mut pending = self.remove(key)?;
        let (Some(mut whole), Some(mut data)) = (pending.head.take(), pending.ranges.remove(&0)) else {
            self.count_discarded(key, pending.fragments);
            return None;
        };

        if key.is_ipv6() {
            // Headers in front of the fragment header count toward the length of the whole packet.
            let unfragmentable = whole.header_length.saturating_sub(ipv6_parser::HEADER_LENGTH + 8);
            let upper_layer = ipv6_parser::upper_layer_of_reassembled(whole.protocol, &data);

            match upper_layer {
                Ok(upper_layer) if unfragmentable + data.len() <= MAX_PACKET_LENGTH => {
                    whole.protocol = upper_layer.protocol;
                    whole.source_routed |= upper_layer.source_routed;
                    whole.header_length += upper_layer.payload_start;
                    data.drain(..upper_layer.payload_start);
                },
                _ => {
                    self.count_discarded(key, pending.fragments);
                    return None;
                }
            }
        }

        whole.total_length = whole.header_length + data.len();
        whole.size = whole.total_length as u32;
        whole.payload = data;
        whole.more_fragments = false;
        whole.fragment_offset = 0;
        whole.fragment_identification = None;
        whole.timestamp = timestamp;

        self.counters.completed += 1;

        match pending.pieces {
            Some(pieces) => {
                self.completed.insert(key.clone(), Completed { at: timestamp, pieces });
                self.completed_order.push_back((timestamp, key.clone()));
            },
            None => { self.completed.remove(key); }
        }

        Some(whole)
    }

    fn remove(&mut self, key: &Key) -> Option<Pending> {
        let pending = self.pending.remove(key)?;

        self.order.remove(&pending.sequence);
        self.account(key, pending.sequence, pending.cost(), 0);

        Some(pending)
    }

    fn count_discarded(&mut self, key: &Key, fragments: u64) {
        self.counters.discarded += 1;
        self.count_dropped_fragments(key.is_ipv6(), fragments);
    }

    fn count_dropped_fragments(&mut self, ipv6: bool, fragments: u64) {
        if ipv6 {
            self.counters.dropped_fragments_ipv6 += fragments;
        } else {
            self.counters.dropped_fragments_ipv4 += fragments;
        }
    }

}

impl Key {

    fn is_ipv6(&self) -> bool {
        matches!(self.identification, FragmentIdentification::Ipv6(_))
    }

}

fn sender_of(address: IpAddr) -> IpAddr {
    match address {
        IpAddr::V6(address) => IpAddr::V6(Ipv6Addr::from(u128::from(address) & !u128::from(u64::MAX))),
        address => address
    }
}

impl Pending {

    fn cost(&self) -> usize {
        PACKET_COST + self.ranges.len() * RANGE_COST + self.buffered
    }

    /*
     * What Linux does with a fragment (inet_frag_queue_insert): one that lies within data that is already here
     * is a duplicate and ignored, any other overlap ends the whole packet. Receivers that would instead prefer
     * one of two overlapping copies do not agree on which, so no copy can be trusted.
     */
    fn fit(&self, offset: usize, end: usize, last: bool) -> Fit {
        if last {
            if self.length.is_some_and(|length| length != end) {
                return Fit::Conflict;
            }

            let held_until = self.ranges.last_key_value().map_or(0, |(start, held)| start + held.len());
            if held_until > end {
                return Fit::Conflict;
            }
        } else if self.length.is_some_and(|length| end > length) {
            return Fit::Conflict;
        }

        if let Some((start, held)) = self.ranges.range(..=offset).next_back() {
            let held_end = start + held.len();

            if held_end >= end {
                return Fit::Duplicate;
            }

            if held_end > offset {
                return Fit::Conflict;
            }
        }

        if self.ranges.range((Excluded(offset), Excluded(end))).next().is_some() {
            return Fit::Conflict;
        }

        Fit::New
    }

    fn insert(&mut self, offset: usize, data: Vec<u8>) {
        let end = offset + data.len();

        let before = self.ranges.range(..offset).next_back()
            .filter(|(start, held)| **start + held.len() == offset)
            .map(|(start, _)| *start);
        let following = self.ranges.remove(&end);

        self.buffered += data.len();

        let held = match before {
            Some(before) => {
                let held = self.ranges.entry(before).or_default();
                held.extend_from_slice(&data);
                held
            },
            None => self.ranges.entry(offset).or_insert(data)
        };

        if let Some(following) = following {
            held.extend_from_slice(&following);
        }
    }

    fn is_complete(&self) -> bool {
        match (self.length, self.ranges.first_key_value()) {
            (Some(length), Some((0, held))) => held.len() == length,
            _ => false
        }
    }

}

#[cfg(test)]
mod tests {
    use std::net::{Ipv4Addr, Ipv6Addr};
    use chrono::TimeZone;
    use crate::protocols::parsers::{ipv4_parser, tcp::tcp_parser, udp_parser};
    use crate::protocols::tools::checksum;
    use super::*;

    const UDP: u8 = 17;

    fn at(seconds: i64) -> DateTime<Utc> {
        Utc.with_ymd_and_hms(2026, 12, 4, 12, 0, 0).unwrap() + Duration::seconds(seconds)
    }

    fn payload(length: usize) -> Vec<u8> {
        (0..length).map(|i| (i * 31 + i / 251) as u8).collect()
    }

    fn fragment_from(source: Ipv4Addr, identification: u16, data: &[u8], offset: usize, more: bool, seconds: i64) -> IpPacket {
        assert_eq!(offset % 8, 0);

        IpPacket {
            source_mac: Some("aa:bb:cc:dd:ee:01".to_string()),
            destination_mac: Some("aa:bb:cc:dd:ee:02".to_string()),
            header_length: 20,
            total_length: 20 + data.len(),
            source_address: IpAddr::V4(source),
            destination_address: IpAddr::V4(Ipv4Addr::new(10, 0, 0, 2)),
            ttl: 64,
            ip_tos: 0,
            df: Some(false),
            more_fragments: more,
            fragment_offset: (offset / 8) as u16,
            identification: Some(identification),
            fragment_identification: Some(FragmentIdentification::Ipv4(identification)),
            source_routed: false,
            protocol: UDP,
            payload: data.to_vec(),
            size: 34 + data.len() as u32,
            timestamp: at(seconds)
        }
    }

    fn fragment(identification: u16, data: &[u8], offset: usize, more: bool) -> IpPacket {
        fragment_from(Ipv4Addr::new(10, 0, 0, 1), identification, data, offset, more, 0)
    }

    fn fragments(identification: u16, data: &[u8], size: usize) -> Vec<IpPacket> {
        let chunks: Vec<&[u8]> = data.chunks(size).collect();
        chunks.iter().enumerate()
            .map(|(i, chunk)| fragment(identification, chunk, i * size, i + 1 < chunks.len()))
            .collect()
    }

    fn offer_all(reassembler: &mut IpReassembler, fragments: Vec<IpPacket>) -> Vec<IpPacket> {
        fragments.into_iter().filter_map(|fragment| reassembler.offer(fragment)).collect()
    }

    fn counters(reassembler: &mut IpReassembler) -> ReassemblyCounters {
        reassembler.metrics(at(0)).counters
    }

    fn assert_nothing_pending(reassembler: &mut IpReassembler) {
        let metrics = reassembler.metrics(at(0));
        assert_eq!(metrics.pending_packets, 0);
        assert_eq!(metrics.pending_bytes, 0);
        assert!(reassembler.order.is_empty());
    }

    #[test]
    fn fragments_in_order() {
        let data = payload(4000);
        let mut r = IpReassembler::default();
        let whole = offer_all(&mut r, fragments(7, &data, 1480));

        assert_eq!(whole.len(), 1);
        assert_eq!(whole[0].payload, data);
        assert_eq!(whole[0].protocol, UDP);
        assert_eq!(whole[0].header_length, 20);
        assert_eq!(whole[0].total_length, 4020);
        assert!(!whole[0].more_fragments);
        assert_eq!(whole[0].fragment_offset, 0);
        assert_eq!(whole[0].identification, Some(7));
        assert_eq!(whole[0].size, 4020);
        assert_eq!(counters(&mut r).completed, 1);
        assert_nothing_pending(&mut r);
    }

    #[test]
    fn fragments_in_reverse_order() {
        let data = payload(4000);
        let mut r = IpReassembler::default();
        let mut reversed = fragments(7, &data, 1480);
        reversed.reverse();

        let whole = offer_all(&mut r, reversed);
        assert_eq!(whole.len(), 1);
        assert_eq!(whole[0].payload, data);
        assert_nothing_pending(&mut r);
    }

    #[test]
    fn fragments_in_any_order() {
        let data = payload(3000);
        let mut seed: u32 = 0x9E37_79B9;
        let mut next = |bound: usize| {
            seed ^= seed << 13;
            seed ^= seed >> 17;
            seed ^= seed << 5;
            seed as usize % bound
        };

        for round in 0..300 {
            let mut shuffled = fragments(7, &data, 8 * (1 + round % 40));
            for i in (1..shuffled.len()).rev() {
                shuffled.swap(i, next(i + 1));
            }

            let mut r = IpReassembler::default();
            let whole = offer_all(&mut r, shuffled);
            assert_eq!(whole.len(), 1, "round {round}");
            assert_eq!(whole[0].payload, data, "round {round}");
            assert_nothing_pending(&mut r);
        }
    }

    #[test]
    fn two_packets_at_once() {
        let (first, second) = (payload(3000), payload(2000));
        let mut r = IpReassembler::default();
        let (a, b) = (fragments(1, &first, 1480), fragments(2, &second, 1480));

        let mixed = vec![a[0].clone_for_test(), b[0].clone_for_test(), a[1].clone_for_test(), b[1].clone_for_test(), a[2].clone_for_test()];
        let whole = offer_all(&mut r, mixed);

        assert_eq!(whole.len(), 2);
        assert_eq!(whole[0].payload, second);
        assert_eq!(whole[1].payload, first);
        assert_nothing_pending(&mut r);
    }

    #[test]
    fn same_identification_from_another_source_is_another_packet() {
        let data = payload(2000);
        let mut r = IpReassembler::default();
        let other = Ipv4Addr::new(10, 0, 0, 9);

        assert!(r.offer(fragment(7, &data[..1480], 0, true)).is_none());
        assert!(r.offer(fragment_from(other, 7, &data[1480..], 1480, false, 0)).is_none());
        assert_eq!(r.metrics(at(0)).pending_packets, 2);
    }

    #[test]
    fn duplicate_fragment_is_ignored() {
        let data = payload(4000);
        let mut r = IpReassembler::default();
        let mut with_duplicates = fragments(7, &data, 1480);
        with_duplicates.insert(1, fragment(7, &data[..1480], 0, true));
        with_duplicates.insert(3, fragment(7, &data[1480..2960], 1480, true));

        let whole = offer_all(&mut r, with_duplicates);
        assert_eq!(whole.len(), 1);
        assert_eq!(whole[0].payload, data);
        assert_eq!(counters(&mut r).discarded, 0);
    }

    #[test]
    fn fragment_within_held_data_is_ignored() {
        let data = payload(4000);
        let mut r = IpReassembler::default();
        let mut with_inner = fragments(7, &data, 1480);
        with_inner.insert(2, fragment(7, &[0xFF; 16], 800, true));

        let whole = offer_all(&mut r, with_inner);
        assert_eq!(whole.len(), 1);
        assert_eq!(whole[0].payload, data);
    }

    #[test]
    fn overlapping_fragment_ends_the_packet() {
        let data = payload(4000);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[..1480], 0, true)).is_none());
        assert!(r.offer(fragment(7, &[0xFF; 1480], 1472, true)).is_none());

        assert_eq!(counters(&mut r).discarded, 1);
        assert_eq!(counters(&mut r).dropped_fragments_ipv4, 2);
        assert_nothing_pending(&mut r);
    }

    #[test]
    fn fragment_that_covers_held_data_ends_the_packet() {
        let data = payload(4000);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[1480..1496], 1480, true)).is_none());
        assert!(r.offer(fragment(7, &data[..2960], 0, true)).is_none());

        assert_eq!(counters(&mut r).discarded, 1);
        assert_nothing_pending(&mut r);
    }

    #[test]
    fn rest_of_a_discarded_packet_does_not_complete() {
        let data = payload(4000);
        let mut r = IpReassembler::default();
        let all = fragments(7, &data, 1480);

        assert!(r.offer(all[0].clone_for_test()).is_none());
        assert!(r.offer(fragment(7, &[0xFF; 16], 1472, true)).is_none());
        assert!(r.offer(all[1].clone_for_test()).is_none());
        assert!(r.offer(all[2].clone_for_test()).is_none());

        assert_eq!(counters(&mut r).completed, 0);
        assert_eq!(r.metrics(at(0)).pending_packets, 1);
    }

    #[test]
    fn data_past_the_last_fragment_ends_the_packet() {
        let data = payload(4000);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[2960..], 2960, false)).is_none());
        assert!(r.offer(fragment(7, &data[..1480], 4000, true)).is_none());
        assert_eq!(counters(&mut r).discarded, 1);

        assert!(r.offer(fragment(8, &data[..1480], 4000, true)).is_none());
        assert!(r.offer(fragment(8, &data[2960..], 2960, false)).is_none());
        assert_eq!(counters(&mut r).discarded, 2);
        assert_nothing_pending(&mut r);
    }

    #[test]
    fn two_different_last_fragments_end_the_packet() {
        let data = payload(4000);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[2960..], 2960, false)).is_none());
        assert!(r.offer(fragment(7, &data[1480..2000], 1480, false)).is_none());
        assert_eq!(counters(&mut r).discarded, 1);
    }

    #[test]
    fn packet_longer_than_an_ip_packet_can_be_ends_the_packet() {
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &[0; 1480], 0, true)).is_none());
        assert!(r.offer(fragment(7, &[0; 1480], 8189 * 8, false)).is_none());
        assert_eq!(counters(&mut r).discarded, 1);
        assert_nothing_pending(&mut r);
    }

    #[test]
    fn ipv4_fragment_that_is_not_a_multiple_of_eight_is_cut() {
        let data = payload(24);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[..13], 0, true)).is_none());
        assert_eq!(r.metrics(at(0)).pending_bytes, PACKET_COST + RANGE_COST + 8);

        assert!(r.offer(fragment(7, &data[8..16], 8, true)).is_none());
        let whole = r.offer(fragment(7, &data[16..], 16, false)).unwrap();
        assert_eq!(whole.payload, data);
    }

    #[test]
    fn empty_fragment_is_dropped() {
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &[], 0, true)).is_none());
        assert!(r.offer(fragment(7, &[1, 2, 3], 0, true)).is_none());
        assert_eq!(counters(&mut r).dropped_fragments_ipv4, 2);
        assert_nothing_pending(&mut r);
    }

    #[test]
    fn packet_in_many_separate_pieces_completes() {
        let data = payload(8 * 1000);
        let all = fragments(7, &data, 8);
        let (even, odd): (Vec<_>, Vec<_>) = all.into_iter().enumerate().partition(|(i, _)| i % 2 == 0);
        let mut r = IpReassembler::default();

        let mut whole = offer_all(&mut r, even.into_iter().map(|(_, fragment)| fragment).collect());
        assert!(whole.is_empty());
        assert_eq!(r.metrics(at(0)).pending_bytes, PACKET_COST + 500 * (RANGE_COST + 8));

        whole.extend(offer_all(&mut r, odd.into_iter().map(|(_, fragment)| fragment).collect()));
        assert_eq!(whole.len(), 1);
        assert_eq!(whole[0].payload, data);
        assert_nothing_pending(&mut r);
    }

    #[test]
    fn ranges_count_toward_the_room_that_pending_packets_take() {
        let mut r = IpReassembler::default();
        let pieces = MAX_BUFFERED_BYTES / (RANGE_COST + 8) + 10;

        for i in 0..pieces {
            let source = Ipv4Addr::new(10, 3, (i / 4000 / 256) as u8, (i / 4000 % 256) as u8);
            r.offer(fragment_from(source, 9, &[0; 8], (i % 4000) * 16, true, 0));
        }

        let metrics = r.metrics(at(0));
        assert!(metrics.pending_bytes <= MAX_BUFFERED_BYTES);
        assert!(metrics.counters.evicted > 0);
    }

    #[test]
    fn ipv4_fragment_without_usable_payload_ends_the_packet() {
        let data = payload(24);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[..8], 0, true)).is_none());
        assert!(r.offer(fragment(7, &[1, 2, 3], 8, true)).is_none());
        assert_eq!(counters(&mut r), ReassemblyCounters { discarded: 1, dropped_fragments_ipv4: 2, ..Default::default() });
        assert_nothing_pending(&mut r);
    }

    #[test]
    fn ipv4_packet_that_does_not_fit_with_its_header_ends() {
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &[0; 8], 0, true)).is_none());
        assert!(r.offer(fragment(7, &[0; 20], 65_496, false)).is_none());
        assert_eq!(counters(&mut r).discarded, 1);
        assert_nothing_pending(&mut r);
    }

    #[test]
    fn copy_of_the_last_fragment_tells_where_the_packet_ends() {
        let data = payload(16);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[8..], 8, true)).is_none());
        assert!(r.offer(fragment(7, &data[8..], 8, false)).is_none());
        let whole = r.offer(fragment(7, &data[..8], 0, true)).unwrap();

        assert_eq!(whole.payload, data);
    }

    #[test]
    fn copy_of_a_fragment_does_not_complete_a_packet() {
        let data = payload(16);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[..8], 0, true)).is_none());
        assert!(r.offer(fragment(7, &data[8..], 8, true)).is_none());
        assert!(r.offer(fragment(7, &data[8..], 8, false)).is_none());
        assert_eq!(r.metrics(at(0)).pending_packets, 1);
    }

    #[test]
    fn late_copies_of_the_fragments_of_a_completed_packet_are_ignored() {
        let data = payload(4000);
        let mut r = IpReassembler::default();
        let twice: Vec<IpPacket> = fragments(7, &data, 1480).into_iter()
            .flat_map(|fragment| [fragment.clone_for_test(), fragment])
            .collect();

        assert_eq!(offer_all(&mut r, twice).len(), 1);
        assert_nothing_pending(&mut r);

        assert!(offer_all(&mut r, fragments(7, &data, 1480)).is_empty());
        assert_nothing_pending(&mut r);
        assert_eq!(counters(&mut r), ReassemblyCounters { completed: 1, ..Default::default() });
    }

    #[test]
    fn packet_with_the_key_of_a_completed_one_but_other_content_is_another_packet() {
        let (first, second) = (payload(4000), vec![7; 4000]);
        let mut r = IpReassembler::default();

        assert_eq!(offer_all(&mut r, fragments(7, &first, 1480)).len(), 1);
        let whole = offer_all(&mut r, fragments(7, &second, 1480));

        assert_eq!(whole.len(), 1);
        assert_eq!(whole[0].payload, second);
    }

    #[test]
    fn completed_packets_are_remembered_for_a_short_time_only() {
        let data = payload(4000);
        let mut r = IpReassembler::default();
        assert_eq!(offer_all(&mut r, fragments(7, &data, 1480)).len(), 1);

        let later: Vec<IpPacket> = fragments(7, &data, 1480).into_iter()
            .map(|mut fragment| { fragment.timestamp = at(COPY_WINDOW_SECONDS + 1); fragment })
            .collect();

        assert_eq!(offer_all(&mut r, later).len(), 1);
        assert!(r.completed.len() <= 1 && r.completed_order.len() <= 1);
    }

    #[test]
    fn counters_outlast_starting_over() {
        let data = payload(4000);
        let mut r = IpReassembler::default();
        assert_eq!(offer_all(&mut r, fragments(7, &data, 1480)).len(), 1);
        r.offer(fragment(8, &data[..8], 0, true));

        r.start_over();
        assert_eq!(counters(&mut r).completed, 1);
        assert_nothing_pending(&mut r);
    }

    #[test]
    fn eight_byte_fragments_in_order_are_one_piece() {
        let data = payload(2000);
        let mut r = IpReassembler::default();

        let whole = offer_all(&mut r, fragments(7, &data, 8));
        assert_eq!(whole.len(), 1);
        assert_eq!(whole[0].payload, data);
    }

    #[test]
    fn incomplete_packet_times_out() {
        let data = payload(4000);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[..1480], 0, true)).is_none());
        assert!(r.offer(fragment(7, &data[1480..2960], 1480, true)).is_none());

        assert_eq!(r.metrics(at(TIMEOUT_SECONDS - 1)).pending_packets, 1);

        let metrics = r.metrics(at(TIMEOUT_SECONDS));
        assert_eq!(metrics.pending_packets, 0);
        assert_eq!(metrics.pending_bytes, 0);
        assert_eq!(metrics.counters.timed_out, 1);
        assert_eq!(metrics.counters.dropped_fragments_ipv4, 2);
        assert!(r.order.is_empty());
    }

    #[test]
    fn late_fragment_does_not_complete_a_timed_out_packet() {
        let data = payload(2000);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[..1480], 0, true)).is_none());

        let late = fragment_from(Ipv4Addr::new(10, 0, 0, 1), 7, &data[1480..], 1480, false, TIMEOUT_SECONDS + 1);
        assert!(r.offer(late).is_none());
        assert_eq!(r.metrics(at(TIMEOUT_SECONDS + 1)).counters.timed_out, 1);
        assert_eq!(r.metrics(at(TIMEOUT_SECONDS + 1)).pending_packets, 1);
    }

    #[test]
    fn fragment_just_inside_the_timeout_completes() {
        let data = payload(2000);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[..1480], 0, true)).is_none());

        let late = fragment_from(Ipv4Addr::new(10, 0, 0, 1), 7, &data[1480..], 1480, false, TIMEOUT_SECONDS - 1);
        let whole = r.offer(late).unwrap();
        assert_eq!(whole.payload, data);
        assert_eq!(whole.timestamp, at(TIMEOUT_SECONDS - 1));
    }

    #[test]
    fn oldest_packet_makes_room_when_too_many_are_pending() {
        let mut r = IpReassembler::default();
        let source = |i: usize| Ipv4Addr::new(10, 1, (i / 256) as u8, (i % 256) as u8);

        for i in 0..MAX_PACKETS + 10 {
            assert!(r.offer(fragment_from(source(i), 7, &[0; 8], 0, true, 0)).is_none());
        }

        let metrics = r.metrics(at(0));
        assert_eq!(metrics.pending_packets, MAX_PACKETS);
        assert_eq!(metrics.counters.evicted, 10);
        assert_eq!(r.order.len(), MAX_PACKETS);

        assert!(!r.pending.keys().any(|key| key.source == IpAddr::V4(source(0))));
        assert!(r.pending.keys().any(|key| key.source == IpAddr::V4(source(MAX_PACKETS + 9))));
    }

    #[test]
    fn fragment_of_a_pending_packet_needs_no_room() {
        let data = payload(2000);
        let mut r = IpReassembler::default();
        let source = |i: usize| Ipv4Addr::new(10, 1, (i / 256) as u8, (i % 256) as u8);

        for i in 0..MAX_PACKETS - 1 {
            assert!(r.offer(fragment_from(source(i), 9, &[0; 8], 0, true, 0)).is_none());
        }

        assert!(r.offer(fragment(7, &data[..1480], 0, true)).is_none());
        let whole = r.offer(fragment(7, &data[1480..], 1480, false)).unwrap();

        assert_eq!(whole.payload, data);
        assert_eq!(counters(&mut r).evicted, 0);
        assert_eq!(r.metrics(at(0)).pending_packets, MAX_PACKETS - 1);
    }

    #[test]
    fn oldest_packets_make_room_when_too_many_bytes_are_pending() {
        let mut r = IpReassembler::default();
        let source = |i: usize| Ipv4Addr::new(10, 1, (i / 256) as u8, (i % 256) as u8);
        let big = vec![0u8; 60_000];

        for i in 0..400 {
            assert!(r.offer(fragment_from(source(i), 7, &big, 0, true, 0)).is_none());
        }

        let metrics = r.metrics(at(0));
        assert!(metrics.pending_bytes <= MAX_BUFFERED_BYTES);
        assert_eq!(metrics.pending_bytes, metrics.pending_packets * (PACKET_COST + RANGE_COST + 60_000));
        assert_eq!(metrics.counters.evicted as usize, 400 - metrics.pending_packets);
    }

    #[test]
    fn real_packet_completes_during_a_flood_of_first_fragments() {
        let data = payload(2000);
        let mut r = IpReassembler::default();
        let source = |i: usize| Ipv4Addr::new(10, 2, (i / 256) as u8, (i % 256) as u8);
        let mut real = fragments(7, &data, 1480);
        let last = real.pop().unwrap();

        assert!(r.offer(real.pop().unwrap()).is_none());
        for i in 0..MAX_PACKETS - 1 {
            r.offer(fragment_from(source(i), 9, &[0; 8], 0, true, 0));
        }

        assert_eq!(r.offer(last).unwrap().payload, data);
    }

    #[test]
    fn packet_does_not_complete_if_as_many_packets_as_can_be_pending_start_in_between() {
        let data = payload(2000);
        let mut r = IpReassembler::default();
        let source = |i: usize| Ipv4Addr::new(10, 2, (i / 256) as u8, (i % 256) as u8);
        let mut real = fragments(7, &data, 1480);
        let last = real.pop().unwrap();

        assert!(r.offer(real.pop().unwrap()).is_none());
        for i in 0..MAX_PACKETS {
            r.offer(fragment_from(source(i), 9, &[0; 8], 0, true, 0));
        }

        assert!(r.offer(last).is_none());
        assert_eq!(counters(&mut r).evicted, 2);
    }

    #[test]
    fn flood_of_one_sender_ends_its_own_packets() {
        let data = payload(2000);
        let mut r = IpReassembler::default();
        let flooder = Ipv4Addr::new(10, 9, 9, 9);
        let mut real = fragments(7, &data, 1480);
        let last = real.pop().unwrap();

        assert!(r.offer(real.pop().unwrap()).is_none());
        for i in 0..3 * MAX_PACKETS {
            r.offer(fragment_from(flooder, i as u16, &[0; 8], 0, true, 0));
        }

        assert_eq!(counters(&mut r).evicted as usize, 2 * MAX_PACKETS + 1);
        assert_eq!(r.offer(last).unwrap().payload, data);

        let held: Vec<u16> = r.pending.keys().filter_map(|key| match key.identification {
            FragmentIdentification::Ipv4(identification) => Some(identification),
            FragmentIdentification::Ipv6(_) => None
        }).collect();
        assert_eq!(held.len(), MAX_PACKETS - 1);
        assert_eq!(held.iter().min(), Some(&((2 * MAX_PACKETS + 1) as u16)));
    }

    #[test]
    fn flood_of_large_fragments_of_one_sender_ends_its_own_packets() {
        let data = payload(2000);
        let mut r = IpReassembler::default();
        let flooder = Ipv4Addr::new(10, 9, 9, 9);
        let big = vec![0u8; 60_000];
        let mut real = fragments(7, &data, 1480);
        let last = real.pop().unwrap();

        assert!(r.offer(real.pop().unwrap()).is_none());
        for i in 0..1000 {
            r.offer(fragment_from(flooder, i as u16, &big, 0, true, 0));
        }

        assert!(counters(&mut r).evicted > 700);
        assert!(r.metrics(at(0)).pending_bytes <= MAX_BUFFERED_BYTES);
        assert_eq!(r.offer(last).unwrap().payload, data);
    }

    #[test]
    fn sender_below_the_share_of_a_flood_is_not_singled_out() {
        let mut r = IpReassembler::default();
        let source = |i: usize| Ipv4Addr::new(10, 1, (i / 256) as u8, (i % 256) as u8);
        let busy = Ipv4Addr::new(10, 7, 7, 7);

        for i in 0..MAX_PACKETS - 8 {
            r.offer(fragment_from(source(i), 7, &[0; 8], 0, true, 0));
        }
        for i in 0..8 {
            r.offer(fragment_from(busy, i, &[0; 1480], 0, true, 0));
        }
        for i in 0..100 {
            r.offer(fragment_from(source(MAX_PACKETS + i), 7, &[0; 8], 0, true, 0));
        }

        assert_eq!(counters(&mut r).evicted, 100);
        assert_eq!(r.pending.keys().filter(|key| key.source == IpAddr::V4(busy)).count(), 8);
        assert!(!r.pending.keys().any(|key| key.source == IpAddr::V4(source(99))));
    }

    #[test]
    fn room_of_a_sender_is_given_back() {
        let data = payload(4000);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[..1480], 0, true)).is_none());
        assert!(r.offer(fragment(8, &data[..1480], 0, true)).is_none());
        assert_eq!(r.senders.len(), 1);
        assert_eq!(r.senders.values().next().unwrap().cost, r.cost);
        assert_eq!(r.senders_by_cost.len(), 1);

        assert!(r.offer(fragment(7, &data[1480..], 1480, false)).is_some());
        assert_eq!(r.senders.values().next().unwrap().cost, PACKET_COST + RANGE_COST + 1480);

        r.metrics(at(TIMEOUT_SECONDS));
        assert!(r.senders.is_empty());
        assert!(r.senders_by_cost.is_empty());
        assert_eq!(r.cost, 0);
    }

    #[test]
    fn start_of_a_packet_that_timed_out_is_handed_over() {
        let data = payload(4000);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[1480..2960], 1480, true)).is_none());
        assert!(r.offer(fragment(7, &data[..1480], 0, true)).is_none());
        assert!(r.take_incomplete().is_empty());

        r.metrics(at(TIMEOUT_SECONDS));
        let incomplete = r.take_incomplete();

        assert_eq!(incomplete.len(), 1);
        assert_eq!(incomplete[0].payload, &data[..2960]);
        assert!(incomplete[0].is_incomplete());
        assert_eq!(incomplete[0].fragment_offset, 0);
        assert_eq!(incomplete[0].total_length, 20 + 2960);
        assert_eq!(incomplete[0].size, 20 + 2960);
        assert_eq!(incomplete[0].timestamp, at(0));
        assert!(r.take_incomplete().is_empty());
    }

    #[test]
    fn only_data_from_the_start_is_handed_over() {
        let data = payload(4000);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[..1480], 0, true)).is_none());
        assert!(r.offer(fragment(7, &data[2960..], 2960, false)).is_none());
        assert!(r.offer(fragment(8, &data[1480..2960], 1480, true)).is_none());

        r.metrics(at(TIMEOUT_SECONDS));
        let incomplete = r.take_incomplete();

        assert_eq!(incomplete.len(), 1);
        assert_eq!(incomplete[0].identification, Some(7));
        assert_eq!(incomplete[0].payload, &data[..1480]);
    }

    #[test]
    fn start_of_an_evicted_packet_is_handed_over() {
        let mut r = IpReassembler::default();
        let source = |i: usize| Ipv4Addr::new(10, 1, (i / 256) as u8, (i % 256) as u8);

        for i in 0..MAX_PACKETS + 3 {
            r.offer(fragment_from(source(i), 7, &[i as u8; 8], 0, true, 0));
        }

        let incomplete = r.take_incomplete();
        assert_eq!(incomplete.len(), 3);
        assert_eq!(incomplete[0].source_address, IpAddr::V4(source(0)));
        assert_eq!(incomplete[2].payload, vec![2; 8]);
    }

    #[test]
    fn start_of_a_discarded_packet_is_handed_over() {
        let data = payload(4000);
        let mut r = IpReassembler::default();

        assert!(r.offer(fragment(7, &data[..1480], 0, true)).is_none());
        assert!(r.offer(fragment(7, &data[1472..2960], 1472, true)).is_none());

        let incomplete = r.take_incomplete();
        assert_eq!(incomplete.len(), 1);
        assert_eq!(incomplete[0].payload, &data[..1480]);
        assert_eq!(counters(&mut r).discarded, 1);
    }

    #[test]
    fn completed_packet_is_not_handed_over_as_incomplete() {
        let data = payload(4000);
        let mut r = IpReassembler::default();

        assert_eq!(offer_all(&mut r, fragments(7, &data, 1480)).len(), 1);
        r.metrics(at(TIMEOUT_SECONDS));
        assert!(r.take_incomplete().is_empty());
    }

    #[test]
    fn due_tells_when_there_is_something_to_do() {
        let data = payload(4000);
        let mut r = IpReassembler::default();
        assert_eq!(r.due(), i64::MAX);

        assert!(r.offer(fragment_from(Ipv4Addr::new(10, 0, 0, 1), 7, &data[..1480], 0, true, 5)).is_none());
        assert!(r.offer(fragment_from(Ipv4Addr::new(10, 0, 0, 1), 8, &data[..1480], 0, true, 9)).is_none());
        assert_eq!(r.due(), at(5 + TIMEOUT_SECONDS).timestamp_millis());

        r.expire(at(5 + TIMEOUT_SECONDS));
        assert_eq!(r.due(), i64::MIN);

        assert_eq!(r.take_incomplete().len(), 1);
        assert_eq!(r.due(), at(9 + TIMEOUT_SECONDS).timestamp_millis());
    }

    #[test]
    fn fragment_without_identification_is_dropped() {
        let mut r = IpReassembler::default();
        let mut odd = fragment(7, &[0; 8], 0, true);
        odd.fragment_identification = None;

        assert!(r.offer(odd).is_none());
        assert_eq!(counters(&mut r).dropped_fragments_ipv4, 1);
        assert_nothing_pending(&mut r);
    }

    #[test]
    fn reassembled_udp_datagram_parses() {
        let mut datagram = vec![0x30, 0x39, 0x00, 0x35, 0x0B, 0xC0, 0, 0];
        datagram.extend_from_slice(&payload(3000));

        let mut r = IpReassembler::default();
        let whole = offer_all(&mut r, fragments(7, &datagram, 1480)).pop().unwrap();
        let udp = udp_parser::parse(whole).unwrap();

        assert_eq!(udp.source_port, 12345);
        assert_eq!(udp.destination_port, 53);
        assert_eq!(udp.payload, payload(3000));
    }

    #[test]
    fn tcp_header_in_eight_byte_fragments_parses() {
        let mut syn = vec![0xC0, 0x00, 0x00, 0x16, 0, 0, 0, 1, 0, 0, 0, 0, 0x50, 0x02, 0x04, 0x00, 0, 0, 0, 0];
        checksum::tests::fill(IpAddr::V4(Ipv4Addr::new(10, 0, 0, 1)), IpAddr::V4(Ipv4Addr::new(10, 0, 0, 2)), 6, &mut syn, 16);
        let mut pieces = fragments(7, &syn, 8);
        for piece in &mut pieces {
            piece.protocol = 6;
        }

        assert!(tcp_parser::parse(pieces[0].clone_for_test()).is_err());

        let mut r = IpReassembler::default();
        let whole = offer_all(&mut r, pieces).pop().unwrap();
        let tcp = tcp_parser::parse(whole).unwrap();

        assert_eq!(tcp.destination_port, 22);
        assert!(tcp.flags.syn);
        assert!(!tcp.flags.ack);
    }

    #[test]
    fn fragments_parsed_from_the_wire_reassemble() {
        let data = payload(64);
        let wire = |flags_and_offset: u16, piece: &[u8]| {
            let total = 20 + piece.len();
            let mut p = vec![0x45, 0, (total >> 8) as u8, total as u8, 0x12, 0x34,
                             (flags_and_offset >> 8) as u8, flags_and_offset as u8,
                             64, UDP, 0, 0, 10, 0, 0, 1, 10, 0, 0, 2];
            let sum: u32 = p.chunks(2).map(|word| u32::from(u16::from_be_bytes([word[0], word[1]]))).sum();
            let checksum = !(((sum & 0xFFFF) + (sum >> 16)) as u16);
            p[10..12].copy_from_slice(&checksum.to_be_bytes());
            p.extend_from_slice(piece);
            ipv4_parser::parse_raw(&p, at(0)).unwrap()
        };

        let mut r = IpReassembler::default();
        assert!(r.offer(wire(0x2000, &data[..24])).is_none());
        assert!(r.offer(wire(0x2000 | 3, &data[24..48])).is_none());
        let whole = r.offer(wire(6, &data[48..])).unwrap();

        assert_eq!(whole.payload, data);
        assert_eq!(whole.identification, Some(0x1234));
    }

    mod ipv6 {
        use crate::protocols::parsers::ipv6_parser;
        use super::*;

        const SOURCE: &str = "2001:db8::1";

        fn wire_from(source: &str, identification: u32, next_header: u8, piece: &[u8], offset: usize, more: bool) -> IpPacket {
            let offset_and_flags = ((offset / 8) as u16) << 3 | u16::from(more);
            let mut fragment_header = vec![next_header, 0, (offset_and_flags >> 8) as u8, offset_and_flags as u8];
            fragment_header.extend_from_slice(&identification.to_be_bytes());
            fragment_header.extend_from_slice(piece);

            let mut p = vec![0x60, 0, 0, 0, (fragment_header.len() >> 8) as u8, fragment_header.len() as u8, 44, 64];
            p.extend_from_slice(&source.parse::<Ipv6Addr>().unwrap().octets());
            p.extend_from_slice(&"2001:db8::2".parse::<Ipv6Addr>().unwrap().octets());
            p.extend_from_slice(&fragment_header);

            ipv6_parser::parse_raw(&p, at(0)).unwrap()
        }

        fn wire(identification: u32, next_header: u8, piece: &[u8], offset: usize, more: bool) -> IpPacket {
            wire_from(SOURCE, identification, next_header, piece, offset, more)
        }

        fn udp_datagram(length: usize) -> Vec<u8> {
            let total = 8 + length;
            let mut datagram = vec![0x30, 0x39, 0x00, 0x35, (total >> 8) as u8, total as u8, 0, 0];
            datagram.extend_from_slice(&payload(length));
            datagram
        }

        #[test]
        fn fragments_reassemble() {
            let datagram = udp_datagram(3000);
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(0xAABB_CCDD, UDP, &datagram[..1448], 0, true)).is_none());
            assert!(r.offer(wire(0xAABB_CCDD, UDP, &datagram[1448..2896], 1448, true)).is_none());
            let whole = r.offer(wire(0xAABB_CCDD, UDP, &datagram[2896..], 2896, false)).unwrap();

            assert_eq!(whole.protocol, UDP);
            assert_eq!(whole.header_length, 48);
            assert_eq!(whole.payload, datagram);
            assert!(!whole.more_fragments);

            let udp = udp_parser::parse(whole).unwrap();
            assert_eq!(udp.destination_port, 53);
            assert_eq!(udp.payload, payload(3000));
        }

        #[test]
        fn start_of_a_packet_that_timed_out_is_handed_over_with_its_protocol() {
            // Destination options (8 bytes), then UDP.
            let mut fragmentable = vec![UDP, 0, 1, 4, 0, 0, 0, 0];
            fragmentable.extend_from_slice(&udp_datagram(3000));
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(1, ipv6_parser::DESTINATION_OPTIONS, &fragmentable[..1448], 0, true)).is_none());
            r.metrics(at(TIMEOUT_SECONDS));

            let mut incomplete = r.take_incomplete();
            assert_eq!(incomplete.len(), 1);
            assert_eq!(incomplete[0].protocol, UDP);
            assert_eq!(incomplete[0].header_length, 56);
            assert_eq!(incomplete[0].payload, &udp_datagram(3000)[..1440]);

            let udp = udp_parser::parse(incomplete.pop().unwrap()).unwrap();
            assert_eq!(udp.destination_port, 53);
            assert!(udp.payload.is_empty());
        }

        #[test]
        fn start_that_ends_inside_an_extension_header_is_not_handed_over() {
            let fragmentable = vec![UDP, 1, 1, 12, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0];
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(1, ipv6_parser::DESTINATION_OPTIONS, &fragmentable[..8], 0, true)).is_none());
            r.metrics(at(TIMEOUT_SECONDS));

            assert!(r.take_incomplete().is_empty());
            assert_eq!(counters(&mut r).timed_out, 1);
        }

        #[test]
        fn senders_of_one_network_share_their_room() {
            let datagram = udp_datagram(100);
            let mut r = IpReassembler::default();

            assert!(r.offer(wire_from("2001:db8:0:1::1", 1, UDP, &datagram[..48], 0, true)).is_none());
            assert!(r.offer(wire_from("2001:db8:0:1:ffff::2", 1, UDP, &datagram[..48], 0, true)).is_none());
            assert!(r.offer(wire_from("2001:db8:0:2::1", 1, UDP, &datagram[..48], 0, true)).is_none());

            assert_eq!(r.metrics(at(0)).pending_packets, 3);
            assert_eq!(r.senders.len(), 2);
        }

        #[test]
        fn identifications_that_differ_above_sixteen_bits_are_different_packets() {
            let datagram = udp_datagram(2000);
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(0x0001_0007, UDP, &datagram[..1448], 0, true)).is_none());
            assert!(r.offer(wire(0x0002_0007, UDP, &datagram[1448..], 1448, false)).is_none());
            assert_eq!(r.metrics(at(0)).pending_packets, 2);
        }

        #[test]
        fn extension_header_behind_the_fragment_header_is_read_once_whole() {
            // Destination options (8 bytes), then UDP.
            let mut fragmentable = vec![UDP, 0, 1, 4, 0, 0, 0, 0];
            fragmentable.extend_from_slice(&udp_datagram(100));
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(1, ipv6_parser::DESTINATION_OPTIONS, &fragmentable[..48], 0, true)).is_none());
            let whole = r.offer(wire(1, ipv6_parser::DESTINATION_OPTIONS, &fragmentable[48..], 48, false)).unwrap();

            assert_eq!(whole.protocol, UDP);
            assert_eq!(whole.header_length, 56);
            assert_eq!(whole.payload, udp_datagram(100));
        }

        #[test]
        fn extension_header_split_over_two_fragments_is_read_once_whole() {
            // Destination options (16 bytes), cut in the middle.
            let mut fragmentable = vec![UDP, 1, 1, 12, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0];
            fragmentable.extend_from_slice(&udp_datagram(100));
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(1, ipv6_parser::DESTINATION_OPTIONS, &fragmentable[..8], 0, true)).is_none());
            let whole = r.offer(wire(1, ipv6_parser::DESTINATION_OPTIONS, &fragmentable[8..], 8, false)).unwrap();

            assert_eq!(whole.protocol, UDP);
            assert_eq!(whole.payload, udp_datagram(100));
        }

        #[test]
        fn next_header_of_the_first_fragment_decides() {
            let datagram = udp_datagram(2000);
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(1, 6, &datagram[1448..], 1448, false)).is_none());
            let whole = r.offer(wire(1, UDP, &datagram[..1448], 0, true)).unwrap();
            assert_eq!(whole.protocol, UDP);
        }

        #[test]
        fn fragment_that_is_not_a_multiple_of_eight_is_dropped() {
            let datagram = udp_datagram(100);
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(1, UDP, &datagram[..13], 0, true)).is_none());
            assert_eq!(counters(&mut r).dropped_fragments_ipv6, 1);
            assert_nothing_pending(&mut r);
        }

        #[test]
        fn overlapping_fragment_ends_the_packet() {
            let datagram = udp_datagram(3000);
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(1, UDP, &datagram[..1448], 0, true)).is_none());
            assert!(r.offer(wire(1, UDP, &datagram[1440..2000], 1440, true)).is_none());
            assert_eq!(counters(&mut r).discarded, 1);
            assert_eq!(counters(&mut r).dropped_fragments_ipv6, 2);
        }

        #[test]
        fn fragment_header_inside_a_reassembled_packet_ends_it() {
            let mut fragmentable = vec![UDP, 0, 0, 1, 0, 0, 0, 9];
            fragmentable.extend_from_slice(&udp_datagram(100));
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(1, ipv6_parser::FRAGMENT, &fragmentable[..48], 0, true)).is_none());
            assert!(r.offer(wire(1, ipv6_parser::FRAGMENT, &fragmentable[48..], 48, false)).is_none());
            assert_eq!(counters(&mut r).discarded, 1);
            assert_eq!(counters(&mut r).completed, 0);
        }

        #[test]
        fn fragment_header_of_a_whole_packet_inside_a_reassembled_packet_ends_it() {
            let mut fragmentable = vec![UDP, 0, 0, 0, 0, 0, 0, 9];
            fragmentable.extend_from_slice(&udp_datagram(100));
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(1, ipv6_parser::FRAGMENT, &fragmentable[..48], 0, true)).is_none());
            assert!(r.offer(wire(1, ipv6_parser::FRAGMENT, &fragmentable[48..], 48, false)).is_none());
            assert_eq!(counters(&mut r).discarded, 1);
        }

        #[test]
        fn fragment_without_payload_ends_the_packet() {
            let datagram = udp_datagram(40);
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(1, UDP, &datagram[..24], 0, true)).is_none());
            assert!(r.offer(wire(1, UDP, &[], 24, true)).is_none());
            assert_eq!(counters(&mut r), ReassemblyCounters { discarded: 1, dropped_fragments_ipv6: 2, ..Default::default() });
        }

        #[test]
        fn fragment_behind_an_option_that_receivers_reject_is_refused() {
            let fragment_behind = |option: &[u8]| {
                let mut destination_options = vec![ipv6_parser::FRAGMENT, 0];
                destination_options.extend_from_slice(option);
                destination_options.extend_from_slice(&[UDP, 0, 0, 1, 0, 0, 0, 9]);
                destination_options.extend_from_slice(&[0; 16]);

                let mut p = vec![0x60, 0, 0, 0, 0, destination_options.len() as u8, 60, 64];
                p.extend_from_slice(&SOURCE.parse::<Ipv6Addr>().unwrap().octets());
                p.extend_from_slice(&"2001:db8::2".parse::<Ipv6Addr>().unwrap().octets());
                p.extend_from_slice(&destination_options);
                ipv6_parser::parse_raw(&p, at(0))
            };

            assert!(fragment_behind(&[1, 4, 0, 0, 0, 0]).is_ok());
            assert!(fragment_behind(&[0x5E, 4, 0, 0, 0, 0]).is_err());
            assert!(fragment_behind(&[1, 200, 0, 0, 0, 0]).is_err());
        }

        #[test]
        fn fragment_past_the_longest_packet_is_dropped_alone() {
            let datagram = udp_datagram(40);
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(1, UDP, &datagram[..24], 0, true)).is_none());
            assert!(r.offer(wire(1, UDP, &[0; 16], 8191 * 8, false)).is_none());
            let whole = r.offer(wire(1, UDP, &datagram[24..], 24, false)).unwrap();

            assert_eq!(whole.payload, datagram);
            assert_eq!(counters(&mut r), ReassemblyCounters { completed: 1, dropped_fragments_ipv6: 1, ..Default::default() });
        }

        #[test]
        fn fragment_from_an_ipv4_mapped_address_is_not_part_of_an_ipv4_packet() {
            let data = payload(32);
            let mut r = IpReassembler::default();

            let mut first = fragment(7, &data[..16], 0, true);
            first.source_address = "10.0.0.1".parse().unwrap();
            let last = wire_from("::ffff:10.0.0.1", 7, UDP, &data[16..], 16, false);
            assert!(last.source_address.is_ipv4());

            assert!(r.offer(first).is_none());
            assert!(r.offer(last).is_none());
            assert_eq!(r.metrics(at(0)).pending_packets, 2);
        }

        #[test]
        fn truncated_extension_header_in_a_reassembled_packet_ends_it() {
            let fragmentable = [UDP, 9, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0];
            let mut r = IpReassembler::default();

            assert!(r.offer(wire(1, ipv6_parser::DESTINATION_OPTIONS, &fragmentable[..8], 0, true)).is_none());
            assert!(r.offer(wire(1, ipv6_parser::DESTINATION_OPTIONS, &fragmentable[8..], 8, false)).is_none());
            assert_eq!(counters(&mut r).discarded, 1);
        }

        #[test]
        fn fragment_header_on_a_whole_packet_is_not_a_fragment() {
            let packet = wire(1, UDP, &udp_datagram(20), 0, false);
            assert!(!packet.more_fragments);
            assert_eq!(packet.fragment_offset, 0);
            assert_eq!(packet.protocol, UDP);
            assert_eq!(packet.payload, udp_datagram(20));
        }
    }

    impl IpPacket {
        fn clone_for_test(&self) -> IpPacket {
            IpPacket {
                source_mac: self.source_mac.clone(),
                destination_mac: self.destination_mac.clone(),
                header_length: self.header_length,
                total_length: self.total_length,
                source_address: self.source_address,
                destination_address: self.destination_address,
                ttl: self.ttl,
                ip_tos: self.ip_tos,
                df: self.df,
                more_fragments: self.more_fragments,
                fragment_offset: self.fragment_offset,
                identification: self.identification,
                fragment_identification: self.fragment_identification,
                source_routed: false,
                protocol: self.protocol,
                payload: self.payload.clone(),
                size: self.size,
                timestamp: self.timestamp
            }
        }
    }

}
