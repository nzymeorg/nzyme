use std::collections::HashMap;
use chrono::{DateTime, Utc};
use serde::Serialize;
use crate::wired::packets::VncSession;
use crate::protocols::parsers::l4_key::L4Key;

#[derive(Serialize)]
pub struct VncSessionsReport {
    pub sessions: Vec<VncSessionReport>
}

#[derive(Serialize)]
pub struct VncSessionReport {
    pub client_version: String,
    pub server_version: String,
    pub security_types_offered: Vec<String>,
    pub security_type: Option<String>,
    pub authentication: String,
    pub failure_reason: Option<String>,
    pub desktop_name: Option<String>,
    pub framebuffer_width: Option<u16>,
    pub framebuffer_height: Option<u16>,
    pub reverse_connection: bool,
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

pub fn generate(s: &HashMap<L4Key, VncSession>) -> VncSessionsReport {
    let mut sessions: Vec<VncSessionReport> = Vec::new();

    for session in s.values() {
        sessions.push(VncSessionReport {
            client_version: session.client_version.clone(),
            server_version: session.server_version.clone(),
            security_types_offered: session.security_types_offered.clone(),
            security_type: session.security_type.clone(),
            authentication: session.authentication.to_string(),
            failure_reason: session.failure_reason.clone(),
            desktop_name: session.desktop_name.clone(),
            framebuffer_width: session.framebuffer_width,
            framebuffer_height: session.framebuffer_height,
            reverse_connection: session.reverse_connection,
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

    VncSessionsReport { sessions }
}
