use std::collections::BTreeMap;
use std::fmt;
use std::mem;
use crate::wired::packets::TcpSegment;

const MAX_PENDING_RANGES: usize = 64;

// Moving a guessed base copies what is assembled. A stream gets to copy this many times its limit that way.
const GUESSED_BASE_MOVE_BUDGET: usize = 4;

#[derive(Default)]
pub struct TcpStream {
    // Sequence number of the first payload byte.
    base: Option<u32>,
    base_from_handshake: bool,
    guessed_base_move_cost: usize,
    syn_payload: Option<Vec<u8>>,
    syn_acknowledged: bool,
    assembled: Vec<u8>,
    pending: BTreeMap<usize, Vec<u8>>
}

impl TcpStream {

    pub fn register(&mut self, segment: &TcpSegment, limit: usize) {
        if segment.flags.reset {
            return;
        }

        let first_byte = if segment.flags.syn {
            segment.sequence_number.wrapping_add(1)
        } else {
            segment.sequence_number
        };

        // Segments are processed by several threads, so the SYN can arrive here after payload did.
        if segment.flags.syn && !self.base_from_handshake {
            if let Some(guessed) = self.base {
                self.shift(distance(first_byte, guessed), limit);
            }

            self.base = Some(first_byte);
            self.base_from_handshake = true;
        }

        if segment.payload.is_empty() {
            return;
        }

        // A server that does not accept Fast Open ignores this payload, and the client sends other data in its place.
        if segment.flags.syn && !segment.flags.ack {
            if self.syn_payload.is_none() && !self.syn_acknowledged && self.base == Some(first_byte) {
                self.syn_payload = Some(segment.payload[..segment.payload.len().min(limit)].to_vec());
            }

            return;
        }

        let base = *self.base.get_or_insert(first_byte);
        let mut offset = distance(base, first_byte);

        if offset < 0 && !self.base_from_handshake {
            let cost = self.guessed_base_move_cost + self.assembled.len();
            if offset.unsigned_abs() >= limit as u64 || cost > limit.saturating_mul(GUESSED_BASE_MOVE_BUDGET) {
                return;
            }

            self.guessed_base_move_cost = cost;
            self.shift(-offset, limit);
            self.base = Some(first_byte);
            offset = 0;
        }

        self.insert(offset, &segment.payload, limit);
    }

    // To be called with the acknowledgment number of the SYN-ACK that answers the SYN of this stream.
    pub fn syn_acknowledged(&mut self, acknowledgment_number: u32, limit: usize) {
        let Some(base) = self.base else {
            return;
        };

        if self.syn_acknowledged || !self.base_from_handshake {
            return;
        }

        self.syn_acknowledged = true;

        let syn_payload = self.syn_payload.take().unwrap_or_default();
        let taken = distance(base, acknowledgment_number);

        if taken < 0 || taken > syn_payload.len() as i64 {
            // The server answered another SYN than the one this stream started from.
            self.shift(-taken, limit);
            self.base = Some(acknowledgment_number);
        } else if taken > 0 {
            self.insert(0, &syn_payload[..taken as usize], limit);
        }
    }

    pub fn assembled(&self) -> &[u8] {
        &self.assembled
    }

    pub fn has_hole(&self) -> bool {
        !self.pending.is_empty()
    }

    fn shift(&mut self, by: i64, limit: usize) {
        if by == 0 {
            return;
        }

        let mut pieces = vec![(0, mem::take(&mut self.assembled))];
        pieces.extend(mem::take(&mut self.pending));

        for (offset, mut piece) in pieces {
            let mut offset = offset as i64 + by;

            if offset < 0 {
                piece.drain(..piece.len().min(offset.unsigned_abs() as usize));
                offset = 0;
            }

            piece.truncate((limit as i64 - offset).max(0) as usize);

            if piece.is_empty() {
                continue;
            }

            if offset == 0 {
                self.assembled = piece;
            } else {
                self.pending.insert(offset as usize, piece);
            }
        }

        self.join_pending(limit);
    }

    // Bytes that are already held stay as they are. Receivers do not agree on which of two differing copies they keep.
    fn insert(&mut self, offset: i64, payload: &[u8], limit: usize) {
        let start = offset.max(self.assembled.len() as i64);
        let end = (offset + payload.len() as i64).min(limit as i64);
        if start >= end {
            return;
        }

        let payload = &payload[(start - offset) as usize..(end - offset) as usize];
        let (start, end) = (start as usize, end as usize);

        if self.pending.is_empty() && start == self.assembled.len() {
            extend_within(&mut self.assembled, payload, limit);
            return;
        }

        let mut cursor = match self.pending.range(..start).next_back() {
            Some((&at, held)) => start.max(at + held.len()),
            None => start
        };

        let mut missing: Vec<(usize, usize)> = Vec::new();
        for (&at, held) in self.pending.range(start..end) {
            if at > cursor {
                missing.push((cursor, at));
            }
            cursor = cursor.max(at + held.len());
        }
        if cursor < end {
            missing.push((cursor, end));
        }

        for (from, to) in missing {
            let piece = &payload[from - start..to - start];

            // Never through the pending ranges, where the cap could refuse it.
            if from == self.assembled.len() {
                extend_within(&mut self.assembled, piece, limit);
            } else {
                self.insert_pending(from, piece, limit);
            }
        }

        self.join_pending(limit);
    }

    fn join_pending(&mut self, limit: usize) {
        while let Some(first) = self.pending.first_entry() {
            if *first.key() != self.assembled.len() {
                break;
            }

            let held = first.remove();
            if self.assembled.is_empty() {
                self.assembled = held;
            } else {
                extend_within(&mut self.assembled, &held, limit);
            }
        }
    }

    /*
     * Payload is added to the end of a range it follows. It is not joined with a range that follows it: that
     * would copy the range, and a sender of single bytes in descending order could have megabytes copied per byte.
     */
    fn insert_pending(&mut self, at: usize, payload: &[u8], limit: usize) {
        let before = self.pending.range(..at).next_back()
            .filter(|(start, held)| **start + held.len() == at)
            .map(|(start, _)| *start);

        if let Some(before) = before {
            extend_within(self.pending.entry(before).or_default(), payload, limit);
            return;
        }

        if self.pending.len() >= MAX_PENDING_RANGES {
            match self.pending.last_key_value() {
                Some((&last, _)) if last > at => { self.pending.pop_last(); },
                _ => return
            }
        }

        self.pending.insert(at, payload.to_vec());
    }

}

// A Vec that doubles its capacity would end up holding almost half more than the limit.
fn extend_within(held: &mut Vec<u8>, payload: &[u8], limit: usize) {
    let needed = held.len() + payload.len();

    if needed > held.capacity() {
        let capacity = needed.max(held.capacity() * 2).min(limit.max(needed));
        held.reserve_exact(capacity - held.len());
    }

    held.extend_from_slice(payload);
}

// Signed, so that a sequence number that wrapped around still comes after one that did not.
pub fn distance(from: u32, to: u32) -> i64 {
    i64::from(to.wrapping_sub(from) as i32)
}

// Sessions are logged with {:?}. The payload stays out of the log.
impl fmt::Debug for TcpStream {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("TcpStream")
            .field("base", &self.base)
            .field("base_from_handshake", &self.base_from_handshake)
            .field("syn_acknowledged", &self.syn_acknowledged)
            .field("assembled_bytes", &self.assembled.len())
            .field("pending_ranges", &self.pending.len())
            .finish()
    }
}

#[cfg(test)]
mod tests {
    use chrono::Utc;
    use crate::protocols::parsers::l4_key::L4Key;
    use crate::wired::packets::TcpFlags;
    use super::*;

    const LIMIT: usize = 1024;

    fn segment(sequence_number: u32, payload: &[u8], syn: bool) -> TcpSegment {
        TcpSegment {
            sequence_number,
            ack_number: 0,
            source_mac: None,
            destination_mac: None,
            source_address: "192.168.0.10".parse().unwrap(),
            destination_address: "192.168.0.1".parse().unwrap(),
            source_port: 40000,
            destination_port: 443,
            session_key: L4Key::new("192.168.0.10".parse().unwrap(), 40000, "192.168.0.1".parse().unwrap(), 443),
            flags: TcpFlags { syn, ack: !syn, fin: false, reset: false, psh: false, urg: false, ece: false, cwr: false },
            payload: payload.to_vec(),
            ip_ttl: 64,
            ip_tos: 0,
            ip_df: Some(true),
            ip_id: Some(0),
            window_size: 1024,
            maximum_segment_size: None,
            window_scale_multiplier: None,
            options: Vec::new(),
            options_truncated: false,
            timestamp_value: None,
            timestamp_echo: None,
            incomplete: false,
            size: 54 + payload.len() as u32,
            timestamp: Utc::now()
        }
    }

    fn syn(sequence_number: u32) -> TcpSegment {
        segment(sequence_number, b"", true)
    }

    fn data(sequence_number: u32, payload: &[u8]) -> TcpSegment {
        segment(sequence_number, payload, false)
    }

    fn stream_with_limit(segments: &[TcpSegment], limit: usize) -> TcpStream {
        let mut stream = TcpStream::default();
        for segment in segments {
            stream.register(segment, limit);
        }
        stream
    }

    fn stream(segments: &[TcpSegment]) -> TcpStream {
        stream_with_limit(segments, LIMIT)
    }

    fn text(stream: &TcpStream) -> String {
        String::from_utf8(stream.assembled().to_vec()).unwrap()
    }

    #[test]
    fn payload_of_a_reset_is_ignored() {
        let mut reset = data(1001, b"decoy");
        reset.flags.reset = true;

        assert_eq!(text(&stream(&[syn(1000), reset, data(1001, b"hello")])), "hello");
    }

    #[test]
    fn segments_in_order() {
        let s = stream(&[syn(999), data(1000, b"AAAA"), data(1004, b"BBBB"), data(1008, b"CCCC")]);
        assert_eq!(text(&s), "AAAABBBBCCCC");
        assert!(!s.has_hole());
    }

    #[test]
    fn segments_out_of_order() {
        let s = stream(&[syn(999), data(1008, b"CCCC"), data(1000, b"AAAA"), data(1004, b"BBBB")]);
        assert_eq!(text(&s), "AAAABBBBCCCC");
        assert!(!s.has_hole());
    }

    #[test]
    fn retransmission_is_ignored() {
        let s = stream(&[syn(999), data(1000, b"AAAA"), data(1004, b"BBBB"), data(1004, b"BBBB")]);
        assert_eq!(text(&s), "AAAABBBB");
    }

    #[test]
    fn sequence_number_wraparound() {
        let s = stream(&[syn(0xFFFF_FFFB), data(0xFFFF_FFFC, b"AAAA"), data(0, b"BBBB"), data(4, b"CCCC")]);
        assert_eq!(text(&s), "AAAABBBBCCCC");
    }

    #[test]
    fn sequence_number_wraparound_out_of_order() {
        let s = stream(&[syn(0xFFFF_FFFB), data(4, b"CCCC"), data(0, b"BBBB"), data(0xFFFF_FFFC, b"AAAA")]);
        assert_eq!(text(&s), "AAAABBBBCCCC");
    }

    #[test]
    fn syn_at_highest_sequence_number() {
        let s = stream(&[syn(0xFFFF_FFFF), data(0, b"AAAA"), data(4, b"BBBB")]);
        assert_eq!(text(&s), "AAAABBBB");
    }

    #[test]
    fn retransmission_with_other_boundaries() {
        let s = stream(&[syn(999), data(1000, b"AAAA"), data(1004, b"BBBB"), data(1002, b"AABBBB")]);
        assert_eq!(text(&s), "AAAABBBB");
    }

    #[test]
    fn retransmission_that_reaches_past_held_data() {
        let s = stream(&[syn(999), data(1000, b"AAAA"), data(1002, b"AABBBB")]);
        assert_eq!(text(&s), "AAAABBBB");
    }

    #[test]
    fn keepalive_byte_is_ignored() {
        let s = stream(&[syn(999), data(1000, b"AAAA"), data(1003, b"\0"), data(1004, b"BBBB")]);
        assert_eq!(text(&s), "AAAABBBB");
    }

    #[test]
    fn keepalive_byte_ahead_of_any_payload_is_ignored() {
        let s = stream(&[syn(999), data(999, b"\0"), data(1000, b"AAAA")]);
        assert_eq!(text(&s), "AAAA");
    }

    #[test]
    fn window_probe_then_full_segment() {
        let s = stream(&[syn(999), data(1000, b"AAAA"), data(1004, b"B"), data(1004, b"BBBB"), data(1008, b"CCCC")]);
        assert_eq!(text(&s), "AAAABBBBCCCC");
    }

    #[test]
    fn nothing_past_a_hole_is_assembled() {
        let s = stream(&[syn(999), data(1000, b"AAAA"), data(1008, b"CCCC")]);
        assert_eq!(text(&s), "AAAA");
        assert!(s.has_hole());
    }

    #[test]
    fn hole_is_filled_later() {
        let s = stream(&[syn(999), data(1000, b"AAAA"), data(1008, b"CCCC"), data(1012, b"DDDD"), data(1004, b"BBBB")]);
        assert_eq!(text(&s), "AAAABBBBCCCCDDDD");
        assert!(!s.has_hole());
    }

    #[test]
    fn segment_that_covers_several_pending_ranges() {
        let s = stream(&[
            syn(999), data(1002, b"bb"), data(1006, b"dd"), data(1010, b"ff"), data(1000, b"AABBCCDDEEFFGG")
        ]);
        assert_eq!(text(&s), "AAbbCCddEEffGG");
        assert!(!s.has_hole());
    }

    #[test]
    fn segment_that_partly_overlaps_pending_ranges() {
        let s = stream(&[syn(999), data(1004, b"cccc"), data(1010, b"ee"), data(1002, b"BBCCCCDD"), data(1000, b"AA")]);
        assert_eq!(text(&s), "AABBccccDDee");
        assert!(!s.has_hole());
    }

    #[test]
    fn payload_on_the_syn_waits_for_the_syn_ack() {
        let mut s = stream(&[segment(999, b"AAAA", true), data(1004, b"BBBB")]);
        assert_eq!(text(&s), "");
        assert!(s.has_hole());

        s.syn_acknowledged(1004, LIMIT);
        assert_eq!(text(&s), "AAAABBBB");
        assert!(!s.has_hole());
    }

    #[test]
    fn payload_on_the_syn_that_the_server_did_not_take() {
        let mut s = stream(&[segment(999, b"FAKE", true)]);
        s.syn_acknowledged(1000, LIMIT);
        s.register(&data(1000, b"REAL"), LIMIT);
        assert_eq!(text(&s), "REAL");

        let mut s = stream(&[segment(999, b"FAKE", true), data(1000, b"REAL")]);
        s.syn_acknowledged(1000, LIMIT);
        assert_eq!(text(&s), "REAL");
    }

    #[test]
    fn payload_on_the_syn_that_the_server_took_in_part() {
        let mut s = stream(&[segment(999, b"AAAA", true)]);
        s.syn_acknowledged(1002, LIMIT);
        s.register(&data(1002, b"CC"), LIMIT);
        assert_eq!(text(&s), "AACC");
    }

    #[test]
    fn only_the_first_syn_ack_counts() {
        let mut s = stream(&[segment(999, b"FAKE", true)]);
        s.syn_acknowledged(1000, LIMIT);
        s.syn_acknowledged(1004, LIMIT);
        s.syn_acknowledged(5000, LIMIT);
        s.register(&data(1000, b"REAL"), LIMIT);
        assert_eq!(text(&s), "REAL");
    }

    #[test]
    fn syn_ack_that_answers_another_syn_moves_the_stream() {
        let mut s = stream(&[syn(994), data(1000, b"REAL")]);
        assert_eq!(text(&s), "");

        s.syn_acknowledged(1000, LIMIT);
        s.register(&data(1004, b"MORE"), LIMIT);
        assert_eq!(text(&s), "REALMORE");
        assert!(!s.has_hole());
    }

    #[test]
    fn payload_on_the_syn_sent_again_after_the_handshake() {
        let s = stream(&[segment(999, b"AAAA", true), data(1000, b"AAAA"), data(1004, b"BBBB")]);
        assert_eq!(text(&s), "AAAABBBB");
    }

    #[test]
    fn retransmitted_syn_changes_nothing() {
        let s = stream(&[syn(999), data(1000, b"AAAA"), syn(999), data(1004, b"BBBB")]);
        assert_eq!(text(&s), "AAAABBBB");
    }

    #[test]
    fn syn_of_another_connection_does_not_move_the_stream() {
        let s = stream(&[syn(999), data(1000, b"AAAA"), syn(500_000), data(1004, b"BBBB")]);
        assert_eq!(text(&s), "AAAABBBB");
    }

    #[test]
    fn without_syn_the_stream_starts_at_the_first_payload() {
        let s = stream(&[data(1000, b"AAAA"), data(1004, b"BBBB")]);
        assert_eq!(text(&s), "AAAABBBB");
        assert!(!s.has_hole());
    }

    #[test]
    fn without_syn_earlier_payload_moves_the_start() {
        let s = stream(&[data(1004, b"BBBB"), data(1008, b"CCCC"), data(1000, b"AAAA")]);
        assert_eq!(text(&s), "AAAABBBBCCCC");
    }

    #[test]
    fn without_syn_earlier_payload_behind_a_hole() {
        let s = stream(&[data(1008, b"CCCC"), data(1000, b"AAAA")]);
        assert_eq!(text(&s), "AAAA");
        assert!(s.has_hole());

        let mut s = s;
        s.register(&data(1004, b"BBBB"), LIMIT);
        assert_eq!(text(&s), "AAAABBBBCCCC");
    }

    #[test]
    fn without_syn_payload_far_ahead_of_the_start_is_ignored() {
        let s = stream(&[data(100_000, b"BBBB"), data(100_000 - LIMIT as u32, b"AAAA")]);
        assert_eq!(text(&s), "BBBB");
    }

    #[test]
    fn syn_processed_after_payload() {
        let s = stream(&[data(1004, b"BBBB"), data(1000, b"AAAA"), syn(999), data(1008, b"CCCC")]);
        assert_eq!(text(&s), "AAAABBBBCCCC");
    }

    #[test]
    fn syn_processed_after_later_payload_opens_a_hole() {
        let s = stream(&[data(1004, b"BBBB"), syn(999)]);
        assert_eq!(text(&s), "");
        assert!(s.has_hole());

        let mut s = s;
        s.register(&data(1000, b"AAAA"), LIMIT);
        assert_eq!(text(&s), "AAAABBBB");
    }

    #[test]
    fn syn_processed_late_drops_what_lies_ahead_of_the_stream() {
        let s = stream(&[data(998, b"xxAA"), data(1002, b"AABB"), syn(999)]);
        assert_eq!(text(&s), "AAAABB");
    }

    #[test]
    fn payload_past_the_limit_is_cut() {
        let s = stream_with_limit(&[syn(999), data(1000, b"AAAA"), data(1004, b"BBBB"), data(1008, b"CCCC")], 6);
        assert_eq!(text(&s), "AAAABB");
        assert!(!s.has_hole());
    }

    #[test]
    fn pending_payload_past_the_limit_is_cut() {
        let s = stream_with_limit(&[syn(999), data(1004, b"BBBB"), data(1008, b"CCCC"), data(1000, b"AAAA")], 6);
        assert_eq!(text(&s), "AAAABB");
        assert!(!s.has_hole());
    }

    #[test]
    fn segment_of_another_connection_is_ignored() {
        let s = stream(&[syn(999), data(1000, b"AAAA"), data(3_000_000_000, b"XXXX"), data(500, b"YYYY")]);
        assert_eq!(text(&s), "AAAA");
        assert!(!s.has_hole());
    }

    #[test]
    fn pending_ranges_are_capped() {
        let mut segments = vec![syn(999)];
        for i in 0..200 {
            segments.push(data(1002 + i * 2, b"x"));
        }

        let s = stream(&segments);
        assert_eq!(s.pending.len(), MAX_PENDING_RANGES);
        assert_eq!(text(&s), "");
    }

    #[test]
    fn stream_continues_while_pending_ranges_are_capped() {
        let mut segments = vec![syn(999)];
        for i in 0..200 {
            segments.push(data(1010 + i * 2, b"x"));
        }
        segments.push(data(1000, b"AAAA"));
        segments.push(data(1004, b"BBBBBB"));
        segments.push(data(1011, b"y"));

        let s = stream(&segments);
        assert_eq!(text(&s), "AAAABBBBBBxyx");
        assert_eq!(s.pending.len(), MAX_PENDING_RANGES - 2);
    }

    #[test]
    fn capped_pending_ranges_still_grow_at_their_edges() {
        let mut segments = vec![syn(999)];
        for i in 0..200 {
            segments.push(data(1010 + i * 3, b"x"));
        }
        segments.push(data(1009, b"w"));
        segments.push(data(1011, b"y"));

        let s = stream(&segments);
        assert_eq!(s.pending.len(), MAX_PENDING_RANGES);
        assert_eq!(s.pending.get(&9), Some(&b"w".to_vec()));
        assert_eq!(s.pending.get(&10), Some(&b"xy".to_vec()));
    }

    #[test]
    fn capped_pending_ranges_keep_what_is_closest_to_the_assembled_part() {
        let mut segments = vec![syn(999)];
        for i in 0..MAX_PENDING_RANGES as u32 {
            segments.push(data(5000 + i * 3, b"x"));
        }
        segments.push(data(1004, b"BB"));
        segments.push(data(9000, b"z"));

        let mut s = stream_with_limit(&segments, 100_000);
        assert_eq!(s.pending.len(), MAX_PENDING_RANGES);
        assert_eq!(s.pending.first_key_value(), Some((&4, &b"BB".to_vec())));
        assert_eq!(s.pending.last_key_value().map(|(at, _)| *at), Some(4000 + (MAX_PENDING_RANGES - 2) * 3));

        s.register(&data(1000, b"AAAA"), 100_000);
        assert_eq!(text(&s), "AAAABB");
    }

    #[test]
    fn payload_ahead_of_a_pending_range_is_not_copied_into_it() {
        let mut s = stream(&[syn(999), data(1004, b"BB"), data(1008, b"DD"), data(1006, b"CC")]);
        assert_eq!(s.pending.get(&4), Some(&b"BBCC".to_vec()));
        assert_eq!(s.pending.get(&8), Some(&b"DD".to_vec()));

        s.register(&data(1000, b"AAAA"), LIMIT);
        assert_eq!(text(&s), "AAAABBCCDD");
        assert!(!s.has_hole());
    }

    #[test]
    fn single_bytes_in_descending_order_do_not_grow_a_range() {
        let mut segments = vec![syn(999), data(1500, &[b'x'; 400])];
        for i in 1..=200 {
            segments.push(data(1500 - i, b"y"));
        }

        let s = stream(&segments);
        assert_eq!(s.pending.len(), MAX_PENDING_RANGES);
        assert!(s.pending.values().all(|held| held.len() == 1));
    }

    #[test]
    fn without_syn_the_start_stops_moving_once_it_cost_too_much() {
        let mut s = stream_with_limit(&[data(2000, &[b'x'; 100])], 100);
        for i in 1..=20 {
            s.register(&data(2000 - i, b"y"), 100);
        }

        assert_eq!(s.assembled().len(), 100);
        assert_eq!(s.assembled().iter().filter(|b| **b == b'y').count(), GUESSED_BASE_MOVE_BUDGET);
    }

    #[test]
    fn syn_processed_late_keeps_all_pending_ranges() {
        let mut segments = vec![data(1010, b"A")];
        for i in 0..MAX_PENDING_RANGES as u32 {
            segments.push(data(1020 + i * 3, b"x"));
        }
        segments.push(syn(999));

        let s = stream(&segments);
        assert_eq!(text(&s), "");
        assert_eq!(s.pending.len(), MAX_PENDING_RANGES + 1);
    }

    #[test]
    fn syn_processed_late_joins_what_then_touches() {
        let s = stream(&[data(1010, b"x"), data(1014, b"DD"), data(1012, b"CC"), syn(1011)]);
        assert_eq!(text(&s), "CCDD");
        assert!(!s.has_hole());
    }

    #[test]
    fn a_full_stream_holds_no_more_than_the_limit() {
        let mut s = TcpStream::default();
        s.register(&syn(999), 100_000);
        for i in 0..1100 {
            s.register(&data(1000 + i * 100, &[0u8; 100]), 100_000);
        }

        assert_eq!(s.assembled().len(), 100_000);
        assert_eq!(s.assembled.capacity(), 100_000);
    }

    #[test]
    fn random_cuts_orders_and_repetitions() {
        let original: Vec<u8> = (0..600u32).map(|i| (i * 7 + i / 13) as u8).collect();
        let mut seed: u32 = 0x1234_5678;
        let mut next = |bound: u32| {
            seed ^= seed << 13;
            seed ^= seed >> 17;
            seed ^= seed << 5;
            seed % bound
        };

        for round in 0..2000 {
            let initial = [0xFFFF_FF00u32, 0, 77, 0xFFFF_FFFF, 0x7FFF_FFF0][round % 5];
            let with_syn = round % 3 != 0;
            let mut s = TcpStream::default();
            let mut covered = vec![false; original.len()];

            if with_syn && round % 2 == 0 {
                s.register(&syn(initial), LIMIT);
            }

            let syn_first = with_syn && round % 2 == 0;
            let mut lowest: Option<usize> = None;
            let mut cost = 0;

            for _ in 0..80 {
                let from = next(original.len() as u32) as usize;
                let to = (from + 1 + next(120) as usize).min(original.len());
                let assembled = s.assembled().len();
                s.register(&data(initial.wrapping_add(1).wrapping_add(from as u32), &original[from..to]), LIMIT);

                if !syn_first && lowest.is_some_and(|lowest| from < lowest) {
                    if cost + assembled > LIMIT * GUESSED_BASE_MOVE_BUDGET {
                        continue;
                    }
                    cost += assembled;
                }

                if lowest.is_none_or(|lowest| from < lowest) {
                    lowest = Some(from);
                }

                covered[from..to].iter_mut().for_each(|c| *c = true);
            }

            if with_syn && round % 2 != 0 {
                s.register(&syn(initial), LIMIT);
            }

            let first = if with_syn { 0 } else { covered.iter().position(|c| *c).unwrap() };
            let contiguous = covered[first..].iter().take_while(|c| **c).count();

            assert_eq!(s.assembled(), &original[first..first + contiguous], "round {round}");
            assert_eq!(s.has_hole(), covered[first + contiguous..].iter().any(|c| *c), "round {round}");
        }
    }

}
