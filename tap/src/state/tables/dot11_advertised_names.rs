use std::collections::HashMap;
use std::sync::LazyLock;
use std::time::{Duration, Instant};

use regex::Regex;

pub const MAX_NETWORKS_PER_BSSID: usize = 32;
pub const MAX_PROBE_RESPONSE_DESTINATIONS: usize = 8;
pub const MAX_REMEMBERED_NAMES: usize = 64;
pub const MAX_REMEMBERED_BSSIDS: usize = 10_000;
pub const ESTABLISHED_NAMES: usize = 4;

const NAME_TTL: Duration = Duration::from_secs(900);

static UNCOUNTED_CHARACTERS: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"[\p{C}\p{Zl}\p{Zp}]").unwrap());
static SEVERAL_SPACES: LazyLock<Regex> = LazyLock::new(|| Regex::new(" +").unwrap());

/*
 * The node stores a name without invisible characters and surplus spaces, and no name that is empty after that.
 * Names are counted the way the node will store them: names that differ only in what the node removes are one name,
 * and anyone could otherwise make a BSSID look like it has many names of which the node keeps none.
 */
pub fn countable_name(name: &str) -> Option<String> {
    let visible = UNCOUNTED_CHARACTERS.replace_all(name, "");
    let name = SEVERAL_SPACES.replace_all(&visible, " ").trim_matches(|c: char| c <= ' ').to_string();

    if name.is_empty() { None } else { Some(name) }
}

struct RememberedName {
    name: String,
    last_seen: Instant
}

/*
 * The network names every BSSID advertised lately. Unlike the tables of a report, this is kept from one report to the
 * next: a tap that hops channels records one name of a BSSID now and another one minutes later.
 */
pub struct AdvertisedNames {
    // Names of a BSSID in the order they were first seen.
    by_bssid: HashMap<String, Vec<RememberedName>>,
    max_bssids: usize,
    pub rejected: u64
}

impl Default for AdvertisedNames {
    fn default() -> Self {
        Self::with_capacity(MAX_REMEMBERED_BSSIDS)
    }
}

impl AdvertisedNames {

    pub fn with_capacity(max_bssids: usize) -> Self {
        Self { by_bssid: HashMap::new(), max_bssids, rejected: 0 }
    }

    // Anyone can send frames in the name of a BSSID, and names that are made up must not take the place of those in a
    // report.
    pub fn register(&mut self, bssid: &str, name: &str, now: Instant) -> bool {
        if !self.by_bssid.contains_key(bssid) {
            if self.by_bssid.len() >= self.max_bssids {
                self.rejected += 1;
                return false;
            }

            self.by_bssid.insert(bssid.to_string(), Vec::new());
        }

        let names = match self.by_bssid.get_mut(bssid) {
            Some(names) => names,
            None => return false
        };

        names.retain(|known| !is_expired(known, now));

        match names.iter().position(|known| known.name == name) {
            Some(position) => {
                // Frames of several captures do not arrive in the order they were captured in.
                if now > names[position].last_seen {
                    names[position].last_seen = now;
                }

                position < ESTABLISHED_NAMES
            },
            None => {
                if names.len() >= MAX_REMEMBERED_NAMES {
                    return false;
                }

                names.push(RememberedName { name: name.to_string(), last_seen: now });
                names.len() <= ESTABLISHED_NAMES
            }
        }
    }

    pub fn recent(&self, bssid: &str, now: Instant) -> Option<usize> {
        self.by_bssid.get(bssid).map(|names| names.iter().filter(|known| !is_expired(known, now)).count())
    }

    pub fn len(&self) -> usize {
        self.by_bssid.len()
    }

    /*
     * Nothing leaves before it expires. A full memory takes no new BSSID, which is counted and shown as a gauge, and
     * keeps the BSSIDs it knows: whoever fills it cannot make it forget them.
     */
    pub fn end_report(&mut self, now: Instant) {
        self.by_bssid.retain(|_, names| {
            names.retain(|known| !is_expired(known, now));
            !names.is_empty()
        });
    }

}

fn is_expired(name: &RememberedName, now: Instant) -> bool {
    now.saturating_duration_since(name.last_seen) > NAME_TTL
}

#[cfg(test)]
mod tests {
    use std::time::{Duration, Instant};

    use super::*;

    const AP: &str = "AA:BB:CC:00:00:01";

    fn mac(i: usize) -> String {
        format!("02:00:00:{:02X}:{:02X}:{:02X}", i / 65536, (i / 256) % 256, i % 256)
    }

    #[test]
    fn names_a_bssid_had_first_are_established() {
        let mut names = AdvertisedNames::default();
        let start = Instant::now();

        for i in 0..ESTABLISHED_NAMES {
            assert!(names.register(AP, &format!("name-{}", i), start + Duration::from_secs(i as u64)));
        }

        assert!(!names.register(AP, "fifth", start + Duration::from_secs(10)));
        assert!(!names.register(AP, "fifth", start + Duration::from_secs(11)));
        assert!(names.register(AP, "name-0", start + Duration::from_secs(12)));
        assert!(names.register(AP, "name-3", start + Duration::from_secs(12)));
        assert_eq!(names.recent(AP, start + Duration::from_secs(12)), Some(5));

        assert!(names.register("AA:BB:CC:00:00:02", "fifth", start + Duration::from_secs(12)));
    }

    #[test]
    fn names_expire_when_they_are_no_longer_seen() {
        let mut names = AdvertisedNames::default();
        let start = Instant::now();

        names.register(AP, "corp", start);
        names.register(AP, "guest", start);
        names.register(AP, "corp", start + Duration::from_secs(600));

        assert_eq!(names.recent(AP, start + NAME_TTL), Some(2));
        assert_eq!(names.recent(AP, start + NAME_TTL + Duration::from_secs(1)), Some(1));

        names.end_report(start + NAME_TTL + Duration::from_secs(1));
        assert_eq!(names.recent(AP, start + NAME_TTL + Duration::from_secs(1)), Some(1));

        let gone = start + Duration::from_secs(600) + NAME_TTL + Duration::from_secs(1);
        assert_eq!(names.recent(AP, gone), Some(0));
        names.end_report(gone);
        assert_eq!(names.recent(AP, gone), None);
        assert_eq!(names.len(), 0);
    }

    #[test]
    fn a_name_moves_up_when_an_older_one_expired() {
        let mut names = AdvertisedNames::default();
        let start = Instant::now();

        for i in 0..ESTABLISHED_NAMES {
            names.register(AP, &format!("name-{}", i), start);
        }
        assert!(!names.register(AP, "fifth", start + Duration::from_secs(600)));

        // Without end_report in between: what expired does not hold a place until the report is over.
        assert!(names.register(AP, "fifth", start + NAME_TTL + Duration::from_secs(1)));
        assert_eq!(names.recent(AP, start + NAME_TTL + Duration::from_secs(1)), Some(1));
    }

    #[test]
    fn an_older_frame_does_not_move_the_last_seen_time_back() {
        let mut names = AdvertisedNames::default();
        let start = Instant::now();

        names.register(AP, "corp", start + Duration::from_secs(100));
        names.register(AP, "corp", start);

        assert_eq!(names.recent(AP, start + Duration::from_secs(100) + NAME_TTL), Some(1));
    }

    #[test]
    fn remembers_a_limited_number_of_names_per_bssid() {
        let mut names = AdvertisedNames::default();
        let start = Instant::now();

        for i in 0..MAX_REMEMBERED_NAMES + 30 {
            names.register(AP, &format!("name-{}", i), start);
        }

        assert_eq!(names.recent(AP, start), Some(MAX_REMEMBERED_NAMES));
        assert!(!names.register(AP, "one-more", start));
        assert!(names.register(AP, "name-0", start));
        assert_eq!(names.rejected, 0);
    }

    #[test]
    fn a_full_memory_takes_no_new_bssid() {
        let mut names = AdvertisedNames::default();
        let start = Instant::now();

        for i in 0..MAX_REMEMBERED_BSSIDS {
            assert!(names.register(&mac(i), "name", start));
        }

        assert!(!names.register(AP, "corp", start));
        assert!(!names.register(AP, "guest", start));
        assert_eq!(names.recent(AP, start), None);
        assert_eq!(names.rejected, 2);
        assert_eq!(names.len(), MAX_REMEMBERED_BSSIDS);

        assert!(names.register(&mac(0), "second", start));
        assert_eq!(names.recent(&mac(0), start), Some(2));
    }

    #[test]
    fn a_full_memory_keeps_what_it_knows_until_it_expires() {
        let mut names = AdvertisedNames::with_capacity(100);
        let start = Instant::now();

        names.register(AP, "corp", start);
        for i in 0..99 {
            names.register(&mac(i), "one", start + Duration::from_secs(1));
            names.register(&mac(i), "two", start + Duration::from_secs(1));
        }
        for i in 100..400 {
            names.register(&mac(i), "one", start + Duration::from_secs(2));
        }

        names.end_report(start + Duration::from_secs(10));
        assert_eq!(names.len(), 100);
        assert_eq!(names.rejected, 300);
        assert_eq!(names.recent(AP, start + Duration::from_secs(10)), Some(1));

        names.register(AP, "corp", start + NAME_TTL);
        names.end_report(start + NAME_TTL + Duration::from_secs(5));
        assert_eq!(names.len(), 1);
        assert!(names.register(&mac(500), "one", start + NAME_TTL + Duration::from_secs(6)));
    }

    #[test]
    fn counts_names_the_way_the_node_stores_them() {
        assert_eq!(countable_name("corp"), Some("corp".to_string()));
        assert_eq!(countable_name(" corp\u{0}\u{0} "), Some("corp".to_string()));
        assert_eq!(countable_name("corp\u{200B}  guest\t"), Some("corp guest".to_string()));
        assert_eq!(countable_name("\u{200B}\u{200C}\u{FEFF}\u{2028}\u{2029}"), None);
        assert_eq!(countable_name("  "), None);
        assert_eq!(countable_name("caf\u{E9} \u{1F525}"), Some("caf\u{E9} \u{1F525}".to_string()));
    }
}
