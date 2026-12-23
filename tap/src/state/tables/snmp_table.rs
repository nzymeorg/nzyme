use std::collections::HashMap;
use std::net::IpAddr;
use std::sync::{Arc, Mutex};
use chrono::{DateTime, Utc};
use log::{error, warn};
use crate::helpers::encoding::printable;
use crate::helpers::timer::{record_timer, Timer};
use crate::link::report_queue::ReportQueue;
use crate::link::reports::snmp_report;
use crate::metrics::Metrics;
use crate::protocols::parsers::snmp_parser::{SnmpMessage, SnmpOperation, SnmpSecurityLevel, SnmpVersion};
use crate::wired::packets::Datagram;

pub const SNMP_PORT: u16 = 161;
pub const SNMP_NOTIFICATION_PORT: u16 = 162;

const MAX_PAIRS: usize = 20_000;
/*
 * Anybody can send requests from forged addresses and fill the table with pairs nobody answers. This share is kept
 * for pairs that start with a message of the agent, so that pairs that are answered still get in.
 */
const PAIRS_KEPT_FOR_AGENT_MESSAGES: usize = 5_000;
// A manager that sweeps a network does not push out the pairs of the others.
const MAX_PAIRS_PER_MANAGER: usize = 5_000;

/*
 * Communities that devices ship with or that documentation uses. Naming one of these tells nobody a secret. Every
 * other community is a password somebody chose and is only reported as "custom".
 */
const DEFAULT_COMMUNITIES: &[&str] = &[
    "public", "private", "community", "snmp", "snmpd", "admin", "default", "monitor", "manager", "cisco", "secret",
    "security", "read", "write", "readonly", "readwrite", "read-only", "read-write", "ro", "rw", "system", "test",
    "guest", "netman", "ilmi", "tivoli", "openview", "internal", "password", "access", "all private", "snmptrap",
    "snmp_trap", "trap", "cable-docsis", "mngt", "hp_admin", "0"
];

#[derive(Debug, Clone, Eq, PartialEq, Hash)]
pub enum SnmpCommunity {
    Default(String),
    Custom
}

#[derive(Debug, Clone, Eq, PartialEq, Hash)]
pub struct SnmpPairKey {
    pub manager_address: IpAddr,
    pub agent_address: IpAddr,
    pub version: SnmpVersion,
    pub community: Option<SnmpCommunity>,
    pub user_name: Option<String>,
    pub security_level: Option<SnmpSecurityLevel>,
    // Minutes since 1970. Counted per minute of the messages, so that all taps count a minute alike.
    pub minute: i64
}

#[derive(Debug)]
pub struct SnmpPairAggregate {
    pub manager_mac: Option<String>,
    pub agent_mac: Option<String>,
    pub engine_id: Option<String>,
    pub system_name: Option<String>,
    pub system_description: Option<String>,
    pub read_requests: u64,
    pub write_requests: u64,
    pub responses: u64,
    pub error_responses: u64,
    pub notifications: u64,
    pub messages: u64,
    pub bytes: u64,
    pub first_seen: DateTime<Utc>,
    pub last_seen: DateTime<Utc>
}

#[derive(Default)]
pub struct SnmpPairs {
    pub pairs: HashMap<SnmpPairKey, SnmpPairAggregate>,
    per_manager: HashMap<IpAddr, usize>
}

pub struct SnmpTable {
    reports: Arc<ReportQueue>,
    metrics: Arc<Mutex<Metrics>>,
    pairs: Mutex<SnmpPairs>,
    dropped: Mutex<u64>
}

impl SnmpTable {

    pub fn new(reports: Arc<ReportQueue>, metrics: Arc<Mutex<Metrics>>) -> Self {
        SnmpTable {
            reports,
            metrics,
            pairs: Mutex::new(SnmpPairs::default()),
            dropped: Mutex::new(0)
        }
    }

    pub fn register(&self, datagram: &Datagram, message: SnmpMessage) {
        let stored = match self.pairs.lock() {
            Ok(mut pairs) => merge(&mut pairs, datagram, message),
            Err(e) => {
                error!("Could not acquire SNMP pairs mutex: {}", e);
                return;
            }
        };

        if !stored {
            match self.dropped.lock() {
                Ok(mut d) => *d += 1,
                Err(e) => error!("Could not acquire SNMP drop counter mutex: {}", e)
            }
        }
    }

    pub fn process_report(&self) {
        let mut timer = Timer::new();

        // Taken out, so that packet processing does not wait while the report is written.
        let taken = match self.pairs.lock() {
            Ok(mut pairs) => std::mem::take(&mut *pairs),
            Err(e) => {
                error!("Could not acquire SNMP pairs mutex: {}", e);
                return;
            }
        };

        let report = if taken.pairs.is_empty() {
            None
        } else {
            match serde_json::to_string(&snmp_report::generate(taken.pairs)) {
                Ok(report) => Some(report),
                Err(e) => {
                    error!("Could not serialize SNMP report: {}", e);
                    None
                }
            }
        };

        timer.stop();
        record_timer(
            timer.elapsed_microseconds(),
            "tables.snmp.timer.report_generation",
            &self.metrics
        );

        if let Some(report) = report {
            self.reports.submit("snmp/pairs", report);
        }

        match self.dropped.lock() {
            Ok(mut dropped) => {
                if *dropped > 0 {
                    warn!("SNMP table was full. Dropped <{}> messages since the last report.", *dropped);
                    *dropped = 0;
                }
            },
            Err(e) => error!("Could not acquire SNMP drop counter mutex: {}", e)
        }
    }

    pub fn calculate_metrics(&self) {
        let size = match self.pairs.lock() {
            Ok(pairs) => pairs.pairs.len() as i128,
            Err(e) => {
                error!("Could not acquire SNMP pairs mutex: {}", e);
                -1
            }
        };

        let dropped = match self.dropped.lock() {
            Ok(dropped) => *dropped as i128,
            Err(e) => {
                error!("Could not acquire SNMP drop counter mutex: {}", e);
                -1
            }
        };

        match self.metrics.lock() {
            Ok(mut metrics) => {
                metrics.set_gauge("tables.snmp.pairs.size", size);
                metrics.set_gauge("tables.snmp.pairs.dropped", dropped);
            },
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }
    }

}

/*
 * The manager asks and the agent answers, and notifications travel from the agent to the manager. An answer from
 * the notification port is the manager confirming an inform. An encrypted message only shows its ports and whether
 * it expects an answer.
 */
pub fn sent_by_manager(datagram: &Datagram, message: &SnmpMessage) -> bool {
    match message.operation {
        Some(SnmpOperation::Read) | Some(SnmpOperation::Write) => true,
        Some(SnmpOperation::Notification) => false,
        Some(SnmpOperation::Response) | Some(SnmpOperation::Report) => {
            datagram.source_port == SNMP_NOTIFICATION_PORT
        },
        None => {
            if datagram.destination_port == SNMP_PORT || datagram.source_port == SNMP_NOTIFICATION_PORT {
                true
            } else if datagram.source_port == SNMP_PORT || datagram.destination_port == SNMP_NOTIFICATION_PORT {
                false
            } else {
                message.reportable
            }
        }
    }
}

/*
 * A manager of version 3 asks an agent for its engine ID without a user name before its first request. Scanners
 * send the same question to learn what a device is. These messages and their answers are a pair of their own.
 */
pub fn engine_id_probe(message: &SnmpMessage) -> bool {
    message.version == SnmpVersion::V3 && message.user_name.is_none()
}

/*
 * Engine ID probes and reports of version 3 are readable in every session, also when all requests and answers
 * are encrypted, and carry none of their data.
 */
pub fn readable_data(message: &SnmpMessage) -> bool {
    match message.version {
        SnmpVersion::V3 => message.security_level != Some(SnmpSecurityLevel::AuthPriv)
            && !engine_id_probe(message)
            && message.operation != Some(SnmpOperation::Report),
        _ => true
    }
}

pub fn classify_community(community: &[u8]) -> SnmpCommunity {
    let community = printable(community).to_lowercase();

    match DEFAULT_COMMUNITIES.iter().find(|default| **default == community) {
        Some(default) => SnmpCommunity::Default(default.to_string()),
        None => SnmpCommunity::Custom
    }
}

// False when the table is full and the message was not counted.
fn merge(table: &mut SnmpPairs, datagram: &Datagram, message: SnmpMessage) -> bool {
    let probe = engine_id_probe(&message);

    let from_manager = sent_by_manager(datagram, &message);

    let (manager_address, manager_mac, agent_address, agent_mac) = if from_manager {
        (datagram.source_address, &datagram.source_mac, datagram.destination_address, &datagram.destination_mac)
    } else {
        (datagram.destination_address, &datagram.destination_mac, datagram.source_address, &datagram.source_mac)
    };

    let mut key = SnmpPairKey {
        manager_address,
        agent_address,
        version: message.version,
        community: message.community.as_deref().map(classify_community),
        user_name: message.user_name,
        // A probe is no use of the agent without authentication, so it carries no level a filter could match.
        security_level: if probe { None } else { message.security_level },
        minute: datagram.timestamp.timestamp().div_euclid(60)
    };

    let SnmpPairs { pairs, per_manager } = table;

    /*
     * A request that is refused is answered with a report, often at a lower security level than the request had.
     * It counts for the pair of the request and makes no pair of its own.
     */
    if !probe && message.operation == Some(SnmpOperation::Report) && !pairs.contains_key(&key) {
        let levels = [SnmpSecurityLevel::AuthPriv, SnmpSecurityLevel::AuthNoPriv, SnmpSecurityLevel::NoAuthNoPriv];
        let of_request = [key.minute, key.minute - 1].iter()
            .flat_map(|minute| levels.iter().map(|level| {
                SnmpPairKey { security_level: Some(*level), minute: *minute, ..key.clone() }
            }))
            .find(|candidate| pairs.contains_key(candidate));

        match of_request {
            Some(of_request) => key = of_request,
            None => return true
        }
    }

    if !pairs.contains_key(&key) {
        let limit = if from_manager { MAX_PAIRS - PAIRS_KEPT_FOR_AGENT_MESSAGES } else { MAX_PAIRS };
        let of_manager = per_manager.get(&manager_address).copied().unwrap_or(0);
        if pairs.len() >= limit || of_manager >= MAX_PAIRS_PER_MANAGER {
            return false;
        }

        per_manager.insert(manager_address, of_manager + 1);
    }

    let pair = pairs.entry(key).or_insert_with(|| SnmpPairAggregate {
        manager_mac: None,
        agent_mac: None,
        engine_id: None,
        system_name: None,
        system_description: None,
        read_requests: 0,
        write_requests: 0,
        responses: 0,
        error_responses: 0,
        notifications: 0,
        messages: 0,
        bytes: 0,
        first_seen: datagram.timestamp,
        last_seen: datagram.timestamp
    });

    match message.operation {
        Some(SnmpOperation::Read) => pair.read_requests += 1,
        Some(SnmpOperation::Write) => pair.write_requests += 1,
        Some(SnmpOperation::Response) => {
            pair.responses += 1;
            if message.error {
                pair.error_responses += 1;
            }
        },
        Some(SnmpOperation::Notification) => pair.notifications += 1,
        Some(SnmpOperation::Report) | None => {}
    }

    pair.messages += 1;
    pair.bytes += datagram.size as u64;
    pair.first_seen = pair.first_seen.min(datagram.timestamp);
    pair.last_seen = pair.last_seen.max(datagram.timestamp);

    if pair.manager_mac.is_none() {
        pair.manager_mac = manager_mac.clone();
    }
    if pair.agent_mac.is_none() {
        pair.agent_mac = agent_mac.clone();
    }

    // An answer of the agent tells more about it than what a manager sent.
    if message.engine_id.is_some() && (!from_manager || pair.engine_id.is_none()) {
        pair.engine_id = message.engine_id;
    }
    if message.system_name.is_some() {
        pair.system_name = message.system_name;
    }
    if message.system_description.is_some() {
        pair.system_description = message.system_description;
    }

    true
}

#[cfg(test)]
mod tests {
    use std::collections::HashSet;
    use crate::protocols::parsers::l4_key::L4Key;
    use crate::protocols::parsers::snmp_parser::{self, tests as messages};
    use super::*;

    fn datagram(from: (&str, u16), to: (&str, u16), payload: &[u8]) -> Datagram {
        let (source_address, destination_address) = (from.0.parse().unwrap(), to.0.parse().unwrap());

        Datagram {
            session_key: L4Key::new(source_address, from.1, destination_address, to.1),
            source_mac: Some(format!("AA:00:00:00:00:{:02X}", from.1 % 256)),
            destination_mac: Some(format!("AA:00:00:00:00:{:02X}", to.1 % 256)),
            source_address,
            destination_address,
            source_port: from.1,
            destination_port: to.1,
            payload: payload.to_vec(),
            size: payload.len() as u32 + 28,
            timestamp: DateTime::from_timestamp(1_800_000_010, 0).unwrap(),
            tags: Mutex::new(HashSet::new())
        }
    }

    fn register(table: &mut SnmpPairs, from: (&str, u16), to: (&str, u16), payload: &[u8]) -> bool {
        let datagram = datagram(from, to, payload);
        merge(table, &datagram, snmp_parser::parse(payload).unwrap())
    }

    #[test]
    fn requests_and_answers_are_one_pair() {
        let mut table = SnmpPairs::default();
        let manager = ("10.0.0.5", 40000);
        let agent = ("10.0.0.20", SNMP_PORT);

        assert!(register(&mut table, manager, agent, &messages::get_request(1, b"Public")));
        assert!(register(&mut table, agent, manager, &messages::response(1, b"Public", 0)));
        assert!(register(&mut table, manager, agent, &messages::set_request(1, b"Public")));
        assert!(register(&mut table, agent, manager, &messages::response(1, b"Public", 17)));

        assert_eq!(table.pairs.len(), 1);
        let (key, pair) = table.pairs.iter().next().unwrap();
        assert_eq!(key.manager_address.to_string(), "10.0.0.5");
        assert_eq!(key.agent_address.to_string(), "10.0.0.20");
        assert_eq!(key.community, Some(SnmpCommunity::Default("public".to_string())));
        assert_eq!((pair.read_requests, pair.write_requests, pair.responses, pair.error_responses), (1, 1, 2, 1));
        assert_eq!(pair.messages, 4);
        assert_eq!(pair.manager_mac, Some("AA:00:00:00:00:40".to_string()));
        assert_eq!(pair.agent_mac, Some("AA:00:00:00:00:A1".to_string()));
        assert_eq!(pair.system_name, Some("core-sw-01".to_string()));
    }

    #[test]
    fn a_chosen_community_is_not_kept() {
        let mut table = SnmpPairs::default();
        register(&mut table, ("10.0.0.5", 40000), ("10.0.0.20", SNMP_PORT), &messages::get_request(1, b"kJ8#secret"));
        register(&mut table, ("10.0.0.5", 40000), ("10.0.0.20", SNMP_PORT), &messages::get_request(1, b"other-one"));

        assert_eq!(table.pairs.len(), 1);
        assert_eq!(table.pairs.keys().next().unwrap().community, Some(SnmpCommunity::Custom));
    }

    #[test]
    fn notifications_come_from_the_agent() {
        let mut table = SnmpPairs::default();
        let inform = messages::v3_plain(0x05, b"notify", 0xa6);
        let confirmation = messages::v3_plain(0x01, b"notify", 0xa2);

        register(&mut table, ("10.0.0.20", 50000), ("10.0.0.5", SNMP_NOTIFICATION_PORT), &inform);
        register(&mut table, ("10.0.0.5", SNMP_NOTIFICATION_PORT), ("10.0.0.20", 50000), &confirmation);

        assert_eq!(table.pairs.len(), 1);
        let (key, pair) = table.pairs.iter().next().unwrap();
        assert_eq!(key.manager_address.to_string(), "10.0.0.5");
        assert_eq!(key.user_name, Some("notify".to_string()));
        assert_eq!((pair.notifications, pair.responses), (1, 1));
    }

    #[test]
    fn engine_id_probes_are_a_pair_of_their_own() {
        let mut table = SnmpPairs::default();
        let manager = ("10.0.0.5", 40000);
        let agent = ("10.0.0.20", SNMP_PORT);

        register(&mut table, manager, agent, &messages::v3_plain(0x04, b"", 0xa0));
        register(&mut table, agent, manager, &messages::v3_plain(0x00, b"", 0xa8));
        register(&mut table, manager, agent, &messages::v3_plain(0x05, b"monitor", 0xa0));

        assert_eq!(table.pairs.len(), 2);
        let (key, pair) = table.pairs.iter().find(|(key, _)| key.user_name.is_none()).unwrap();
        assert_eq!(key.manager_address.to_string(), "10.0.0.5");
        assert_eq!(key.security_level, None);
        assert_eq!((pair.read_requests, pair.responses, pair.messages), (1, 0, 2));
        assert_eq!(pair.engine_id, Some("80001f888001020304".to_string()));
    }

    #[test]
    fn a_report_counts_for_the_pair_of_the_request() {
        let mut table = SnmpPairs::default();
        let manager = ("10.0.0.5", 40000);
        let agent = ("10.0.0.20", SNMP_PORT);

        // Alone, it says nothing.
        register(&mut table, agent, manager, &messages::v3_plain(0x00, b"mallory", 0xa8));
        assert!(table.pairs.is_empty());

        register(&mut table, manager, agent, &messages::v3_plain(0x05, b"mallory", 0xa0));
        register(&mut table, agent, manager, &messages::v3_plain(0x00, b"mallory", 0xa8));

        assert_eq!(table.pairs.len(), 1);
        let (key, pair) = table.pairs.iter().next().unwrap();
        assert_eq!(key.security_level, Some(SnmpSecurityLevel::AuthNoPriv));
        assert_eq!((pair.read_requests, pair.responses, pair.messages), (1, 0, 2));
    }

    #[test]
    fn encrypted_messages_are_told_apart_by_port() {
        let encrypted = messages::v3_message(0x03, b"admin", &messages::tlv(0x04, &[0xaa; 40]));
        let message = || snmp_parser::parse(&encrypted).unwrap();

        assert!(sent_by_manager(&datagram(("10.0.0.5", 40000), ("10.0.0.20", SNMP_PORT), &encrypted), &message()));
        assert!(!sent_by_manager(&datagram(("10.0.0.20", SNMP_PORT), ("10.0.0.5", 40000), &encrypted), &message()));
        assert!(!sent_by_manager(&datagram(("10.0.0.20", 40000), ("10.0.0.5", SNMP_NOTIFICATION_PORT), &encrypted), &message()));
        // Not reportable on other ports: an answer.
        assert!(!sent_by_manager(&datagram(("10.0.0.20", 1161), ("10.0.0.5", 40000), &encrypted), &message()));
    }

    #[test]
    fn discovery_and_reports_do_not_make_a_session_unencrypted() {
        let readable = |payload: Vec<u8>| readable_data(&snmp_parser::parse(&payload).unwrap());

        assert!(readable(messages::get_request(1, b"public")));
        assert!(readable(messages::v3_plain(0x05, b"monitor", 0xa0)));
        assert!(readable(messages::v3_plain(0x04, b"legacy", 0xa0)));
        assert!(!readable(messages::v3_plain(0x04, b"", 0xa0)));
        assert!(!readable(messages::v3_plain(0x00, b"", 0xa8)));
        assert!(!readable(messages::v3_plain(0x01, b"monitor", 0xa8)));
        assert!(!readable(messages::v3_message(0x07, b"monitor", &messages::tlv(0x04, &[0xaa; 40]))));
    }

    #[test]
    fn one_manager_cannot_fill_the_table() {
        let mut table = SnmpPairs::default();
        let request = messages::get_request(1, b"public");

        for i in 0..MAX_PAIRS_PER_MANAGER + 10 {
            let agent = format!("10.{}.{}.{}", 1 + i / 65536, (i / 256) % 256, i % 256);
            let stored = register(&mut table, ("10.0.0.5", 40000), (agent.as_str(), SNMP_PORT), &request);
            assert_eq!(stored, i < MAX_PAIRS_PER_MANAGER);
        }

        assert!(register(&mut table, ("10.0.0.6", 40000), ("10.1.0.1", SNMP_PORT), &request));
        // A pair that is in the table is still counted.
        assert!(register(&mut table, ("10.0.0.5", 40000), ("10.1.0.0", SNMP_PORT), &request));
    }
    #[test]
    fn a_pair_is_counted_per_minute_of_its_messages() {
        let mut table = SnmpPairs::default();
        let request = messages::get_request(1, b"public");

        for second in [50, 59, 60, 61, 125] {
            let mut datagram = datagram(("10.0.0.5", 40000), ("10.0.0.9", 161), &request);
            datagram.timestamp = DateTime::from_timestamp(1_800_000_000 + second, 0).unwrap();
            assert!(merge(&mut table, &datagram, snmp_parser::parse(&request).unwrap()));
        }

        let mut counts: Vec<(i64, u64)> = table.pairs.iter().map(|(key, pair)| (key.minute, pair.messages)).collect();
        counts.sort();
        assert_eq!(counts, vec![(30_000_000, 2), (30_000_001, 2), (30_000_002, 1)]);

        for (key, pair) in &table.pairs {
            assert_eq!(pair.first_seen.timestamp().div_euclid(60), key.minute);
            assert_eq!(pair.last_seen.timestamp().div_euclid(60), key.minute);
        }
    }

    #[test]
    fn forged_requests_leave_room_for_pairs_that_are_answered() {
        let mut table = SnmpPairs::default();
        let request = messages::get_request(1, b"public");
        let answer = messages::response(1, b"public", 0);

        let mut dropped = 0;
        for i in 0..MAX_PAIRS + 5_000 {
            let manager = format!("172.{}.{}.{}", 16 + i / 65536, (i / 256) % 256, i % 256);
            if !register(&mut table, (manager.as_str(), 40000), ("10.0.0.20", SNMP_PORT), &request) {
                dropped += 1;
            }
        }

        assert_eq!(table.pairs.len(), MAX_PAIRS - PAIRS_KEPT_FOR_AGENT_MESSAGES);
        assert_eq!(dropped, 5_000 + PAIRS_KEPT_FOR_AGENT_MESSAGES);
        // Managers whose requests were not counted take no memory.
        assert_eq!(table.per_manager.len(), table.pairs.len());

        assert!(!register(&mut table, ("10.0.0.5", 40000), ("10.0.0.20", SNMP_PORT), &request));
        assert!(register(&mut table, ("10.0.0.20", SNMP_PORT), ("10.0.0.5", 40000), &answer));
        assert!(register(&mut table, ("10.0.0.5", 40000), ("10.0.0.20", SNMP_PORT), &request));

        let pair = table.pairs.iter().find(|(key, _)| key.manager_address.to_string() == "10.0.0.5").unwrap().1;
        assert_eq!((pair.read_requests, pair.responses), (1, 1));
    }
}

