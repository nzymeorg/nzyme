use std::collections::HashMap;
use chrono::{DateTime, Utc};
use serde::Serialize;
use crate::state::tables::mdns_services_table::{MdnsServiceAggregate, MdnsServiceKey};

#[derive(Serialize)]
pub struct MdnsServicesReport {
    pub services: Vec<MdnsServiceReport>
}

#[derive(Serialize)]
pub struct MdnsServiceReport {
    pub responder_mac: String,
    pub responder_address: String,
    pub service_type: String,
    pub instance: Option<String>,
    pub host: Option<String>,
    pub port: Option<u16>,
    pub txt: Option<Vec<String>>,
    pub count: u64,
    pub first_seen: DateTime<Utc>,
    pub last_seen: DateTime<Utc>
}

pub fn generate(services: HashMap<MdnsServiceKey, MdnsServiceAggregate>) -> MdnsServicesReport {
    let mut result = Vec::with_capacity(services.len());

    for (key, agg) in services {
        result.push(MdnsServiceReport {
            responder_mac: key.responder_mac,
            responder_address: key.responder_address.to_string(),
            service_type: key.service_type,
            instance: key.instance,
            host: agg.host,
            port: agg.port,
            txt: agg.txt,
            count: agg.count,
            first_seen: agg.first_seen,
            last_seen: agg.last_seen
        });
    }

    MdnsServicesReport { services: result }
}
