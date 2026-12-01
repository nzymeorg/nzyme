use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;
use std::sync::atomic::{AtomicU64, Ordering};

use crate::wireless::dot11::supported_frequency::SupportedFrequency;

struct Assignment {
    frequencies: HashSet<u16>,
    rejected_frames: AtomicU64
}

/*
 * Since Linux 6.9, mac80211 puts a driver that has no channel contexts of its own on its default channel, usually
 * 2412 MHz, between two channels. Frames of that moment carry a frequency the hopper never asked for.
 */
pub struct AssignedFrequencies {
    interfaces: OnceLock<HashMap<String, Assignment>>
}

impl AssignedFrequencies {

    pub fn new() -> Self {
        Self { interfaces: OnceLock::new() }
    }

    // Sona interfaces report the frequency they tuned to themselves.
    pub fn assign(&self, device_assignments: &HashMap<String, Vec<SupportedFrequency>>) {
        let mut interfaces = HashMap::new();

        for (interface_name, assigned) in device_assignments {
            if interface_name.starts_with("sona-") || assigned.is_empty() {
                continue;
            }

            interfaces.insert(interface_name.clone(), Assignment {
                frequencies: assigned.iter().filter_map(|f| u16::try_from(f.frequency).ok()).collect(),
                rejected_frames: AtomicU64::new(0)
            });
        }

        let _ = self.interfaces.set(interfaces);
    }

    pub fn interface_names(&self) -> Vec<String> {
        self.interfaces.get().map(|i| i.keys().cloned().collect()).unwrap_or_default()
    }

    // Returns how many frames of the interface were rejected so far if this one is.
    pub fn reject(&self, interface_name: &str, frequency: u16) -> Option<u64> {
        let assignment = self.interfaces.get()?.get(interface_name)?;

        if assignment.frequencies.contains(&frequency) {
            return None;
        }

        Some(assignment.rejected_frames.fetch_add(1, Ordering::Relaxed) + 1)
    }

}

pub fn rejected_frames_gauge_name(interface_name: &str) -> String {
    format!("captures.{}.unassigned_frequency_frames", interface_name)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::wireless::dot11::supported_frequency::SupportedChannelWidth::{Mhz20, Mhz40Plus, Mhz80};

    fn frequencies(list: &[u32]) -> Vec<SupportedFrequency> {
        list.iter().map(|&frequency| SupportedFrequency { frequency, channel_widths: vec![Mhz20] }).collect()
    }

    fn assigned() -> AssignedFrequencies {
        let mut assignments = HashMap::new();
        assignments.insert("wlan2g".to_string(), frequencies(&[2412, 2437, 2462]));
        assignments.insert("wlan5g".to_string(), vec![
            SupportedFrequency { frequency: 5180, channel_widths: vec![Mhz20, Mhz40Plus, Mhz80] },
            SupportedFrequency { frequency: 5745, channel_widths: vec![Mhz20] }
        ]);
        assignments.insert("wlan6g".to_string(), frequencies(&[5955, 7115]));
        assignments.insert("wlanidle".to_string(), vec![]);
        assignments.insert("sona-0613471EC7C40324".to_string(), frequencies(&[5620, 5640]));

        let assigned = AssignedFrequencies::new();
        assigned.assign(&assignments);
        assigned
    }

    #[test]
    fn accepts_every_frame_before_frequencies_are_assigned() {
        let assigned = AssignedFrequencies::new();

        assert_eq!(assigned.reject("wlan5g", 2412), None);
        assert!(assigned.interface_names().is_empty());
    }

    #[test]
    fn accepts_assigned_frequencies() {
        let assigned = assigned();

        for frequency in [2412, 2437, 2462] {
            assert_eq!(assigned.reject("wlan2g", frequency), None);
        }
        assert_eq!(assigned.reject("wlan5g", 5180), None);
        assert_eq!(assigned.reject("wlan5g", 5745), None);
        assert_eq!(assigned.reject("wlan6g", 7115), None);
    }

    #[test]
    fn rejects_the_default_channel_on_an_interface_of_another_band() {
        let assigned = assigned();

        assert_eq!(assigned.reject("wlan5g", 2412), Some(1));
        assert_eq!(assigned.reject("wlan6g", 2412), Some(1));
    }

    #[test]
    fn rejects_unassigned_frequencies_of_the_same_band() {
        let assigned = assigned();

        assert_eq!(assigned.reject("wlan2g", 2417), Some(1));
        assert_eq!(assigned.reject("wlan5g", 5200), Some(1));
    }

    #[test]
    fn counts_rejected_frames_per_interface() {
        let assigned = assigned();

        assert_eq!(assigned.reject("wlan5g", 2412), Some(1));
        assert_eq!(assigned.reject("wlan5g", 5745), None);
        assert_eq!(assigned.reject("wlan5g", 2412), Some(2));
        assert_eq!(assigned.reject("wlan5g", 5500), Some(3));
        assert_eq!(assigned.reject("wlan2g", 5745), Some(1));
    }

    #[test]
    fn does_not_judge_sona_idle_and_unknown_interfaces() {
        let assigned = assigned();

        assert_eq!(assigned.reject("sona-0613471EC7C40324", 2412), None);
        assert_eq!(assigned.reject("wlanidle", 2412), None);
        assert_eq!(assigned.reject("wlan-engagement", 2412), None);

        let mut names = assigned.interface_names();
        names.sort();
        assert_eq!(names, vec!["wlan2g", "wlan5g", "wlan6g"]);
    }

    #[test]
    fn keeps_the_first_assignment() {
        let assigned = assigned();

        let mut other = HashMap::new();
        other.insert("wlan5g".to_string(), frequencies(&[2412]));
        assigned.assign(&other);

        assert_eq!(assigned.reject("wlan5g", 2412), Some(1));
        assert_eq!(assigned.reject("wlan5g", 5180), None);
    }

    #[test]
    fn names_the_gauge_after_the_capture() {
        assert_eq!(rejected_frames_gauge_name("wlp1s0u1u2"), "captures.wlp1s0u1u2.unassigned_frequency_frames");
    }

}
