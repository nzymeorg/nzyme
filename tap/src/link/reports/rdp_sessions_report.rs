use std::collections::HashMap;
use chrono::{DateTime, Utc};
use serde::Serialize;
use crate::wired::packets::{RdpSession, RdpUdpTransport};
use crate::protocols::parsers::l4_key::L4Key;

#[derive(Serialize)]
pub struct RdpSessionsReport {
    pub sessions: Vec<RdpSessionReport>,
    pub udp_transports: Vec<RdpUdpTransportReport>
}

#[derive(Serialize)]
pub struct RdpUdpTransportReport {
    pub mode: Option<String>,
    pub handshake: String,
    pub requested_version: Option<u8>,
    pub version: Option<u8>,
    pub upstream_mtu: u16,
    pub downstream_mtu: u16,
    pub correlation_id: Option<String>,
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

#[derive(Serialize)]
pub struct RdpSessionReport {
    pub cookie: Option<String>,
    pub routing_token: Option<String>,
    pub requested_protocols: Vec<String>,
    pub client_flags: Vec<String>,
    pub negotiation: String,
    pub security_protocol: Option<String>,
    pub negotiation_failure: Option<String>,
    pub client_name: Option<String>,
    pub client_build: Option<u32>,
    pub keyboard_layout: Option<u32>,
    pub desktop_width: Option<u16>,
    pub desktop_height: Option<u16>,
    pub correlation_id: Option<String>,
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

pub fn generate(s: &HashMap<L4Key, RdpSession>,
                t: &HashMap<L4Key, RdpUdpTransport>) -> RdpSessionsReport {
    let mut sessions: Vec<RdpSessionReport> = Vec::new();

    for session in s.values() {
        sessions.push(RdpSessionReport {
            cookie: session.cookie.clone(),
            routing_token: session.routing_token.clone(),
            requested_protocols: session.requested_protocols.clone(),
            client_flags: session.client_flags.clone(),
            negotiation: session.negotiation.to_string(),
            security_protocol: session.security_protocol.clone(),
            negotiation_failure: session.negotiation_failure.clone(),
            client_name: session.client_name.clone(),
            client_build: session.client_build,
            keyboard_layout: session.keyboard_layout,
            desktop_width: session.desktop_width,
            desktop_height: session.desktop_height,
            correlation_id: session.correlation_id.clone(),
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

    let udp_transports = t.values().map(|transport| RdpUdpTransportReport {
        mode: transport.mode.map(|mode| mode.to_string()),
        handshake: transport.handshake.to_string(),
        requested_version: transport.requested_version,
        version: transport.version,
        upstream_mtu: transport.upstream_mtu,
        downstream_mtu: transport.downstream_mtu,
        correlation_id: transport.correlation_id.clone(),
        connection_status: transport.connection_status.to_string(),
        bytes_count: transport.bytes_count,
        source_mac: transport.source_mac.clone(),
        destination_mac: transport.destination_mac.clone(),
        source_address: transport.source_address.to_string(),
        source_port: transport.source_port,
        destination_address: transport.destination_address.to_string(),
        destination_port: transport.destination_port,
        established_at: transport.established_at,
        terminated_at: transport.terminated_at,
        most_recent_segment_time: transport.most_recent_segment_time
    }).collect();

    RdpSessionsReport { sessions, udp_transports }
}
