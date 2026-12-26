use std::collections::HashMap;

pub const MAX_SENDERS_PER_BSSID: usize = 4;
pub const MAX_TRACKED_BSSIDS: usize = 10_000;

const TOLERANCE_MICROS: u64 = 1_500_000;
const HALF_WINDOW_MICROS: i64 = 60_000_000;
const UNCONFIRMED_TTL_MICROS: i64 = 30_000_000;
const REPLACEABLE_AFTER_MICROS: i64 = 2_000_000;
const CONFIRMED_TTL_MICROS: i64 = 600_000_000;

// No device runs for a century, and with this bound none of the sums below can overflow.
const MAX_UPTIME_MICROS: u64 = 3_155_760_000_000_000;

/*
 * A device is known by the clock it sends in its timestamp field. Most clocks run: the time the device started at
 * stays the same. Some stand still or move very slowly: the value itself stays the same, whatever it is.
 */
#[derive(Clone, Copy, Debug, PartialEq)]
enum Clock {
    Running,
    Fixed
}

impl Clock {

    // A running clock is no longer near a value after seconds, so a fixed one has to stay there for longer.
    fn confirmed_after_micros(&self) -> i64 {
        match self {
            Clock::Running => 5_000_000,
            Clock::Fixed => 30_000_000
        }
    }

    fn rate_allowance_per_mille(&self) -> u64 {
        match self {
            Clock::Running => 2,
            Clock::Fixed => 10
        }
    }

}

#[derive(Debug, PartialEq)]
pub struct ReportedSender {
    pub started_age_micros: Option<u64>,
    pub fixed_timestamp: Option<i64>,
    pub frames: u32,
    pub signal_strength: Option<f32>
}

// The reference of a running clock is the time its device started at, the one of a fixed clock is its value.
struct Sender {
    clock: Clock,
    first_seen: i64,
    last_seen: i64,
    first_reference: i64,
    half_window_started: i64,
    earliest: i64,
    earliest_before: Option<i64>,
    frames: u32,
    signal_sum: i64,
    signal_frames: u32
}

impl Sender {

    fn reference(&self) -> i64 {
        self.earliest_before.map_or(self.earliest, |before| before.min(self.earliest))
    }

    fn is_confirmed(&self) -> bool {
        self.last_seen - self.first_seen >= self.clock.confirmed_after_micros()
    }

    fn runs_at_wrong_rate(&self) -> bool {
        let heard_for = (self.last_seen - self.first_seen).unsigned_abs();

        self.reference().abs_diff(self.first_reference)
            > TOLERANCE_MICROS + heard_for / 1000 * self.clock.rate_allowance_per_mille()
    }

    /*
     * A frame that waited in the access point before it was sent has a start time that is too late, and a clock
     * that stands still wanders above its value. The earliest reference of the last one to two minutes is the one
     * closest to the truth.
     */
    fn heard(&mut self, received_micros: i64, reference: i64, signal_strength: Option<i8>) {
        // Frames of several captures do not arrive in the order they were captured in.
        self.last_seen = self.last_seen.max(received_micros);

        if received_micros - self.half_window_started >= HALF_WINDOW_MICROS {
            self.earliest_before = Some(self.earliest);
            self.earliest = reference;
            self.half_window_started = received_micros;
        } else {
            self.earliest = self.earliest.min(reference);
        }

        self.frames = self.frames.saturating_add(1);
        if let Some(signal_strength) = signal_strength {
            self.signal_sum += signal_strength as i64;
            self.signal_frames += 1;
        }
    }

}

// All times are microseconds on a clock that only runs forward, not the time of day: the time of day of a tap can
// be wrong and can be set while it runs.
pub struct Senders {
    by_bssid: HashMap<String, Vec<Sender>>,
    max_bssids: usize,
    hop_cycle_micros: i64,
    pub rejected: u64
}

impl Default for Senders {
    fn default() -> Self {
        Self::with_capacity(MAX_TRACKED_BSSIDS)
    }
}

impl Senders {

    pub fn with_capacity(max_bssids: usize) -> Self {
        Self { by_bssid: HashMap::new(), max_bssids, hop_cycle_micros: 0, rejected: 0 }
    }

    pub fn set_hop_cycle(&mut self, micros: i64) {
        self.hop_cycle_micros = micros.clamp(0, CONFIRMED_TTL_MICROS);
    }

    fn unconfirmed_ttl(&self) -> i64 {
        (2 * self.hop_cycle_micros + 10_000_000).clamp(UNCONFIRMED_TTL_MICROS, CONFIRMED_TTL_MICROS)
    }

    fn is_expired(sender: &Sender, now: i64, unconfirmed_ttl: i64) -> bool {
        now - sender.last_seen > if sender.is_confirmed() { CONFIRMED_TTL_MICROS } else { unconfirmed_ttl }
    }

    fn find(senders: &[Sender], clock: Clock, reference: i64) -> Option<usize> {
        let near = senders.iter()
            .enumerate()
            .filter(|(_, sender)| sender.clock == clock && reference.abs_diff(sender.reference()) <= TOLERANCE_MICROS);

        match clock {
            // A late frame looks like a later start, so of the senders it can be from, the earliest is the likely one.
            Clock::Running => near.min_by_key(|(_, sender)| sender.reference()),
            Clock::Fixed => near.min_by_key(|(_, sender)| reference.abs_diff(sender.reference()))
        }.map(|(position, _)| position)
    }

    fn find_or_place(senders: &mut Vec<Sender>,
                     clock: Clock,
                     reference: i64,
                     received_micros: i64,
                     replaceable_after: i64) -> Option<usize> {
        if let Some(position) = Self::find(senders, clock, reference) {
            return Some(position);
        }

        if senders.iter().filter(|sender| sender.clock == clock).count() >= MAX_SENDERS_PER_BSSID {
            // Only what was not heard again gives up its place, or made-up timestamps push out real senders.
            let replaceable = senders.iter()
                .enumerate()
                .filter(|(_, sender)| sender.clock == clock && !sender.is_confirmed()
                    && received_micros - sender.last_seen >= replaceable_after)
                .min_by_key(|(_, sender)| (sender.last_seen - sender.first_seen, sender.last_seen))
                .map(|(position, _)| position)?;

            senders.swap_remove(replaceable);
        }

        senders.push(Sender {
            clock,
            first_seen: received_micros,
            last_seen: received_micros,
            first_reference: reference,
            half_window_started: received_micros,
            earliest: reference,
            earliest_before: None,
            frames: 0,
            signal_sum: 0,
            signal_frames: 0
        });

        Some(senders.len() - 1)
    }

    pub fn register(&mut self, bssid: &str, received_micros: i64, timestamp_micros: u64, signal_strength: Option<i8>) {
        let unconfirmed_ttl = self.unconfirmed_ttl();
        let replaceable_after = self.hop_cycle_micros + REPLACEABLE_AFTER_MICROS;

        if !self.by_bssid.contains_key(bssid) {
            if self.by_bssid.len() >= self.max_bssids {
                self.rejected += 1;
                return;
            }

            self.by_bssid.insert(bssid.to_string(), Vec::new());
        }

        let senders = match self.by_bssid.get_mut(bssid) {
            Some(senders) => senders,
            None => return
        };

        senders.retain(|sender| !Self::is_expired(sender, received_micros, unconfirmed_ttl));

        let started_at = if timestamp_micros <= MAX_UPTIME_MICROS {
            Some(received_micros - timestamp_micros as i64)
        } else {
            None
        };
        // The bits as they are. Near values stay near, also the ones above the middle of the range.
        let value = timestamp_micros as i64;

        let references = [(Clock::Running, started_at), (Clock::Fixed, Some(value))];

        // A frame of a known sender is no sign of a sender of the other kind.
        for (clock, reference) in references {
            let confirmed = reference
                .and_then(|reference| Self::find(senders, clock, reference).map(|position| (position, reference)))
                .filter(|(position, _)| senders[*position].is_confirmed());

            if let Some((position, reference)) = confirmed {
                senders[position].heard(received_micros, reference, signal_strength);
                return;
            }
        }

        for (clock, reference) in references {
            let placed = reference.and_then(|reference|
                Self::find_or_place(senders, clock, reference, received_micros, replaceable_after)
                    .map(|position| (position, reference)));

            if let Some((position, reference)) = placed {
                senders[position].heard(received_micros, reference, signal_strength);
            }
        }
    }

    pub fn take_report(&mut self, bssid: &str, now_micros: i64) -> Vec<ReportedSender> {
        let senders = match self.by_bssid.get_mut(bssid) {
            Some(senders) => senders,
            None => return Vec::new()
        };

        let mut reported: Vec<ReportedSender> = Vec::new();
        for sender in senders.iter_mut() {
            if sender.is_confirmed() && !sender.runs_at_wrong_rate() && sender.frames > 0 {
                reported.push(ReportedSender {
                    started_age_micros: match sender.clock {
                        Clock::Running => Some((now_micros - sender.reference()).max(0) as u64),
                        Clock::Fixed => None
                    },
                    fixed_timestamp: match sender.clock {
                        Clock::Running => None,
                        Clock::Fixed => Some(sender.reference())
                    },
                    frames: sender.frames,
                    signal_strength: if sender.signal_frames > 0 {
                        Some(sender.signal_sum as f32 / sender.signal_frames as f32)
                    } else {
                        None
                    }
                });
            }

            sender.frames = 0;
            sender.signal_sum = 0;
            sender.signal_frames = 0;
        }

        reported.sort_by(|a, b| b.signal_strength.partial_cmp(&a.signal_strength).unwrap_or(std::cmp::Ordering::Equal));
        reported
    }

    pub fn len(&self) -> usize {
        self.by_bssid.len()
    }

    pub fn end_report(&mut self, now_micros: i64) {
        let unconfirmed_ttl = self.unconfirmed_ttl();

        self.by_bssid.retain(|_, senders| {
            senders.retain(|sender| !Self::is_expired(sender, now_micros, unconfirmed_ttl));
            !senders.is_empty()
        });
    }

}

#[cfg(test)]
mod tests {
    use super::*;

    const AP: &str = "AA:BB:CC:00:00:01";
    const NOW: i64 = 1_798_159_396_000_000;
    const SECOND: i64 = 1_000_000;

    struct Taken {
        started_at_micros: i64,
        fixed_timestamp: Option<i64>,
        frames: u32,
        signal_strength: Option<f32>
    }

    const REPORTED_AT: i64 = NOW + 1_000_000 * SECOND;

    fn taken(senders: &mut Senders, bssid: &str) -> Vec<Taken> {
        senders.take_report(bssid, REPORTED_AT).into_iter()
            .map(|sender| Taken {
                started_at_micros: sender.started_age_micros.map_or(0, |age| REPORTED_AT - age as i64),
                fixed_timestamp: sender.fixed_timestamp,
                frames: sender.frames,
                signal_strength: sender.signal_strength
            })
            .collect()
    }

    fn frame(senders: &mut Senders, bssid: &str, started_seconds_ago: i64, at: i64, late: i64, signal: i8) {
        let uptime = (at + started_seconds_ago * SECOND) as u64;
        senders.register(bssid, NOW + at + late, uptime, Some(signal));
    }

    fn beacons(senders: &mut Senders, bssid: &str, started_seconds_ago: i64, from: i64, seconds: i64, signal: i8) {
        for i in 0..(seconds * 10) {
            frame(senders, bssid, started_seconds_ago, from + i * 100_000, (i % 7) * 3_000, signal);
        }
    }

    #[test]
    fn one_device_is_one_sender() {
        let mut senders = Senders::default();
        beacons(&mut senders, AP, 3600, 0, 30, -50);

        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 1);
        assert_eq!(report[0].started_at_micros, NOW - 3600 * SECOND);
        assert_eq!(report[0].frames, 300);
        assert_eq!(report[0].signal_strength, Some(-50.0));
    }

    #[test]
    fn two_devices_at_one_bssid_are_two_senders() {
        let mut senders = Senders::default();
        for i in 0..300 {
            frame(&mut senders, AP, 86_400, i * 100_000, 2_000, -40);
            frame(&mut senders, AP, 86_396, i * 100_000 + 50_000, 2_000, -70);
        }

        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 2);
        assert_eq!(report[0].signal_strength, Some(-40.0));
        assert_eq!(report[0].started_at_micros, NOW - 86_400 * SECOND + 2_000);
        assert_eq!(report[1].signal_strength, Some(-70.0));
        assert_eq!(report[1].started_at_micros, NOW - 86_396 * SECOND + 2_000);
    }

    #[test]
    fn frames_that_are_sent_late_stay_with_their_sender() {
        let mut senders = Senders::default();
        for i in 0..300 {
            let late = if i % 10 == 0 { 600_000 + (i % 5) * 100_000 } else { 3_000 };
            frame(&mut senders, AP, 3900, i * 100_000, late, -45);
        }

        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 1);
        assert_eq!(report[0].started_at_micros, NOW - 3900 * SECOND + 3_000);
    }

    #[test]
    fn a_sender_first_seen_late_moves_to_its_earliest_frame() {
        let mut senders = Senders::default();
        frame(&mut senders, AP, 100, 0, 900_000, -45);
        beacons(&mut senders, AP, 100, 100_000, 10, -45);

        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 1);
        assert_eq!(report[0].started_at_micros, NOW - 100 * SECOND);
    }

    #[test]
    fn a_sender_is_not_reported_before_its_clock_ran_for_some_seconds() {
        let mut senders = Senders::default();
        beacons(&mut senders, AP, 100, 0, 4, -45);
        assert!(taken(&mut senders, AP).is_empty());

        beacons(&mut senders, AP, 100, 4 * SECOND, 2, -45);
        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 1);
        assert_eq!(report[0].frames, 20);
    }

    #[test]
    fn timestamps_that_follow_nothing_make_no_sender() {
        let mut senders = Senders::default();
        for i in 0..3000i64 {
            senders.register(AP, NOW + i * 100_000, ((i * 7_919_993) % 900_000_000_000) as u64, Some(-50));
            senders.register("AA:00:00:00:00:02", NOW + i * 100_000, (i as u64).wrapping_mul(0x9E37_79B9_7F4A_7C15), Some(-50));
        }

        assert!(taken(&mut senders, AP).is_empty());
        assert!(taken(&mut senders, "AA:00:00:00:00:02").is_empty());
    }

    #[test]
    fn a_timestamp_that_stands_still_is_a_sender() {
        let mut senders = Senders::default();
        for i in 0..290i64 {
            senders.register("AA:00:00:00:00:01", NOW + i * 100_000, 0, Some(-50));
            senders.register("AA:00:00:00:00:02", NOW + i * 100_000, 123_456_000, Some(-60));
        }
        assert!(taken(&mut senders, "AA:00:00:00:00:01").is_empty());

        for i in 290..400i64 {
            senders.register("AA:00:00:00:00:01", NOW + i * 100_000, 0, Some(-50));
            senders.register("AA:00:00:00:00:02", NOW + i * 100_000, 123_456_000, Some(-60));
        }

        let zero = taken(&mut senders, "AA:00:00:00:00:01");
        assert_eq!(zero.len(), 1);
        assert_eq!(zero[0].fixed_timestamp, Some(0));
        assert_eq!(zero[0].frames, 110);
        assert_eq!(zero[0].signal_strength, Some(-50.0));

        let other = taken(&mut senders, "AA:00:00:00:00:02");
        assert_eq!(other.len(), 1);
        assert_eq!(other[0].fixed_timestamp, Some(123_456_000));
    }

    // What a device on the bench sent: a value that no clock can have, climbing for a second and falling back.
    fn stands_still(senders: &mut Senders, bssid: &str, value: u64, from: i64, seconds: i64, signal: i8) {
        for i in 0..(seconds * 20) {
            let at = from + i * 50_000;
            let drift = (at / 1000) as u64;
            senders.register(bssid, NOW + at, value.wrapping_add(drift).wrapping_add((at % SECOND) as u64), Some(signal));
        }
    }

    const BENCH_VALUE: u64 = 0xFFFF_FFFF_EB88_0000;

    #[test]
    fn a_value_too_large_for_a_clock_is_a_sender() {
        let mut senders = Senders::default();
        stands_still(&mut senders, AP, BENCH_VALUE, 0, 1800, -40);

        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 1);
        let value = report[0].fixed_timestamp.unwrap();
        assert!(value < 0);
        assert!(value.abs_diff(BENCH_VALUE as i64 + 1_800_000) < 300_000, "{}", value);
        assert_eq!(senders.by_bssid.get(AP).unwrap().iter().filter(|sender| sender.is_confirmed()).count(), 1);
    }

    #[test]
    fn a_device_with_a_clock_and_one_without_are_two_senders() {
        let mut senders = Senders::default();
        for second in 0..120 {
            beacons(&mut senders, AP, 3600, second * SECOND, 1, -40);
            stands_still(&mut senders, AP, BENCH_VALUE, second * SECOND, 1, -70);
        }

        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 2);
        assert_eq!(report[0].fixed_timestamp, None);
        assert_eq!(report[0].started_at_micros, NOW - 3600 * SECOND);
        assert_eq!(report[0].frames, 1200);
        assert_eq!(report[0].signal_strength, Some(-40.0));
        assert!(report[1].fixed_timestamp.is_some());
        assert_eq!(report[1].frames, 2400);
        assert_eq!(report[1].signal_strength, Some(-70.0));
    }

    #[test]
    fn two_devices_without_a_clock_are_two_senders() {
        let mut senders = Senders::default();
        for second in 0..120 {
            stands_still(&mut senders, AP, BENCH_VALUE, second * SECOND, 1, -40);
            stands_still(&mut senders, AP, 5_000_000, second * SECOND, 1, -70);
        }

        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 2);
        assert!(report[0].fixed_timestamp.unwrap() < 0);
        assert_eq!(report[0].signal_strength, Some(-40.0));
        assert!(report[1].fixed_timestamp.unwrap().abs_diff(5_000_000) < 200_000);
        assert_eq!(report[1].signal_strength, Some(-70.0));
    }

    #[test]
    fn a_clock_that_runs_slowly_is_neither() {
        let mut senders = Senders::default();
        for i in 0..6000i64 {
            let at = i * 100_000;
            senders.register(AP, NOW + at, (1000 * SECOND + at / 4) as u64, Some(-50));

            if i % 100 == 99 {
                assert!(taken(&mut senders, AP).is_empty());
            }
        }
    }

    #[test]
    fn a_fixed_sender_on_a_tap_with_a_long_hop_cycle() {
        let mut senders = Senders::default();
        senders.set_hop_cycle(40 * SECOND);
        for cycle in 0..4 {
            stands_still(&mut senders, AP, BENCH_VALUE, cycle * 40 * SECOND, 1, -50);
        }

        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 1);
        assert!(report[0].fixed_timestamp.is_some());
    }

    #[test]
    fn made_up_timestamps_do_not_push_out_a_confirmed_sender() {
        let mut senders = Senders::default();
        for i in 0..600i64 {
            frame(&mut senders, AP, 5000, i * 100_000, 1_000, -40);
            senders.register(AP, NOW + i * 100_000 + 10_000, ((i * 7_919_993) % 900_000_000_000) as u64, Some(-80));
            senders.register(AP, NOW + i * 100_000 + 20_000, ((i * 104_729_111) % 900_000_000_000) as u64, Some(-80));
        }

        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 1);
        assert_eq!(report[0].frames, 600);
        assert_eq!(senders.by_bssid.get(AP).unwrap().len(), 2 * MAX_SENDERS_PER_BSSID);
    }

    #[test]
    fn a_sender_is_confirmed_among_made_up_timestamps() {
        let mut senders = Senders::default();

        let mut frames: Vec<(i64, Option<u64>)> = Vec::new();
        for junk in 0..3600u64 {
            frames.push((junk as i64 * 33_000, Some((junk * 7_919_993) % 900_000_000_000)));
        }
        for beacon in 50..1200i64 {
            frames.push((beacon * 100_000 + 50_000, None));
        }
        frames.sort();

        for (at, made_up) in frames {
            match made_up {
                Some(timestamp) => senders.register(AP, NOW + at, timestamp, Some(-80)),
                None => frame(&mut senders, AP, 5000, at, 1_000, -40)
            }
        }

        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 1);
        assert!(report[0].signal_strength.unwrap() > -41.0);
    }

    #[test]
    fn no_more_than_the_limit_of_senders_per_bssid() {
        let mut senders = Senders::default();
        for i in 0..300 {
            for device in 0..7 {
                frame(&mut senders, AP, 1000 + device * 10, i * 100_000 + device * 1_000, 0, -40 - device as i8);
            }
        }

        assert_eq!(taken(&mut senders, AP).len(), MAX_SENDERS_PER_BSSID);
    }

    #[test]
    fn report_counts_start_again() {
        let mut senders = Senders::default();
        beacons(&mut senders, AP, 3600, 0, 10, -50);
        assert_eq!(taken(&mut senders, AP)[0].frames, 100);
        assert!(taken(&mut senders, AP).is_empty());

        beacons(&mut senders, AP, 3600, 10 * SECOND, 1, -60);
        let report = taken(&mut senders, AP);
        assert_eq!(report[0].frames, 10);
        assert_eq!(report[0].signal_strength, Some(-60.0));
    }

    #[test]
    fn a_clock_that_drifts_stays_one_sender() {
        let mut senders = Senders::default();
        for i in 0..7200i64 {
            let at = i * SECOND;
            let uptime = ((at + 5000 * SECOND) as f64 * 1.0001) as u64;
            senders.register(AP, NOW + at, uptime, Some(-50));
        }

        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 1);
        assert!((report[0].started_at_micros - (NOW - 5000 * SECOND)).abs() < 2 * SECOND);
        assert_eq!(senders.by_bssid.get(AP).unwrap().len(), 1);
    }

    fn heard_while_hopping(senders: &mut Senders, cycle_seconds: i64) {
        for cycle in 0..6 {
            beacons(senders, AP, 3600, cycle * cycle_seconds * SECOND, 1, -50);
        }
    }

    #[test]
    fn a_sender_is_confirmed_on_a_tap_with_a_long_hop_cycle() {
        let mut senders = Senders::default();
        senders.set_hop_cycle(40 * SECOND);
        heard_while_hopping(&mut senders, 40);

        assert_eq!(taken(&mut senders, AP).len(), 1);
    }

    #[test]
    fn a_sender_heard_less_often_than_the_hop_cycle_says_is_not_confirmed() {
        let mut senders = Senders::default();
        heard_while_hopping(&mut senders, 40);

        assert!(taken(&mut senders, AP).is_empty());
    }

    #[test]
    fn timestamps_at_the_ends_of_their_range_are_ignored() {
        let mut senders = Senders::default();
        for i in 0..100 {
            senders.register(AP, NOW + i * 100_000, i64::MAX as u64, Some(-50));
            senders.register(AP, NOW + i * 100_000, 0, Some(-50));
            senders.register(AP, NOW + i * 100_000, u64::MAX, Some(-50));
        }

        assert!(taken(&mut senders, AP).is_empty());
    }

    #[test]
    fn a_clock_that_runs_fast_is_not_reported() {
        let mut twice = Senders::default();
        let mut slightly = Senders::default();
        for i in 0..6000 {
            let at = i * 100_000;
            twice.register(AP, NOW + at, (1000 * SECOND + 2 * at) as u64, Some(-50));
            slightly.register(AP, NOW + at, (1000 * SECOND + at + at / 100) as u64, Some(-50));

            if i == 600 {
                assert!(taken(&mut twice, AP).is_empty());
                assert_eq!(taken(&mut slightly, AP).len(), 1);
            }
        }

        assert!(taken(&mut twice, AP).is_empty());
        assert!(taken(&mut slightly, AP).is_empty());
    }

    #[test]
    fn a_late_frame_goes_to_the_earlier_of_two_senders() {
        let mut senders = Senders::default();
        beacons(&mut senders, AP, 1000, 0, 10, -40);
        beacons(&mut senders, AP, 998, 0, 10, -70);
        taken(&mut senders, AP);

        frame(&mut senders, AP, 1000, 11 * SECOND, 1_200_000, -40);

        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 1);
        assert_eq!(report[0].started_at_micros, NOW - 1000 * SECOND);
    }

    #[test]
    fn a_restarted_device_is_a_new_sender() {
        let mut senders = Senders::default();
        beacons(&mut senders, AP, 3600, 0, 10, -50);
        beacons(&mut senders, AP, -20, 20 * SECOND, 10, -50);

        let report = taken(&mut senders, AP);
        assert_eq!(report.len(), 2);
    }

    #[test]
    fn senders_expire_and_empty_bssids_are_forgotten() {
        let mut senders = Senders::default();
        beacons(&mut senders, AP, 3600, 0, 10, -50);
        frame(&mut senders, "AA:BB:CC:00:00:02", 50, 0, 0, -50);

        senders.end_report(NOW + 40 * SECOND);
        assert_eq!(senders.len(), 1);

        senders.end_report(NOW + 9 * 60 * SECOND);
        assert_eq!(senders.len(), 1);

        senders.end_report(NOW + 11 * 60 * SECOND);
        assert_eq!(senders.len(), 0);
    }

    #[test]
    fn a_full_memory_takes_no_new_bssid_and_keeps_the_known() {
        let mut senders = Senders::with_capacity(2);
        beacons(&mut senders, AP, 3600, 0, 10, -50);
        frame(&mut senders, "AA:BB:CC:00:00:02", 50, 0, 0, -50);
        frame(&mut senders, "AA:BB:CC:00:00:03", 50, 0, 0, -50);
        frame(&mut senders, "AA:BB:CC:00:00:04", 50, 0, 0, -50);

        assert_eq!(senders.len(), 2);
        assert_eq!(senders.rejected, 2);
        assert_eq!(taken(&mut senders, AP).len(), 1);
    }

}
