use std::collections::HashMap;
use chrono::{DateTime, Utc};
use serde::Serialize;
use crate::wired::packets::{SshAlgorithms, SshSession};
use crate::protocols::parsers::l4_key::L4Key;

#[derive(Serialize)]
pub struct SshSessionsReport {
    pub sessions: Vec<SshSessionReport>
}

#[derive(Serialize)]
pub struct SshSessionReport {
    pub client_version: SshVersionReport,
    pub server_version: SshVersionReport,
    pub client_algorithms: SshAlgorithmsReport,
    pub server_algorithms: SshAlgorithmsReport,
    pub negotiated_algorithms: SshNegotiatedAlgorithmsReport,
    pub host_key: Option<SshHostKeyReport>,
    pub kex_group_bits: Option<u32>,
    pub kex_dh_group: Option<String>,
    pub connection_status: String,
    pub tunneled_bytes: u64,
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
pub struct SshVersionReport {
    pub version: String,
    pub software: String,
    pub comments: Option<String>
}

#[derive(Serialize)]
pub struct SshAlgorithmsReport {
    pub kex: Vec<String>,
    pub host_key: Vec<String>,
    pub encryption_client_to_server: Vec<String>,
    pub encryption_server_to_client: Vec<String>,
    pub mac_client_to_server: Vec<String>,
    pub mac_server_to_client: Vec<String>,
    pub compression_client_to_server: Vec<String>,
    pub compression_server_to_client: Vec<String>
}

#[derive(Serialize)]
pub struct SshNegotiatedAlgorithmsReport {
    pub kex: Option<String>,
    pub host_key: Option<String>,
    pub encryption_client_to_server: Option<String>,
    pub encryption_server_to_client: Option<String>,
    pub mac_client_to_server: Option<String>,
    pub mac_server_to_client: Option<String>,
    pub compression_client_to_server: Option<String>,
    pub compression_server_to_client: Option<String>
}

#[derive(Serialize)]
pub struct SshHostKeyReport {
    pub key_type: String,
    pub bits: Option<u32>,
    pub fingerprint: String,
    pub certificate: bool
}

fn algorithms(algorithms: &SshAlgorithms) -> SshAlgorithmsReport {
    SshAlgorithmsReport {
        kex: algorithms.kex.clone(),
        host_key: algorithms.host_key.clone(),
        encryption_client_to_server: algorithms.encryption_client_to_server.clone(),
        encryption_server_to_client: algorithms.encryption_server_to_client.clone(),
        mac_client_to_server: algorithms.mac_client_to_server.clone(),
        mac_server_to_client: algorithms.mac_server_to_client.clone(),
        compression_client_to_server: algorithms.compression_client_to_server.clone(),
        compression_server_to_client: algorithms.compression_server_to_client.clone()
    }
}

pub fn generate(s: &HashMap<L4Key, SshSession>) -> SshSessionsReport {
    let mut sessions: Vec<SshSessionReport> = Vec::new();

    for session in s.values() {
        sessions.push(SshSessionReport {
            client_version: SshVersionReport {
                version: session.client_version.version.clone(),
                software:  session.client_version.software.clone(),
                comments:  session.client_version.comments.clone()
            },
            server_version: SshVersionReport {
                version: session.server_version.version.clone(),
                software:  session.server_version.software.clone(),
                comments:  session.server_version.comments.clone()
            },
            client_algorithms: algorithms(&session.client_algorithms),
            server_algorithms: algorithms(&session.server_algorithms),
            negotiated_algorithms: SshNegotiatedAlgorithmsReport {
                kex: session.negotiated_algorithms.kex.clone(),
                host_key: session.negotiated_algorithms.host_key.clone(),
                encryption_client_to_server: session.negotiated_algorithms.encryption_client_to_server.clone(),
                encryption_server_to_client: session.negotiated_algorithms.encryption_server_to_client.clone(),
                mac_client_to_server: session.negotiated_algorithms.mac_client_to_server.clone(),
                mac_server_to_client: session.negotiated_algorithms.mac_server_to_client.clone(),
                compression_client_to_server: session.negotiated_algorithms.compression_client_to_server.clone(),
                compression_server_to_client: session.negotiated_algorithms.compression_server_to_client.clone()
            },
            host_key: session.host_key.as_ref().map(|key| SshHostKeyReport {
                key_type: key.key_type.clone(),
                bits: key.bits,
                fingerprint: key.fingerprint.clone(),
                certificate: key.certificate
            }),
            kex_group_bits: session.kex_group_bits,
            kex_dh_group: session.kex_dh_group.map(|group| group.to_string()),
            connection_status: session.connection_status.to_string(),
            tunneled_bytes: session.tunneled_bytes,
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

    SshSessionsReport { sessions }
}
