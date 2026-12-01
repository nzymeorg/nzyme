use std::collections::{HashMap, VecDeque};
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

use log::error;

// Time a frame needs from the radio until the kernel stamps it.
const SETTLE_MICROS: u64 = 20_000;

const UNFINISHED_CHANGE_MICROS: u64 = 1_000_000;

// A capture that is behind still reads frames of earlier changes.
const REMEMBERED_CHANGES: usize = 4;

struct Change {
    started_at: u64,
    finished_at: Option<u64>
}

#[derive(Default)]
struct InterfaceChanges {
    changes: VecDeque<Change>,
    rejected_frames: u64
}

/*
 * During a channel change, the radio passes through the default channel of the driver (see AssignedFrequencies)
 * and the driver reports frames with the frequency it is configured to when it gets to them. The kernel changes
 * the channel while the netlink send runs. Frames are compared by the time the kernel received them, not by the
 * time they were read.
 */
pub struct ChannelChangeGuard {
    interfaces: Mutex<HashMap<String, InterfaceChanges>>
}

impl ChannelChangeGuard {

    pub fn new() -> Self {
        Self { interfaces: Mutex::new(HashMap::new()) }
    }

    pub fn begin(&self, interface_name: &str) {
        self.begin_at(interface_name, now());
    }

    // Returns the duration of the change in microseconds.
    pub fn finish(&self, interface_name: &str) -> Option<u64> {
        self.finish_at(interface_name, now())
    }

    // Returns how many frames of the interface were rejected so far if this one is.
    pub fn reject(&self, interface_name: &str, received_at: u64) -> Option<u64> {
        let mut interfaces = self.lock()?;
        let interface = interfaces.get_mut(interface_name)?;

        let changing = interface.changes.iter().any(|change| {
            let until = match change.finished_at {
                Some(finished_at) => finished_at.saturating_add(SETTLE_MICROS),
                None => change.started_at.saturating_add(UNFINISHED_CHANGE_MICROS)
            };

            received_at >= change.started_at && received_at <= until
        });

        if !changing {
            return None;
        }

        interface.rejected_frames += 1;
        Some(interface.rejected_frames)
    }

    fn begin_at(&self, interface_name: &str, at: u64) {
        let Some(mut interfaces) = self.lock() else { return };
        let interface = interfaces.entry(interface_name.to_string()).or_default();

        if interface.changes.len() >= REMEMBERED_CHANGES {
            interface.changes.pop_front();
        }

        interface.changes.push_back(Change { started_at: at, finished_at: None });
    }

    fn finish_at(&self, interface_name: &str, at: u64) -> Option<u64> {
        let mut interfaces = self.lock()?;
        let change = interfaces.get_mut(interface_name)?.changes.back_mut()?;

        if change.finished_at.is_some() {
            return None;
        }

        change.finished_at = Some(at);
        Some(at.saturating_sub(change.started_at))
    }

    fn lock(&self) -> Option<std::sync::MutexGuard<'_, HashMap<String, InterfaceChanges>>> {
        match self.interfaces.lock() {
            Ok(interfaces) => Some(interfaces),
            Err(e) => {
                error!("Could not acquire channel change guard mutex: {}", e);
                None
            }
        }
    }

}

pub fn rejected_frames_gauge_name(interface_name: &str) -> String {
    format!("captures.{}.channel_change_frames", interface_name)
}

pub fn timer_name(interface_name: &str) -> String {
    format!("captures.{}.timer.channel_change", interface_name)
}

pub fn micros_since_epoch(seconds: i64, microseconds: i64) -> u64 {
    u64::try_from(seconds.saturating_mul(1_000_000).saturating_add(microseconds)).unwrap_or(0)
}

fn now() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH)
        .map(|d| u64::try_from(d.as_micros()).unwrap_or(u64::MAX))
        .unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use super::*;

    const T: u64 = 1_800_000_000_000_000;

    #[test]
    fn accepts_frames_of_an_interface_that_never_changed() {
        let guard = ChannelChangeGuard::new();

        assert_eq!(guard.reject("wlan5g", T), None);
    }

    #[test]
    fn rejects_frames_received_while_a_change_is_in_progress() {
        let guard = ChannelChangeGuard::new();
        guard.begin_at("wlan5g", T);

        assert_eq!(guard.reject("wlan5g", T - 1), None);
        assert_eq!(guard.reject("wlan5g", T), Some(1));
        assert_eq!(guard.reject("wlan5g", T + 60_000), Some(2));
    }

    #[test]
    fn rejects_frames_until_the_radio_has_settled() {
        let guard = ChannelChangeGuard::new();
        guard.begin_at("wlan5g", T);
        assert_eq!(guard.finish_at("wlan5g", T + 60_000), Some(60_000));

        assert_eq!(guard.reject("wlan5g", T - 1), None);
        assert_eq!(guard.reject("wlan5g", T + 30_000), Some(1));
        assert_eq!(guard.reject("wlan5g", T + 60_000), Some(2));
        assert_eq!(guard.reject("wlan5g", T + 60_000 + SETTLE_MICROS), Some(3));
        assert_eq!(guard.reject("wlan5g", T + 60_000 + SETTLE_MICROS + 1), None);
        assert_eq!(guard.reject("wlan5g", T + 900_000), None);
    }

    #[test]
    fn judges_every_interface_by_its_own_changes() {
        let guard = ChannelChangeGuard::new();
        guard.begin_at("wlan5g", T);

        assert_eq!(guard.reject("wlan2g", T + 10), None);

        guard.begin_at("wlan2g", T + 500_000);
        assert_eq!(guard.finish_at("wlan5g", T + 40_000), Some(40_000));

        assert_eq!(guard.reject("wlan2g", T + 10), None);
        assert_eq!(guard.reject("wlan2g", T + 500_010), Some(1));
        assert_eq!(guard.reject("wlan5g", T + 500_010), None);
        assert_eq!(guard.reject("wlan5g", T + 10), Some(1));
    }

    #[test]
    fn remembers_earlier_changes_for_frames_that_are_read_late() {
        let guard = ChannelChangeGuard::new();
        for hop in 0..REMEMBERED_CHANGES as u64 {
            guard.begin_at("wlan5g", T + hop * 1_000_000);
            guard.finish_at("wlan5g", T + hop * 1_000_000 + 50_000);
        }

        assert_eq!(guard.reject("wlan5g", T + 10_000), Some(1));
        assert_eq!(guard.reject("wlan5g", T + 500_000), None);
        assert_eq!(guard.reject("wlan5g", T + 2_010_000), Some(2));
        assert_eq!(guard.reject("wlan5g", T + 3_060_000), Some(3));

        guard.begin_at("wlan5g", T + 4_000_000);

        assert_eq!(guard.reject("wlan5g", T + 10_000), None);
        assert_eq!(guard.reject("wlan5g", T + 1_010_000), Some(4));
        assert_eq!(guard.reject("wlan5g", T + 4_000_000), Some(5));
    }

    #[test]
    fn stops_rejecting_when_a_change_is_never_finished() {
        let guard = ChannelChangeGuard::new();
        guard.begin_at("wlan5g", T);

        assert_eq!(guard.reject("wlan5g", T + UNFINISHED_CHANGE_MICROS), Some(1));
        assert_eq!(guard.reject("wlan5g", T + UNFINISHED_CHANGE_MICROS + 1), None);
    }

    #[test]
    fn finishes_a_change_once() {
        let guard = ChannelChangeGuard::new();

        assert_eq!(guard.finish_at("wlan5g", T), None);

        guard.begin_at("wlan5g", T);
        assert_eq!(guard.finish_at("wlan5g", T + 40_000), Some(40_000));
        assert_eq!(guard.finish_at("wlan5g", T + 90_000), None);
        assert_eq!(guard.reject("wlan5g", T + 40_000 + SETTLE_MICROS + 1), None);
    }

    #[test]
    fn survives_a_clock_that_was_set_back() {
        let guard = ChannelChangeGuard::new();
        guard.begin_at("wlan5g", T);

        assert_eq!(guard.finish_at("wlan5g", T - 5_000_000), Some(0));
        assert_eq!(guard.reject("wlan5g", T), None);
        assert_eq!(guard.reject("wlan5g", T - 5_000_000), None);
    }

    #[test]
    fn uses_the_clock_for_real_changes() {
        let guard = ChannelChangeGuard::new();
        let before = now();
        guard.begin("wlan5g");

        assert_eq!(guard.reject("wlan5g", before.saturating_sub(1_000_000)), None);
        assert_eq!(guard.reject("wlan5g", now()), Some(1));
        assert!(guard.finish("wlan5g").is_some());
        assert_eq!(guard.reject("wlan5g", now() + SETTLE_MICROS + 1_000_000), None);
    }

    #[test]
    fn converts_kernel_timestamps() {
        assert_eq!(micros_since_epoch(1_800_000_000, 123_456), 1_800_000_000_123_456);
        assert_eq!(micros_since_epoch(0, 0), 0);
        assert_eq!(micros_since_epoch(-1, 0), 0);
        assert_eq!(micros_since_epoch(i64::MAX, 999_999), u64::try_from(i64::MAX).unwrap());
    }

    #[test]
    fn names_gauge_and_timer_after_the_capture() {
        assert_eq!(rejected_frames_gauge_name("wlp1s0u1u2"), "captures.wlp1s0u1u2.channel_change_frames");
        assert_eq!(timer_name("wlp1s0u1u2"), "captures.wlp1s0u1u2.timer.channel_change");
    }

}
