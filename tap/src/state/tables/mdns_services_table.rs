use std::collections::HashMap;
use std::net::IpAddr;
use std::sync::{Arc, Mutex};
use chrono::{DateTime, Utc};
use log::{error, warn};
use crate::helpers::network::is_mac_address_multicast;
use crate::helpers::timer::{record_timer, Timer};
use crate::link::report_queue::ReportQueue;
use crate::link::reports::mdns_services_report;
use crate::metrics::Metrics;
use crate::wired::packets::MdnsServiceRecord;

const MAX_SERVICES: usize = 10_000;
const MAX_SERVICES_PER_SENDER: usize = 200;
// The node refuses a report of more than 50 MB, and text can double in size when it is written as JSON.
const MAX_TEXT_BYTES: usize = 8 * 1024 * 1024;

#[derive(Debug, Clone, Eq, PartialEq, Hash)]
pub struct MdnsServiceKey {
    pub responder_mac: String,
    pub responder_address: IpAddr,
    pub service_type: String,
    pub instance: Option<String>
}

#[derive(Debug)]
pub struct MdnsServiceAggregate {
    pub host: Option<String>,
    pub port: Option<u16>,
    pub txt: Option<Vec<String>>,
    pub count: u64,
    pub first_seen: DateTime<Utc>,
    pub last_seen: DateTime<Utc>
}

#[derive(Default)]
pub struct MdnsServices {
    pub services: HashMap<MdnsServiceKey, MdnsServiceAggregate>,
    per_sender: HashMap<String, usize>,
    text_bytes: usize
}

pub struct MdnsServicesTable {
    reports: Arc<ReportQueue>,
    metrics: Arc<Mutex<Metrics>>,
    services: Mutex<MdnsServices>,
    dropped: Mutex<u64>
}

impl MdnsServicesTable {

    pub fn new(reports: Arc<ReportQueue>, metrics: Arc<Mutex<Metrics>>) -> Self {
        MdnsServicesTable {
            reports,
            metrics,
            services: Mutex::new(MdnsServices::default()),
            dropped: Mutex::new(0)
        }
    }

    pub fn register(&self,
                    responder_mac: &String,
                    responder_address: IpAddr,
                    records: Vec<MdnsServiceRecord>,
                    timestamp: DateTime<Utc>) {
        let dropped = match self.services.lock() {
            Ok(mut services) => merge(&mut services, responder_mac, responder_address, records, timestamp),
            Err(e) => {
                error!("Could not acquire mDNS services mutex: {}", e);
                return;
            }
        };

        if dropped > 0 {
            match self.dropped.lock() {
                Ok(mut d) => *d += dropped,
                Err(e) => error!("Could not acquire mDNS services drop counter mutex: {}", e)
            }
        }
    }

    pub fn process_report(&self) {
        let mut timer = Timer::new();

        // Taken out, so that packet processing does not wait while the report is written.
        let taken = match self.services.lock() {
            Ok(mut services) => std::mem::take(&mut *services),
            Err(e) => {
                error!("Could not acquire mDNS services mutex: {}", e);
                return;
            }
        };

        let report = if taken.services.is_empty() {
            None
        } else {
            match serde_json::to_string(&mdns_services_report::generate(taken.services)) {
                Ok(report) => Some(report),
                Err(e) => {
                    error!("Could not serialize mDNS services report: {}", e);
                    None
                }
            }
        };

        timer.stop();
        record_timer(
            timer.elapsed_microseconds(),
            "tables.mdns.timer.report_generation",
            &self.metrics
        );

        if let Some(report) = report {
            self.reports.submit("mdns/services", report);
        }

        match self.dropped.lock() {
            Ok(mut dropped) => {
                if *dropped > 0 {
                    warn!("mDNS services table was full. Dropped <{}> announcements since the last report.", *dropped);
                    *dropped = 0;
                }
            },
            Err(e) => error!("Could not acquire mDNS services drop counter mutex: {}", e)
        }
    }

    pub fn calculate_metrics(&self) {
        let size = match self.services.lock() {
            Ok(services) => services.services.len() as i128,
            Err(e) => {
                error!("Could not acquire mDNS services mutex: {}", e);
                -1
            }
        };

        let dropped = match self.dropped.lock() {
            Ok(dropped) => *dropped as i128,
            Err(e) => {
                error!("Could not acquire mDNS services drop counter mutex: {}", e);
                -1
            }
        };

        match self.metrics.lock() {
            Ok(mut metrics) => {
                metrics.set_gauge("tables.mdns.services.size", size);
                metrics.set_gauge("tables.mdns.services.dropped", dropped);
            },
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }
    }

}

fn txt_bytes(txt: &[String]) -> usize {
    txt.iter().map(|s| s.len()).sum()
}

fn merge(table: &mut MdnsServices,
         responder_mac: &String,
         responder_address: IpAddr,
         records: Vec<MdnsServiceRecord>,
         timestamp: DateTime<Utc>) -> u64 {
    if is_mac_address_multicast(responder_mac) {
        return 0;
    }

    let MdnsServices { services, per_sender, text_bytes } = table;

    let mut dropped = 0;
    for record in records {
        let key = MdnsServiceKey {
            responder_mac: responder_mac.clone(),
            responder_address,
            service_type: record.service_type,
            instance: record.instance
        };

        if !services.contains_key(&key) {
            let key_bytes = key.service_type.len() + key.instance.as_ref().map_or(0, |i| i.len());
            let of_sender = per_sender.get(responder_mac).copied().unwrap_or(0);

            if services.len() >= MAX_SERVICES || of_sender >= MAX_SERVICES_PER_SENDER
                || *text_bytes + key_bytes > MAX_TEXT_BYTES {
                dropped += 1;
                continue;
            }

            *per_sender.entry(responder_mac.clone()).or_insert(0) += 1;
            *text_bytes += key_bytes;
        }

        let agg = services.entry(key).or_insert_with(|| MdnsServiceAggregate {
            host: None,
            port: None,
            txt: None,
            count: 0,
            first_seen: timestamp,
            last_seen: timestamp
        });

        // A packet with the PTR record alone says nothing about host, port and TXT.
        if let Some(host) = record.host {
            let without = *text_bytes - agg.host.as_ref().map_or(0, |h| h.len());
            if without + host.len() <= MAX_TEXT_BYTES {
                *text_bytes = without + host.len();
                agg.host = Some(host);
            }
        }
        if record.port.is_some() {
            agg.port = record.port;
        }
        if let Some(txt) = record.txt {
            let held = agg.txt.as_ref().map_or(0, |t| txt_bytes(t));
            let without = *text_bytes - held;
            let new = txt_bytes(&txt);

            // An empty TXT record does not take back the strings of an earlier one.
            if !(txt.is_empty() && held > 0) && without + new <= MAX_TEXT_BYTES {
                *text_bytes = without + new;
                agg.txt = Some(txt);
            }
        }

        agg.count += 1;
        agg.first_seen = agg.first_seen.min(timestamp);
        agg.last_seen = agg.last_seen.max(timestamp);
    }

    dropped
}

#[cfg(test)]
mod tests {
    use super::*;

    fn record(service_type: &str, instance: Option<&str>, txt: Option<Vec<&str>>, port: Option<u16>) -> MdnsServiceRecord {
        MdnsServiceRecord {
            service_type: service_type.to_string(),
            instance: instance.map(|i| i.to_string()),
            host: port.map(|_| "glkvm.local".to_string()),
            port,
            txt: txt.map(|t| t.into_iter().map(|s| s.to_string()).collect())
        }
    }

    const KVM: &str = "94:83:C4:CE:D3:B0";

    fn register(services: &mut MdnsServices,
                mac: &str,
                address: &str,
                record: MdnsServiceRecord,
                timestamp: DateTime<Utc>) -> u64 {
        merge(services, &mac.to_string(), address.parse().unwrap(), vec![record], timestamp)
    }

    #[test]
    fn later_packets_add_details_and_do_not_remove_them() {
        let mut services = MdnsServices::default();
        let t0 = Utc::now();
        let t1 = t0 + chrono::Duration::seconds(5);

        register(&mut services, KVM, "192.168.0.131", record("_glinet._tcp", Some("GL-RM10-3b0"), None, None), t1);
        register(&mut services, KVM, "192.168.0.131",
                 record("_glinet._tcp", Some("GL-RM10-3b0"), Some(vec!["model=GL-RM10"]), Some(443)), t0);
        register(&mut services, KVM, "192.168.0.131", record("_glinet._tcp", Some("GL-RM10-3b0"), None, None), t1);

        assert_eq!(services.services.len(), 1);
        let agg = services.services.values().next().unwrap();
        assert_eq!(agg.count, 3);
        assert_eq!(agg.port, Some(443));
        assert_eq!(agg.host, Some("glkvm.local".to_string()));
        assert_eq!(agg.txt, Some(vec!["model=GL-RM10".to_string()]));
        assert_eq!(agg.first_seen, t0);
        assert_eq!(agg.last_seen, t1);
    }

    #[test]
    fn keyed_by_sender_and_instance() {
        let mut services = MdnsServices::default();
        let now = Utc::now();

        register(&mut services, KVM, "192.168.0.131", record("_glinet._tcp", None, None, None), now);
        register(&mut services, KVM, "192.168.0.131", record("_glinet._tcp", Some("GL-RM10-3b0"), None, None), now);
        register(&mut services, KVM, "fe80::9683:c4ff:fece:d3b0", record("_glinet._tcp", Some("GL-RM10-3b0"), None, None), now);
        register(&mut services, "D8:B3:70:5B:5C:6E", "192.168.0.131", record("_glinet._tcp", Some("GL-RM10-3b0"), None, None), now);
        register(&mut services, "01:00:5E:00:00:FB", "192.168.0.131", record("_glinet._tcp", Some("GL-RM10-3b0"), None, None), now);

        assert_eq!(services.services.len(), 4);
    }

    #[test]
    fn full_table_keeps_counting_known_services() {
        let mut services = MdnsServices::default();
        let now = Utc::now();

        let senders = MAX_SERVICES/MAX_SERVICES_PER_SENDER;
        let mut dropped = 0;
        for sender in 0..(senders + 1) {
            let mac = format!("02:00:00:00:{:02X}:{:02X}", sender/256, sender%256);
            for i in 0..MAX_SERVICES_PER_SENDER {
                dropped += register(&mut services, &mac, "192.168.0.131", record(&format!("_s{}._tcp", i), None, None, None), now);
            }
        }
        dropped += register(&mut services, "02:00:00:00:00:00", "192.168.0.131", record("_s0._tcp", None, None, None), now);

        assert_eq!(services.services.len(), MAX_SERVICES);
        assert_eq!(dropped, MAX_SERVICES_PER_SENDER as u64);
        assert_eq!(services.services.iter()
                       .find(|(k, _)| k.responder_mac == "02:00:00:00:00:00" && k.service_type == "_s0._tcp").unwrap().1.count, 2);
    }

    #[test]
    fn one_sender_cannot_fill_the_table() {
        let mut services = MdnsServices::default();
        let now = Utc::now();

        let mut dropped = 0;
        for i in 0..(MAX_SERVICES_PER_SENDER + 50) {
            dropped += register(&mut services, "D8:B3:70:5B:5C:6E", "192.168.0.20", record(&format!("_s{}._tcp", i), None, None, None), now);
        }

        assert_eq!(services.services.len(), MAX_SERVICES_PER_SENDER);
        assert_eq!(dropped, 50);
        assert_eq!(register(&mut services, KVM, "192.168.0.131", record("_glinet._tcp", Some("GL-RM10-3b0"), None, None), now), 0);
    }

    #[test]
    fn empty_txt_record_does_not_replace_strings() {
        let mut services = MdnsServices::default();
        let now = Utc::now();

        register(&mut services, KVM, "192.168.0.131", record("_glinet._tcp", Some("GL-RM10-3b0"), Some(vec!["mn=rm10"]), Some(443)), now);
        register(&mut services, KVM, "192.168.0.131", record("_glinet._tcp", Some("GL-RM10-3b0"), Some(vec![]), Some(443)), now);
        assert_eq!(services.services.values().next().unwrap().txt, Some(vec!["mn=rm10".to_string()]));

        register(&mut services, KVM, "192.168.0.131", record("_glinet._tcp", Some("GL-RM10-3b0"), Some(vec!["mn=rm1"]), Some(443)), now);
        assert_eq!(services.services.values().next().unwrap().txt, Some(vec!["mn=rm1".to_string()]));
        assert_eq!(services.text_bytes, "_glinet._tcp".len() + "GL-RM10-3b0".len() + "glkvm.local".len() + "mn=rm1".len());
    }

    #[test]
    fn text_of_the_table_is_limited() {
        let mut services = MdnsServices::default();
        let now = Utc::now();
        let long = "x".repeat(4000);

        let mut dropped = 0;
        for sender in 0..60 {
            let mac = format!("02:00:00:00:00:{:02X}", sender);
            for i in 0..MAX_SERVICES_PER_SENDER {
                dropped += register(&mut services, &mac, "192.168.0.131",
                                    record("_http._tcp", Some(&format!("{}{}", long, i)), Some(vec![long.as_str()]), Some(80)), now);
            }
        }

        assert!(dropped > 0);
        assert!(services.text_bytes <= MAX_TEXT_BYTES);
        let held: usize = services.services.iter().map(|(k, a)| k.service_type.len() + k.instance.as_ref().map_or(0, |i| i.len())
            + a.host.as_ref().map_or(0, |h| h.len()) + a.txt.as_ref().map_or(0, |t| txt_bytes(t))).sum();
        assert_eq!(held, services.text_bytes);
    }

}
