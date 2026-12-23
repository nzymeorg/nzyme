use std::collections::HashMap;
use chrono::{DateTime, Utc};
use serde::Serialize;
use crate::protocols::parsers::snmp_parser::{SnmpSecurityLevel, SnmpVersion};
use crate::state::tables::snmp_table::{SnmpCommunity, SnmpPairAggregate, SnmpPairKey};

#[derive(Serialize)]
pub struct SnmpReport {
    pub pairs: Vec<SnmpPairReport>
}

#[derive(Serialize)]
pub struct SnmpPairReport {
    pub manager_address: String,
    pub manager_mac: Option<String>,
    pub agent_address: String,
    pub agent_mac: Option<String>,
    pub version: &'static str,
    pub community_type: Option<&'static str>,
    pub community: Option<String>,
    pub user_name: Option<String>,
    pub security_level: Option<&'static str>,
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

pub fn generate(pairs: HashMap<SnmpPairKey, SnmpPairAggregate>) -> SnmpReport {
    let mut result = Vec::with_capacity(pairs.len());

    for (key, pair) in pairs {
        let (community_type, community) = match key.community {
            Some(SnmpCommunity::Default(name)) => (Some("Default"), Some(name)),
            Some(SnmpCommunity::Custom) => (Some("Custom"), None),
            None => (None, None)
        };

        result.push(SnmpPairReport {
            manager_address: key.manager_address.to_string(),
            manager_mac: pair.manager_mac,
            agent_address: key.agent_address.to_string(),
            agent_mac: pair.agent_mac,
            version: match key.version {
                SnmpVersion::V1 => "1",
                SnmpVersion::V2c => "2c",
                SnmpVersion::V3 => "3"
            },
            community_type,
            community,
            user_name: key.user_name,
            security_level: key.security_level.map(|level| match level {
                SnmpSecurityLevel::NoAuthNoPriv => "noAuthNoPriv",
                SnmpSecurityLevel::AuthNoPriv => "authNoPriv",
                SnmpSecurityLevel::AuthPriv => "authPriv"
            }),
            engine_id: pair.engine_id,
            system_name: pair.system_name,
            system_description: pair.system_description,
            read_requests: pair.read_requests,
            write_requests: pair.write_requests,
            responses: pair.responses,
            error_responses: pair.error_responses,
            notifications: pair.notifications,
            messages: pair.messages,
            bytes: pair.bytes,
            first_seen: pair.first_seen,
            last_seen: pair.last_seen
        });
    }

    SnmpReport { pairs: result }
}
