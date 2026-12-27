use std::collections::HashMap;
use serde::{Serialize, ser::SerializeStruct};
use chrono::{Utc, DateTime};
use sha2::{Sha256, Digest};
use crate::alerting::alert_types::{AlertAttribute, Dot11AlertType};
use std::collections::BTreeMap;
use crate::configuration::{Configuration, PortalIntegrityConfiguration};

#[derive(Serialize)]
pub struct StatusReport {
    pub version: String,
    pub timestamp: DateTime<Utc>,
    pub processed_bytes: TotalWithAverage,
    pub buses: Vec<BusReport>,
    pub captures: Vec<CaptureReport>,
    pub system_metrics: SystemMetricsReport,
    pub gauges_long: HashMap<String, i128>,
    pub gauges_float: HashMap<String, f32>,
    pub timers: HashMap<String, TimerReport>,
    pub log_counts: HashMap<String, u128>,
    pub engagement_logs: Vec<EngagementLogReport>,
    pub rpi: Option<String>,
    pub container: Option<String>,
    pub configuration: ConfigurationReport,
    pub portal_integrity_probes: HashMap<String, PortalIntegrityProbeReport>
}

/*
 * The node tells a probe that stopped reporting from one that was removed here by what is listed. This is not
 * part of the configuration report, which the node passes on to Nzyme Connect.
 */
#[derive(Serialize)]
pub struct PortalIntegrityProbeReport {
    pub active: bool,
    pub interval_minutes: u64,
    pub control_urls: Vec<String>,
    pub ipv6: bool
}

/*
 * What the configuration print CLI flag shows: the configuration report and the portal integrity probes. The
 * report itself leaves the probes out, because the node passes it on to Nzyme Connect.
 */
#[derive(Serialize)]
pub struct PrintedConfiguration {
    #[serde(flatten)]
    pub configuration: ConfigurationReport,
    pub portal_integrity_checks: BTreeMap<String, PortalIntegrityConfiguration>
}

// Note that this is also used for the configuration print CLI flag.
#[derive(Serialize)]
pub struct ConfigurationReport {
    pub general: ConfigurationReportGeneral,
    pub performance: ConfigurationReportPerformance,
    pub misc: ConfigurationReportMisc,
    pub journal: ConfigurationReportJournal,
    pub protocols: ConfigurationReportProtocols,
}

#[derive(Serialize)]
pub struct ConfigurationReportJournal {
    pub directory: String,
    pub max_size_bytes: u64
}

#[derive(Serialize)]
pub struct ConfigurationReportGeneral {
    pub leader_secret: String,
    pub leader_uri: String,
    pub accept_insecure_certs: bool,
    pub limina: Option<bool>
}

#[derive(Serialize)]
pub struct ConfigurationReportPerformance {
    pub ethernet_brokers: i32,
    pub wifi_brokers: i32,
    pub wifi_broker_buffer_capacity: usize,
    pub ethernet_broker_buffer_capacity: usize,
    pub capture_buffer_size: i32,
    pub bluetooth_devices_pipeline_size: Option<i32>,
    pub shared_protocol_processors: Option<i32>
}

#[derive(Serialize)]
pub struct ConfigurationReportMisc {
    pub context_mac_ip_retention_hours: i32,
    pub context_mac_hostname_retention_hours: i32,
    pub panic_log_file_path: Option<String>,
    pub cgnat_is_internal: bool,
    pub internal_networks: Vec<String>,
    pub accept_offloaded_checksums: bool
}

#[derive(Serialize)]
pub struct ConfigurationReportProtocols {
    pub wifi: ConfigurationReportProtocolsWifi,
    pub tcp: ConfigurationReportProtocolsTcp,
    pub udp: ConfigurationReportProtocolsUdp,
    pub dns: ConfigurationReportProtocolsDns,
    pub arp: ConfigurationReportProtocolsArp,
    pub remote_access: ConfigurationReportProtocolsRemoteAccess,
    pub socks: ConfigurationReportProtocolsSocks,
    pub dhcpv4: ConfigurationReportProtocolsDhcpv4,
    pub uav_remote_id: ConfigurationReportProtocolsUavRemoteId,
}

#[derive(Serialize)]
pub struct ConfigurationReportProtocolsWifi {
    pub pipeline_size: i32,
    pub processors: Option<i32>
}

#[derive(Serialize)]
pub struct ConfigurationReportProtocolsTcp {
    pub pipeline_size: i32,
    pub processors: Option<i32>,
    pub reassembly_buffer_size: i32,
    pub session_timeout_seconds: i32
}

#[derive(Serialize)]
pub struct ConfigurationReportProtocolsUdp {
    pub pipeline_size: i32,
    pub processors: Option<i32>,
}

#[derive(Serialize)]
pub struct ConfigurationReportProtocolsDns {
    pub pipeline_size: i32
}

#[derive(Serialize)]
pub struct ConfigurationReportProtocolsArp {
    pub pipeline_size: i32
}

#[derive(Serialize)]
pub struct ConfigurationReportProtocolsRemoteAccess {
    pub pipeline_size: i32
}

#[derive(Serialize)]
pub struct ConfigurationReportProtocolsSocks {
    pub pipeline_size: i32
}

#[derive(Serialize)]
pub struct ConfigurationReportProtocolsDhcpv4 {
    pub pipeline_size: i32
}

#[derive(Serialize)]
pub struct ConfigurationReportProtocolsUavRemoteId {
    pub pipeline_size: i32
}

impl TryFrom<Configuration> for ConfigurationReport {
    type Error = ();

    fn try_from(c: Configuration) -> Result<ConfigurationReport, ()> {
        Ok(ConfigurationReport {
            general: ConfigurationReportGeneral {
                leader_secret: privacy_hash(&c.general.leader_secret),
                leader_uri: privacy_hash(&c.general.leader_uri),
                accept_insecure_certs: c.general.accept_insecure_certs,
                limina: c.general.limina,
            },
            performance: ConfigurationReportPerformance {
                ethernet_brokers: c.performance.ethernet_brokers,
                wifi_brokers: c.performance.wifi_brokers,
                wifi_broker_buffer_capacity: c.performance.wifi_broker_buffer_capacity,
                ethernet_broker_buffer_capacity: c.performance.ethernet_broker_buffer_capacity,
                capture_buffer_size: c.performance.capture_buffer_size,
                bluetooth_devices_pipeline_size: c.performance.bluetooth_devices_pipeline_size,
                shared_protocol_processors: c.performance.shared_protocol_processors
            },
            misc: ConfigurationReportMisc {
                context_mac_ip_retention_hours: c.misc.context_mac_ip_retention_hours,
                context_mac_hostname_retention_hours: c.misc.context_mac_hostname_retention_hours,
                panic_log_file_path: c.misc.panic_log_file_path,
                cgnat_is_internal: c.misc.cgnat_is_internal.unwrap_or(false),
                internal_networks: c.misc.internal_networks,
                accept_offloaded_checksums: c.misc.accept_offloaded_checksums
            },
            journal: ConfigurationReportJournal {
                directory: c.journal.directory,
                max_size_bytes: c.journal.max_size_bytes
            },
            protocols: ConfigurationReportProtocols {
                wifi: ConfigurationReportProtocolsWifi {
                    pipeline_size: c.protocols.wifi.pipeline_size,
                    processors: c.protocols.wifi.processors
                },
                tcp: ConfigurationReportProtocolsTcp {
                    pipeline_size: c.protocols.tcp.pipeline_size,
                    processors: c.protocols.tcp.processors,
                    reassembly_buffer_size: c.protocols.tcp.reassembly_buffer_size,
                    session_timeout_seconds: c.protocols.tcp.session_timeout_seconds
                },
                udp: ConfigurationReportProtocolsUdp {
                    pipeline_size: c.protocols.udp.pipeline_size,
                    processors: c.protocols.udp.processors
                },
                dns: ConfigurationReportProtocolsDns {
                    pipeline_size: c.protocols.dns.pipeline_size
                },
                arp: ConfigurationReportProtocolsArp {
                    pipeline_size: c.protocols.arp.pipeline_size
                },
                remote_access: ConfigurationReportProtocolsRemoteAccess {
                    pipeline_size: c.protocols.remote_access.pipeline_size
                },
                socks: ConfigurationReportProtocolsSocks {
                    pipeline_size: c.protocols.socks.pipeline_size
                },
                dhcpv4: ConfigurationReportProtocolsDhcpv4 {
                    pipeline_size: c.protocols.dhcpv4.pipeline_size
                },
                uav_remote_id: ConfigurationReportProtocolsUavRemoteId {
                    pipeline_size: c.protocols.uav_remote_id.pipeline_size
                }
            }
        })
    }
}

fn privacy_hash(value: &str) -> String {
    let mut hasher = Sha256::new();

    sha2::Digest::update(&mut hasher, value);
    let  result = hasher.finalize();

    let hex: String = result.iter().map(|b| format!("{:02x}", b)).collect();
    format!("PRIVACY_HASHED___SHA56_{}", hex)
}

#[derive(Serialize)]
pub struct BusReport {
    pub name: String,
    pub channels: Vec<ChannelReport>
}

#[derive(Serialize)]
pub struct ChannelReport {
    pub name: String,
    pub capacity: u128,
    pub watermark: u128,
    pub errors: TotalWithAverage,
    pub throughput_bytes: TotalWithAverage,
    pub throughput_messages: TotalWithAverage,
}

#[derive(Serialize)]
pub struct TotalWithAverage {
    pub total: u128,
    pub average: u128
}

#[derive(Serialize)]
pub struct SystemMetricsReport {
    pub cpu_load: f32,
    pub cpu_cores_load: HashMap<u8, f32>,
    pub memory_total: u64,
    pub memory_free: u64,
    pub rpi_temperature: Option<f32>
}

#[derive(Serialize)]
pub struct TimerReport {
    pub mean: f64,
    pub p99: f64
}

#[derive(Serialize)]
pub struct CaptureReport {
    pub capture_type: String,
    pub interface_name: String,
    pub is_running: bool,
    pub received: u128,
    pub dropped_buffer: u128,
    pub dropped_interface: u128,
    pub offloads: Option<Vec<CaptureOffloadReport>>
}

#[derive(Serialize)]
pub struct CaptureOffloadReport {
    pub interface: String,
    pub feature: String
}

#[derive(Serialize)]
pub struct EngagementLogReport {
    pub timestamp: DateTime<Utc>,
    pub message: String
}

pub struct TablesReport {
    pub timestamp: DateTime<Utc>,
    pub arp: HashMap<String, HashMap<String, u128>>,
    pub dns: DnsTableReport,
    pub dot11: Dot11TableReport
}

#[derive(Serialize)]
pub struct DnsTableReport {
    pub ips: HashMap<String, DnsIpStatisticsReport>,
    pub queries: Vec<DNSLogReport>,
    pub responses: Vec<DNSLogReport>
}

#[derive(Serialize)]
pub struct DnsIpStatisticsReport {
    pub request_count: u128,
    pub request_bytes: u128,
    pub response_count: u128,
    pub response_bytes: u128,
    pub nxdomain_count: u128
}

#[derive(Serialize)]
pub struct DNSLogReport {
    pub transaction_id: Option<u16>,
    pub client_address: String,
    pub server_address: String,
    pub client_mac: Option<String>,
    pub server_mac: Option<String>,
    pub client_port: u16,
    pub server_port: u16,
    pub data_value: Option<String>,
    pub data_value_etld: Option<String>,
    pub data_type: String,
    pub response_code: Option<String>,
    pub timestamp: DateTime<Utc>
}

#[derive(Serialize)]
pub struct Dot11TableReport {
    pub bssids: HashMap<String, BssidReport>,
    pub fingerprint_parameters: HashMap<String, HashMap<&'static str, String>>,
    pub clients: HashMap<String, Dot11ClientReport>,
    pub disco: Dot11DiscoReport,
    pub connection_frames: Vec<Dot11ConnectionFrameReport>,
    pub connection_frame_overflow: Vec<Dot11FrameOverflowReport>,
    pub channel_switches: Vec<Dot11ChannelSwitchReport>,
    pub alerts: Vec<Dot11AlertReport>
}

#[derive(Serialize)]
pub struct BssidReport {
    pub advertised_networks: HashMap<String, AdvertisedNetworkReport>,
    pub clients: HashMap<String, Dot11ClientStatisticsReport>,
    pub hidden_ssid_frames: u128,
    pub recent_ssids: u32,
    pub dropped_ssid_frames: u64,
    pub hidden_network: Option<AdvertisedNetworkReport>,
    pub signal_strength: SignalStrengthReport,
    pub fingerprints: Vec<String>,
    pub fingerprint_frame_types: Vec<u8>,
    pub declared_frequencies: HashMap<u16, u64>,
    pub senders: Vec<BssidSenderReport>
}

#[derive(Serialize)]
pub struct BssidSenderReport {
    pub started_age_ms: Option<u64>,
    pub fixed_timestamp: Option<i64>,
    pub frames: u32,
    pub signal_strength: Option<f32>
}

#[derive(Serialize)]
pub struct Dot11ClientReport {
    pub probe_request_ssids: HashMap<String, u128>,
    pub wildcard_probe_requests: u128,
    pub signal_strength: SignalStrengthReport,
    pub signal_by_frequency: HashMap<u16, FrequencySignalStrengthReport>
}

#[derive(Serialize)]
pub struct Dot11AlertReport {
    pub alert_type: Dot11AlertType,
    pub signal_strength: i8,
    pub attributes: HashMap<String, AlertAttribute>
}

#[derive(Serialize)]
pub struct Dot11DiscoReport {
    pub frames: Vec<Dot11DiscoFrameReport>,
    pub overflow: Vec<Dot11FrameOverflowReport>
}

#[derive(Serialize)]
pub struct Dot11FrameOverflowReport {
    pub bssid: String,
    pub frame_type: String,
    pub frame_count: u64,
    pub oldest_frame_age_ms: u64,
    pub newest_frame_age_ms: u64
}

#[derive(Serialize)]
pub struct Dot11DiscoFrameReport {
    pub disco_type: String,
    pub transmitter: String,
    pub receiver: String,
    pub bssid: String,
    pub reason_code: Option<u16>,
    pub protected: bool,
    pub frequency: Option<u16>,
    pub frame_count: u64,
    pub retry_frames: u64,
    pub pair_sequence_numbers: u32,
    pub integrity_frames: u64,
    pub order_frames: u64,
    pub oldest_frame_age_ms: u64,
    pub newest_frame_age_ms: u64,
    pub signal_strength: Option<SignalStrengthReport>,
    pub signal_histogram: HashMap<i8, u64>
}

#[derive(Serialize)]
pub struct Dot11ConnectionFrameReport {
    pub frame_type: String,
    pub transmitter: String,
    pub receiver: String,
    pub bssid: String,
    pub algorithm: Option<u16>,
    pub transaction: Option<u16>,
    pub status_code: Option<u16>,
    pub frequency: Option<u16>,
    pub frame_count: u64,
    pub retry_frames: u64,
    pub oldest_frame_age_ms: u64,
    pub newest_frame_age_ms: u64,
    pub signal_strength: Option<SignalStrengthReport>
}

#[derive(Serialize)]
pub struct Dot11ChannelSwitchReport {
    pub bssid: String,
    pub frame_type: String,
    pub announcement_type: String,
    pub switch_mode: u8,
    pub new_operating_class: Option<u8>,
    pub new_channel: u8,
    pub frequency: Option<u16>,
    pub count_min: u8,
    pub count_max: u8,
    pub frame_count: u64,
    pub peak_frames_per_second: u32,
    pub timestamp_repetitions: u32,
    pub timestamp_mismatch_frames: u64,
    pub interleaved_beacons: u64,
    pub trailing_element_frames: u64,
    pub dsss_only: Option<bool>,
    pub country_code: Option<String>,
    pub signal_strength: Option<SignalStrengthReport>,
    pub signal_histogram: HashMap<u16, HashMap<i8, u64>>
}

#[derive(Serialize)]
pub struct AdvertisedNetworkReport {
    pub security: Vec<SecurityInformationReport>,
    pub fingerprints: Vec<String>,
    pub beacon_advertisements: u128,
    pub proberesp_advertisements: u128,
    pub rates: Vec<f32>,
    pub wps: Vec<bool>,
    pub signal_strength: SignalStrengthReport,
    pub signal_histogram: HashMap<u16, HashMap<i8, u128>>,
    pub infrastructure_types: Vec<String>,
    pub channel_statistics: HashMap<u16, HashMap<String, Dot11ChannelStatisticsReport>>,
    pub declared_frequencies: HashMap<u16, u64>,
    pub proberesp_destinations: HashMap<String, u64>,
    pub country_codes: HashMap<String, u64>,
    pub frames_without_country_code: u64
}

#[derive(Serialize)]
pub struct SignalStrengthReport {
    pub min: i8,
    pub max: i8,
    pub average: f32
}

#[derive(Serialize)]
pub struct SecurityInformationReport {
    pub protocols: Vec<String>,
    pub suites: Dot11CipherSuites,
    pub pmf: PmfReport,
    pub operating_channel_validation: bool,
    pub beacon_protection: bool
}

#[derive(Serialize)]
pub struct Dot11CipherSuites {
    pub group_cipher: String,
    pub pairwise_ciphers: Vec<String>,
    pub key_management_modes: Vec<String>
}

#[derive(Serialize)]
pub enum PmfReport {
    Required,
    Optional,
    Disabled,
    Unavailable
}

#[derive(Serialize)]
pub struct Dot11ChannelStatisticsReport {
    pub frames: u128,
    pub bytes: u128
}

#[derive(Serialize)]
pub struct Dot11ClientStatisticsReport {
    pub tx_frames: u128,
    pub tx_bytes: u128,
    pub rx_frames: u128,
    pub rx_bytes: u128,
    pub signal_strength: Option<SignalStrengthReport>,
    pub signal_by_frequency: HashMap<u16, FrequencySignalStrengthReport>
}

#[derive(Serialize)]
pub struct FrequencySignalStrengthReport {
    pub min: i8,
    pub max: i8,
    pub average: f32,
    pub frames: u64
}

#[derive(Serialize)]
pub struct NodeHelloReport {
    pub wifi_device_assignments: HashMap<String, Vec<WiFiSupportedFrequencyReport>>,
    pub wifi_device_cycle_times: HashMap<String, u64>
}

#[derive(Serialize)]
pub struct WiFiSupportedFrequencyReport {
    pub frequency: u32,
    pub channel_widths: Vec<String>
}

impl TotalWithAverage {

    pub fn from_metric(m: &crate::metrics::TotalWithAverage) -> Self {
        TotalWithAverage {
            total: m.total,
            average: m.avg
        }
    }

}

impl Serialize for TablesReport {

    fn serialize<S>(&self, serializer: S) -> Result<S::Ok, S::Error>
    where S: serde::Serializer {
        let mut state = serializer.serialize_struct("TablesReport", 3)?;
        state.serialize_field("timestamp", &self.timestamp.to_rfc3339())?;
        state.serialize_field("arp", &self.arp)?;
        state.serialize_field("dns", &self.dns)?;
        state.serialize_field("remoteid", &self.dot11)?;
        state.end()
    }

}
