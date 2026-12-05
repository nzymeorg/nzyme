use chrono::{DateTime, Utc};
use crate::state::tables::tcp_stream::distance;
use crate::wired::packets::TcpSegment;

// A network stack only closes a connection on a reset that carries exactly the sequence number it waits for
// next (RFC 5961). A tap that took every reset would stop following a session that both hosts go on with.
#[derive(Default, Debug)]
pub struct TcpSequence {
    // Sequence number of the SYN and the one behind its payload.
    syn: Option<(u32, u32)>,
    next: Option<u32>,
    moved_at: Option<DateTime<Utc>>,
    // True once the receiver acknowledged something. Until then, a new SYN starts over.
    settled: bool,
    reset: Option<(u32, DateTime<Utc>)>
}

impl TcpSequence {

    pub fn register(&mut self, segment: &TcpSegment) {
        let sequence_number = segment.sequence_number;

        if segment.flags.reset {
            self.reset = Some((sequence_number, segment.timestamp));
            return;
        }

        if segment.flags.syn {
            if self.settled {
                return;
            }

            let first = sequence_number.wrapping_add(1);
            let end = first.wrapping_add(segment.payload.len() as u32);

            match self.syn {
                Some((syn, known_end)) if syn == sequence_number => {
                    if distance(known_end, end) > 0 {
                        self.syn = Some((syn, end));
                    }
                },
                _ => {
                    // Payload on a SYN only counts once the receiver acknowledges it.
                    self.syn = Some((sequence_number, end));
                    self.move_to(first, segment.timestamp);
                }
            }

            return;
        }

        let Some(next) = self.next else {
            return;
        };

        let mut end = sequence_number.wrapping_add(segment.payload.len() as u32);
        if segment.flags.fin {
            end = end.wrapping_add(1);
        }

        // A segment behind a hole waits at the receiver. Its acknowledgment tells when the hole is closed.
        if distance(next, sequence_number) <= 0 && distance(next, end) > 0 {
            self.move_to(end, segment.timestamp);
        }
    }

    pub fn acknowledged(&mut self, acknowledgment_number: u32, at: DateTime<Utc>) {
        let ahead = self.next.map_or(true, |next| distance(next, acknowledgment_number) > 0);

        if ahead || !self.settled {
            self.move_to(acknowledgment_number, at);
        }

        self.settled = true;
    }

    /*
     * Segments are processed by several threads, in another order than they were captured. Only segments captured
     * before the reset say what the receiver was waiting for when the reset reached it, whenever they are processed.
     * With the same capture time the order is unknown, and the reset does not count.
     */
    pub fn is_reset(&self) -> bool {
        match (self.next, self.moved_at, self.reset) {
            (Some(next), Some(moved_at), Some((sequence_number, at))) => sequence_number == next && moved_at < at,
            _ => false
        }
    }

    #[cfg(test)]
    pub fn next(&self) -> Option<u32> {
        self.next
    }

    pub fn has_ignored_reset(&self) -> bool {
        self.reset.is_some() && !self.is_reset()
    }

    pub fn syn_is_acknowledged_by(&self, acknowledgment_number: u32) -> bool {
        self.syn.is_some_and(|(syn, end)| {
            distance(syn, acknowledgment_number) > 0 && distance(acknowledgment_number, end) >= 0
        })
    }

    fn move_to(&mut self, next: u32, at: DateTime<Utc>) {
        if self.next == Some(next) {
            return;
        }

        self.next = Some(next);
        self.moved_at = Some(self.moved_at.map_or(at, |moved_at| moved_at.max(at)));
    }

}

#[cfg(test)]
mod tests {
    use chrono::Duration;
    use crate::state::tables::tcp_table::tests::{flags, segment};
    use super::*;

    const SYN: u32 = 1000;
    const FIRST: u32 = SYN + 1;

    fn at(microseconds: i64) -> DateTime<Utc> {
        DateTime::<Utc>::UNIX_EPOCH + Duration::microseconds(microseconds)
    }

    fn syn(sequence_number: u32, payload: &[u8], time: i64) -> TcpSegment {
        let mut syn = segment(flags(true, false, false, false, false, false), vec![]);
        syn.sequence_number = sequence_number;
        syn.payload = payload.to_vec();
        syn.timestamp = at(time);
        syn
    }

    fn data(sequence_number: u32, payload: &[u8], time: i64) -> TcpSegment {
        let mut data = segment(flags(false, true, false, false, true, false), vec![]);
        data.sequence_number = sequence_number;
        data.payload = payload.to_vec();
        data.timestamp = at(time);
        data
    }

    fn fin(sequence_number: u32, time: i64) -> TcpSegment {
        let mut fin = data(sequence_number, b"", time);
        fin.flags.fin = true;
        fin
    }

    fn reset(sequence_number: u32, time: i64) -> TcpSegment {
        let mut reset = segment(flags(false, false, false, true, false, false), vec![]);
        reset.sequence_number = sequence_number;
        reset.timestamp = at(time);
        reset
    }

    fn sequence(segments: &[TcpSegment]) -> TcpSequence {
        let mut sequence = TcpSequence::default();
        for segment in segments {
            sequence.register(segment);
        }
        sequence
    }

    #[test]
    fn reset_with_the_next_sequence_number_counts() {
        assert!(sequence(&[syn(SYN, b"", 1), reset(FIRST, 2)]).is_reset());
        assert!(sequence(&[syn(SYN, b"", 1), data(FIRST, b"hello", 2), reset(FIRST + 5, 3)]).is_reset());
    }

    #[test]
    fn reset_with_another_sequence_number_does_not_count() {
        for sequence_number in [SYN, FIRST, FIRST + 4, FIRST + 6, FIRST + 1000, 0, FIRST.wrapping_add(1 << 31)] {
            let sequence = sequence(&[syn(SYN, b"", 1), data(FIRST, b"hello", 2), reset(sequence_number, 3)]);

            assert!(!sequence.is_reset());
            assert!(sequence.has_ignored_reset());
        }
    }

    #[test]
    fn later_reset_replaces_an_ignored_one() {
        let sequence = sequence(&[syn(SYN, b"", 1), reset(FIRST + 700, 2), reset(FIRST, 3)]);

        assert!(sequence.is_reset());
        assert!(!sequence.has_ignored_reset());
    }

    #[test]
    fn fin_takes_a_sequence_number() {
        assert!(sequence(&[syn(SYN, b"", 1), fin(FIRST, 2), reset(FIRST + 1, 3)]).is_reset());
        assert!(!sequence(&[syn(SYN, b"", 1), fin(FIRST, 2), reset(FIRST, 3)]).is_reset());
    }

    #[test]
    fn retransmission_and_keepalive_do_not_move() {
        let segments = [
            syn(SYN, b"", 1), data(FIRST, b"hello", 2),
            data(FIRST, b"hello", 3), data(FIRST + 4, b"", 4), data(FIRST + 4, b"o", 5), syn(SYN, b"", 6)
        ];

        assert_eq!(sequence(&segments).next(), Some(FIRST + 5));
    }

    #[test]
    fn retransmission_with_more_payload_moves() {
        assert_eq!(sequence(&[syn(SYN, b"", 1), data(FIRST, b"he", 2), data(FIRST, b"hello", 3)]).next(), Some(FIRST + 5));
    }

    #[test]
    fn segment_behind_a_hole_moves_nothing_until_it_is_acknowledged() {
        let mut sequence = sequence(&[syn(SYN, b"", 1), data(FIRST + 5, b"world", 2)]);
        assert_eq!(sequence.next(), Some(FIRST));

        sequence.register(&reset(FIRST + 10, 3));
        assert!(!sequence.is_reset());

        sequence.acknowledged(FIRST + 10, at(4));
        assert_eq!(sequence.next(), Some(FIRST + 10));
        assert!(!sequence.is_reset());

        sequence.register(&reset(FIRST + 10, 5));
        assert!(sequence.is_reset());
    }

    #[test]
    fn acknowledgment_moves_ahead_only() {
        let mut sequence = sequence(&[syn(SYN, b"", 1)]);

        sequence.acknowledged(FIRST, at(2));
        sequence.acknowledged(FIRST + 100, at(3));
        sequence.acknowledged(FIRST + 50, at(4));
        sequence.acknowledged(SYN.wrapping_sub(1 << 30), at(5));

        assert_eq!(sequence.next(), Some(FIRST + 100));
    }

    #[test]
    fn acknowledgment_that_moves_nothing_keeps_a_reset() {
        let mut sequence = sequence(&[syn(SYN, b"", 1), data(FIRST, b"hello", 2), reset(FIRST + 5, 3)]);

        sequence.acknowledged(FIRST + 5, at(4));

        assert!(sequence.is_reset());
    }

    #[test]
    fn reset_processed_ahead_of_segments_captured_before_it() {
        let mut sequence = sequence(&[syn(SYN, b"", 1), reset(FIRST + 10, 4)]);
        assert!(!sequence.is_reset());

        sequence.register(&data(FIRST + 5, b"world", 3));
        assert!(!sequence.is_reset());

        sequence.register(&data(FIRST, b"hello", 2));
        assert!(!sequence.is_reset());

        sequence.acknowledged(FIRST + 10, at(3));
        assert!(sequence.is_reset());
    }

    #[test]
    fn segment_captured_after_a_reset_does_not_make_it_count() {
        let mut ahead_of_data = sequence(&[syn(SYN, b"", 1), reset(FIRST + 5, 2), data(FIRST, b"hello", 3)]);
        assert!(!ahead_of_data.is_reset());

        ahead_of_data.acknowledged(FIRST + 5, at(4));
        ahead_of_data.register(&data(FIRST + 5, b"", 5));
        assert!(!ahead_of_data.is_reset());

        let processed_late = sequence(&[syn(SYN, b"", 1), data(FIRST, b"hello", 3), reset(FIRST + 5, 2)]);
        assert!(!processed_late.is_reset());

        let acknowledged_late = {
            let mut sequence = sequence(&[syn(SYN, b"", 1), reset(FIRST + 5, 2)]);
            sequence.acknowledged(FIRST + 5, at(3));
            sequence
        };
        assert!(!acknowledged_late.is_reset());
    }

    #[test]
    fn segment_captured_with_a_reset_does_not_make_it_count() {
        assert!(!sequence(&[syn(SYN, b"", 1), data(FIRST, b"hello", 2), reset(FIRST + 5, 2)]).is_reset());
        assert!(!sequence(&[syn(SYN, b"", 1), reset(FIRST + 5, 2), data(FIRST, b"hello", 2)]).is_reset());
    }

    #[test]
    fn earlier_segment_does_not_hide_a_later_one_that_moved() {
        let sequence = sequence(&[
            syn(SYN, b"", 1), reset(FIRST + 10, 3), data(FIRST, b"hello", 4), data(FIRST + 5, b"world", 2)
        ]);

        assert!(!sequence.is_reset());
    }

    #[test]
    fn new_syn_starts_over_until_the_receiver_acknowledged() {
        let mut sequence = sequence(&[syn(SYN, b"", 1), syn(70_000, b"", 2)]);
        assert_eq!(sequence.next(), Some(70_001));
        assert!(sequence.syn_is_acknowledged_by(70_001));
        assert!(!sequence.syn_is_acknowledged_by(FIRST));

        sequence.acknowledged(70_001, at(3));
        sequence.register(&syn(90_000, b"", 4));
        assert_eq!(sequence.next(), Some(70_001));
    }

    #[test]
    fn first_acknowledgment_settles_what_the_receiver_took() {
        let mut sequence = sequence(&[syn(70_000, b"", 1)]);
        sequence.acknowledged(FIRST, at(2));
        assert_eq!(sequence.next(), Some(FIRST));

        let mut with_payload = self::sequence(&[syn(SYN, b"hello", 1)]);
        assert_eq!(with_payload.next(), Some(FIRST));
        with_payload.acknowledged(FIRST + 3, at(2));
        assert_eq!(with_payload.next(), Some(FIRST + 3));
    }

    #[test]
    fn without_syn_the_first_acknowledgment_starts() {
        let mut sequence = sequence(&[data(FIRST, b"hello", 1), reset(FIRST + 5, 2)]);
        assert_eq!(sequence.next(), None);
        assert!(!sequence.is_reset());

        sequence.acknowledged(FIRST + 5, at(1));
        assert!(sequence.is_reset());
    }

    #[test]
    fn syn_is_acknowledged_up_to_the_end_of_its_payload() {
        let plain = sequence(&[syn(SYN, b"", 1)]);
        assert!(plain.syn_is_acknowledged_by(FIRST));
        assert!(!plain.syn_is_acknowledged_by(SYN));
        assert!(!plain.syn_is_acknowledged_by(FIRST + 1));
        assert!(!plain.syn_is_acknowledged_by(0));

        let with_payload = sequence(&[syn(SYN, b"hello", 1), syn(SYN, b"", 2)]);
        assert!(with_payload.syn_is_acknowledged_by(FIRST));
        assert!(with_payload.syn_is_acknowledged_by(FIRST + 5));
        assert!(!with_payload.syn_is_acknowledged_by(FIRST + 6));

        assert!(!TcpSequence::default().syn_is_acknowledged_by(FIRST));
    }

    #[test]
    fn sequence_numbers_wrap_around() {
        let start = u32::MAX - 2;
        let sequence = sequence(&[
            syn(start, b"", 1), data(start.wrapping_add(1), b"hello", 2), reset(start.wrapping_add(6), 3)
        ]);

        assert_eq!(sequence.next(), Some(3));
        assert!(sequence.is_reset());
    }
}
