use std::collections::HashMap;
use chrono::{DateTime, Utc};
use serde::Serialize;
use crate::wired::packets::RemoteAccessSession;
use crate::state::tables::remote_access_table::RemoteAccessSessionKey;

#[derive(Serialize)]
pub struct RemoteAccessSessionsReport {
    pub sessions: Vec<RemoteAccessSessionReport>
}

#[derive(Serialize)]
pub struct RemoteAccessSessionReport {
    pub protocol: String,
    pub transport: String,
    pub attributes: serde_json::Map<String, serde_json::Value>,
    pub connection_status: String,
    pub bytes_count: u64,
    pub source_mac: Option<String>,
    pub destination_mac: Option<String>,
    pub source_address: String,
    pub source_port: u16,
    pub destination_address: String,
    pub destination_port: u16,
    pub established_at: DateTime<Utc>,
    pub terminated_at: Option<DateTime<Utc>>,
    pub most_recent_segment_time: DateTime<Utc>
}

pub fn generate(s: &HashMap<RemoteAccessSessionKey, RemoteAccessSession>) -> RemoteAccessSessionsReport {
    let mut sessions: Vec<RemoteAccessSessionReport> = Vec::new();

    for session in s.values() {
        sessions.push(RemoteAccessSessionReport {
            protocol: session.protocol.name().to_string(),
            transport: session.transport.to_string(),
            attributes: session.attributes.clone(),
            connection_status: session.connection_status.to_string(),
            bytes_count: session.bytes_count,
            source_mac: session.source_mac.clone(),
            destination_mac: session.destination_mac.clone(),
            source_address: session.source_address.to_string(),
            source_port: session.source_port,
            destination_address: session.destination_address.to_string(),
            destination_port: session.destination_port,
            established_at: session.established_at,
            terminated_at: session.terminated_at,
            most_recent_segment_time: session.most_recent_segment_time
        })
    }

    RemoteAccessSessionsReport { sessions }
}
