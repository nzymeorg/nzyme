use std::{collections::{HashMap, HashSet}, sync::Mutex};
use std::sync::{Arc, OnceLock};
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, Instant};

use log::error;

use crate::{
    helpers::network::is_mac_address_multicast, link::payloads::{
        AdvertisedNetworkReport, BssidReport, Dot11ChannelStatisticsReport, Dot11CipherSuites,
        Dot11ClientReport, Dot11ClientStatisticsReport, Dot11TableReport, SecurityInformationReport, SignalStrengthReport,
    },
};
use crate::alerting::alert_types::{register_dot11_alert, Dot11Alert};
use crate::state::tables::dot11_advertised_names::{countable_name, AdvertisedNames, MAX_NETWORKS_PER_BSSID, MAX_PROBE_RESPONSE_DESTINATIONS, MAX_REMEMBERED_NAMES};
use crate::state::tables::dot11_channel_switch_table::{sent_on, ChannelSwitchFrameType, ChannelSwitchTable};
use crate::state::tables::dot11_frame_tables::{ConnectionFrames, DiscoFrames, DiscoType};
use crate::state::tables::table_helpers::{clear_mutex_hashmap, clear_mutex_vector};
use crate::wireless::dot11::frames::{CountryInformation, DisconnectionFrameDetails, Dot11Capabilities, Dot11ChannelSwitchActionFrame, Dot11ConnectionFrame, Dot11DeauthenticationFrame, Dot11DisassociationFrame, Dot11ProbeResponseFrame, FingerprintParameters, PmfMode, RadiotapHeader, TaggedParameters};
use crate::link::report_queue::ReportQueue;
use crate::helpers::encoding::to_hex;
use crate::metrics::Metrics;
use crate::link::payloads::{BssidSenderReport, Dot11AlertReport, Dot11DiscoReport, FrequencySignalStrengthReport, PmfReport};
use crate::state::tables::dot11_senders::Senders;
use crate::wireless::dot11::frames::{Dot11BeaconFrame, Dot11DataFrame, Dot11DataFrameDirection, Dot11ProbeRequestFrame, FrameSubType, InfraStructureType, SecurityInformation};

const KNOWN_ACCESS_POINT_MINIMUM_AGE: Duration = Duration::from_secs(300);
pub const MAX_DECLARED_FREQUENCIES_PER_NETWORK: usize = 16;
pub const MAX_COUNTRY_CODES_PER_NETWORK: usize = 8;
pub const MAX_FINGERPRINTS_PER_BSSID: usize = 32;

// The node takes no more than this in a report and of a fingerprint.
pub const MAX_FINGERPRINT_PARAMETER_SETS: usize = 2048;
pub const MAX_FINGERPRINT_PARAMETERS_SIZE: usize = 1024;
pub const FINGERPRINT_IN_BEACONS: u8 = 1;
pub const FINGERPRINT_IN_PROBE_RESPONSES: u8 = 2;

pub struct Dot11Table {
    pub reports: Arc<ReportQueue>,
    pub metrics: Arc<Mutex<Metrics>>,
    pub bssids: Mutex<HashMap<String, Bssid>>,
    pub clients: Mutex<HashMap<String, Client>>,
    pub disco: Mutex<DiscoFrames>,
    pub connection_frames: Mutex<ConnectionFrames>,
    pub channel_switches: Mutex<ChannelSwitchTable>,
    pub alerts: Mutex<Vec<Dot11Alert>>,
    pub fingerprint_parameters: Mutex<HashMap<String, FingerprintParameters>>,
    pub advertised_names: Mutex<AdvertisedNames>,
    pub senders: Mutex<Senders>,
    dropped_declared_frequencies: AtomicU64,
    dropped_ssid_frames: AtomicU64,
    dropped_fingerprint_parameters: AtomicU64,
    dropped_fingerprints: AtomicU64,
    dropped_alerts: AtomicU64
}

#[derive(Debug)]
pub struct Bssid {
    pub advertised_networks: HashMap<String, AdvertisedNetwork>,
    pub hidden_network: Option<AdvertisedNetwork>,
    pub clients: HashMap<String, Dot11ClientStatistics>,
    pub hidden_ssid_frames: u128,
    pub dropped_ssid_frames: u64,
    pub signal_strengths: Vec<i8>,
    pub fingerprints: Vec<String>,

    // Of the fingerprint at the same position: FINGERPRINT_IN_BEACONS, FINGERPRINT_IN_PROBE_RESPONSES or both.
    pub fingerprint_frame_types: Vec<u8>,
}

impl Bssid {

    // Anyone can send frames in the name of a BSSID. It keeps the fingerprints it had first.
    fn accepts_fingerprint(&self, fingerprint: &str) -> bool {
        self.fingerprints.len() < MAX_FINGERPRINTS_PER_BSSID || self.fingerprints.iter().any(|known| known == fingerprint)
    }

    fn register_fingerprint(&mut self, fingerprint: String, frame_type: u8) {
        match self.fingerprints.iter().position(|known| *known == fingerprint) {
            Some(position) => self.fingerprint_frame_types[position] |= frame_type,
            None => {
                self.fingerprints.push(fingerprint);
                self.fingerprint_frame_types.push(frame_type);
            }
        }
    }

}

fn sender_clock_micros(at: Instant) -> i64 {
    static STARTED: OnceLock<Instant> = OnceLock::new();
    let started = *STARTED.get_or_init(Instant::now);

    match at.checked_duration_since(started) {
        Some(since) => since.as_micros() as i64,
        None => -(started.duration_since(at).as_micros() as i64)
    }
}

fn fingerprint_frame_type(frame_type: &FrameSubType) -> u8 {
    match frame_type {
        FrameSubType::Beacon => FINGERPRINT_IN_BEACONS,
        FrameSubType::ProbeResponse => FINGERPRINT_IN_PROBE_RESPONSES,
        _ => 0
    }
}

#[derive(Debug)]
pub struct Client {
    pub probe_request_ssids: HashMap<String, u128>,
    pub wildcard_probe_requests: u128,
    pub signal_strengths: Vec<i8>,
    pub signal_by_frequency: ClientSignalStrengths
}

#[derive(Debug)]
pub struct Dot11ChannelStatistics {
    frames: u128,
    bytes: u128
}

#[derive(Debug)]
pub struct Dot11ClientStatistics {
    tx_frames: u128,
    tx_bytes: u128,
    rx_frames: u128,
    rx_bytes: u128,

    // Only of frames the client sent. A frame sent to it arrives with the strength of the access point.
    signal_strengths: ClientSignalStrengths
}

#[derive(Debug, Default)]
pub struct ClientSignalStrengths {
    by_frequency: HashMap<u16, FrequencySignalStrength>
}

#[derive(Debug)]
struct FrequencySignalStrength {
    min: i8,
    max: i8,
    sum: i64,
    frames: u64
}

impl ClientSignalStrengths {

    pub fn register(&mut self, frequency: u16, signal_strength: i8) {
        let entry = self.by_frequency.entry(frequency).or_insert(FrequencySignalStrength {
            min: signal_strength,
            max: signal_strength,
            sum: 0,
            frames: 0
        });

        entry.min = entry.min.min(signal_strength);
        entry.max = entry.max.max(signal_strength);
        entry.sum += i64::from(signal_strength);
        entry.frames += 1;
    }

    pub fn total(&self) -> Option<SignalStrengthReport> {
        let frames: u64 = self.by_frequency.values().map(|f| f.frames).sum();
        if frames == 0 {
            return None;
        }

        Some(SignalStrengthReport {
            min: self.by_frequency.values().map(|f| f.min).min()?,
            max: self.by_frequency.values().map(|f| f.max).max()?,
            average: self.by_frequency.values().map(|f| f.sum).sum::<i64>() as f32 / frames as f32
        })
    }

    pub fn by_frequency(&self) -> HashMap<u16, FrequencySignalStrengthReport> {
        self.by_frequency.iter()
            .map(|(frequency, f)| (*frequency, FrequencySignalStrengthReport {
                min: f.min,
                max: f.max,
                average: f.sum as f32 / f.frames as f32,
                frames: f.frames
            }))
            .collect()
    }

}

#[derive(Debug, Default)]
pub struct AdvertisedNetwork {
    pub security: Vec<SecurityInformation>,
    pub beacon_advertisements: u128,
    pub proberesp_advertisements: u128,
    pub fingerprints: Vec<String>,
    pub rates: Vec<f32>,
    pub wps: Vec<bool>,
    pub signal_strengths: HashMap<u16, Vec<i8>>,
    pub infrastructure_types: Vec<InfraStructureType>,
    pub channel_statistics: HashMap<u16, HashMap<FrameSubType, Dot11ChannelStatistics>>,
    pub declared_frequencies: HashMap<u16, u64>,
    pub proberesp_destinations: HashMap<String, u64>,
    pub country_codes: HashMap<String, u64>,
    pub frames_without_country_code: u64
}

pub struct AdvertisementFrame<'a> {
    pub frame_type: FrameSubType,
    pub destination: Option<&'a str>,
    pub length: usize,
    pub frequency: Option<u16>,
    pub signal_strength: i8,
    pub declared_frequency: Option<u16>,
    pub tagged_parameters: &'a TaggedParameters,
    pub security: Vec<SecurityInformation>,
    pub has_wps: bool,
    pub fingerprint: &'a str,
    pub fingerprint_accepted: bool,
    pub infrastructure_type: InfraStructureType
}

impl AdvertisedNetwork {

    // False if the declared frequency of the frame was not counted because the network holds too many already.
    fn register_frame(&mut self, frame: AdvertisementFrame) -> bool {
        for security in frame.security {
            if !self.security.contains(&security) {
                self.security.push(security);
            }
        }

        if !self.wps.contains(&frame.has_wps) {
            self.wps.push(frame.has_wps);
        }

        if frame.fingerprint_accepted && !self.fingerprints.iter().any(|f| f == frame.fingerprint) {
            self.fingerprints.push(frame.fingerprint.to_string());
        }

        if let Some(rates) = &frame.tagged_parameters.supported_rates {
            Dot11Table::update_existing_ssid_rates(self, rates);
        }

        if let Some(rates) = &frame.tagged_parameters.extended_supported_rates {
            Dot11Table::update_existing_ssid_rates(self, rates);
        }

        if !self.infrastructure_types.contains(&frame.infrastructure_type) {
            self.infrastructure_types.push(frame.infrastructure_type);
        }

        if let Some(frequency) = frame.frequency {
            self.signal_strengths.entry(frequency).or_default().push(frame.signal_strength);
        }

        match frame.frame_type {
            FrameSubType::Beacon => self.beacon_advertisements += 1,
            FrameSubType::ProbeResponse => self.proberesp_advertisements += 1,
            _ => {}
        };

        self.register_destination(&frame.frame_type, frame.destination);

        Dot11Table::update_existing_channel_statistics(frame.frame_type, frame.frequency, frame.length, self);

        self.register_country_code(
            &frame.tagged_parameters.country_information, frame.tagged_parameters.elements_at_usual_offset
        );

        match frame.declared_frequency {
            Some(frequency) => self.register_declared_frequency(frequency),
            None => true
        }
    }

    fn register_declared_frequency(&mut self, frequency: u16) -> bool {
        if self.declared_frequencies.len() >= MAX_DECLARED_FREQUENCIES_PER_NETWORK
            && !self.declared_frequencies.contains_key(&frequency) {
            return false;
        }

        *self.declared_frequencies.entry(frequency).or_insert(0) += 1;
        true
    }

    fn register_country_code(&mut self, country: &Option<CountryInformation>, elements_at_usual_offset: bool) {
        if !elements_at_usual_offset {
            return;
        }

        let code = match country {
            Some(country) => &country.country_code,
            None => {
                self.frames_without_country_code += 1;
                return;
            }
        };

        if let Some(frames) = self.country_codes.get_mut(code) {
            *frames += 1;
        } else if self.country_codes.len() < MAX_COUNTRY_CODES_PER_NETWORK {
            self.country_codes.insert(code.clone(), 1);
        }
    }

    fn register_destination(&mut self, frame_type: &FrameSubType, destination: Option<&str>) {
        let destination = match (frame_type, destination) {
            (FrameSubType::ProbeResponse, Some(destination)) => destination,
            _ => return
        };

        if let Some(frames) = self.proberesp_destinations.get_mut(destination) {
            *frames += 1;
            return;
        }

        let destination = destination.to_string();
        if self.proberesp_destinations.len() < MAX_PROBE_RESPONSE_DESTINATIONS && !is_mac_address_multicast(&destination) {
            self.proberesp_destinations.insert(destination, 1);
        }
    }

}

impl Dot11Table {
    pub fn new(reports: Arc<ReportQueue>, metrics: Arc<Mutex<Metrics>>) -> Self {
        Self {
            bssids: Mutex::new(HashMap::new()),
            clients: Mutex::new(HashMap::new()),
            disco: Mutex::new(DiscoFrames::default()),
            connection_frames: Mutex::new(ConnectionFrames::default()),
            channel_switches: Mutex::new(ChannelSwitchTable::default()),
            alerts: Mutex::new(Vec::new()),
            fingerprint_parameters: Mutex::new(HashMap::new()),
            advertised_names: Mutex::new(AdvertisedNames::default()),
            senders: Mutex::new(Senders::default()),
            dropped_declared_frequencies: AtomicU64::new(0),
            dropped_ssid_frames: AtomicU64::new(0),
            dropped_fingerprint_parameters: AtomicU64::new(0),
            dropped_fingerprints: AtomicU64::new(0),
            dropped_alerts: AtomicU64::new(0),
            reports,
            metrics
        }
    }

    pub fn register_alert(&mut self, alert: Dot11Alert) {
        match self.alerts.lock() {
            Ok(mut alerts) => if !register_dot11_alert(&mut alerts, alert) {
                self.dropped_alerts.fetch_add(1, Ordering::Relaxed);
            },
            Err(e) => error!("Could not acquire alerts table mutex: {}", e)
        }
    }

    pub fn register_beacon_frame(&mut self, beacon: Dot11BeaconFrame) {
        match self.channel_switches.lock() {
            Ok(mut channel_switches) => channel_switches.register_beacon(
                &beacon.transmitter,
                beacon.header.frequency,
                beacon.header.antenna_signal,
                beacon.timestamp,
                beacon.tagged_parameters.channel_switch.as_ref(),
                beacon.tagged_parameters.current_frequency,
                beacon.header.captured_at
            ),
            Err(e) => error!("Could not acquire channel switch table mutex: {}", e)
        }

        self.register_sender(&beacon.transmitter, beacon.timestamp, &beacon.header);

        self.register_advertisement(
            FrameSubType::Beacon,
            beacon.length,
            beacon.header,
            beacon.transmitter,
            beacon.tagged_parameters,
            beacon.security,
            beacon.has_wps,
            beacon.fingerprint,
            beacon.fingerprint_parameters,
            beacon.capabilities,
            None
        );
    }

    pub fn register_probe_response_frame(&mut self, proberesp: Dot11ProbeResponseFrame) {
        if let Some(announcement) = &proberesp.tagged_parameters.channel_switch {
            match self.channel_switches.lock() {
                Ok(mut channel_switches) => channel_switches.register_frame(
                    &proberesp.transmitter,
                    ChannelSwitchFrameType::ProbeResponse,
                    proberesp.header.frequency,
                    proberesp.header.antenna_signal,
                    announcement,
                    proberesp.header.captured_at
                ),
                Err(e) => error!("Could not acquire channel switch table mutex: {}", e)
            }
        }

        self.register_sender(&proberesp.transmitter, proberesp.timestamp, &proberesp.header);

        self.register_advertisement(
            FrameSubType::ProbeResponse,
            proberesp.length,
            proberesp.header,
            proberesp.transmitter,
            proberesp.tagged_parameters,
            proberesp.security,
            proberesp.has_wps,
            proberesp.fingerprint,
            proberesp.fingerprint_parameters,
            proberesp.capabilities,
            Some(proberesp.destination)
        );
    }

    pub fn set_hop_cycle(&self, cycle: Duration) {
        match self.senders.lock() {
            Ok(mut senders) => senders.set_hop_cycle(i64::try_from(cycle.as_micros()).unwrap_or(i64::MAX)),
            Err(e) => error!("Could not acquire senders mutex: {}", e)
        }
    }

    fn register_sender(&self, transmitter: &str, timestamp: u64, header: &RadiotapHeader) {
        match self.senders.lock() {
            Ok(mut senders) => senders.register(
                transmitter, sender_clock_micros(header.captured_at), timestamp, header.antenna_signal
            ),
            Err(e) => error!("Could not acquire senders mutex: {}", e)
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn register_advertisement(&mut self,
                              frame_type: FrameSubType,
                              length: usize,
                              header: RadiotapHeader,
                              transmitter: String,
                              tagged_parameters: TaggedParameters,
                              security: Vec<SecurityInformation>,
                              has_wps: bool,
                              fingerprint: String,
                              fingerprint_parameters: FingerprintParameters,
                              capabilities: Dot11Capabilities,
                              destination: Option<String>
    ) {
        let fingerprint_frame_type = fingerprint_frame_type(&frame_type);
        let parameters_fingerprint = fingerprint.clone();
        let mut fingerprint_accepted = true;

        let signal_strength: i8 = header.antenna_signal.unwrap_or(0);
        let declared_frequency = sent_on(header.frequency, tagged_parameters.current_frequency);

        let is_established_name = match tagged_parameters.ssid.as_deref().and_then(countable_name) {
            Some(name) => match self.advertised_names.lock() {
                Ok(mut names) => names.register(&transmitter, &name, header.captured_at),
                Err(e) => {
                    error!("Could not acquire advertised names mutex: {}", e);
                    false
                }
            },
            None => false
        };

        match self.bssids.lock() {
            Ok(mut bssids) => {
                match bssids.get_mut(&transmitter) {
                    Some(bssid) => {
                        fingerprint_accepted = bssid.accepts_fingerprint(&fingerprint);
                        if !fingerprint_accepted {
                            self.dropped_fingerprints.fetch_add(1, Ordering::Relaxed);
                        }

                        // Update existing SSIDs of BSSID.
                        match tagged_parameters.ssid {
                            Some(ssid) => {
                                let has_place = bssid.advertised_networks.len() < MAX_NETWORKS_PER_BSSID
                                    || is_established_name;

                                // Has this BSSID advertised this SSID before?
                                match bssid.advertised_networks.get_mut(&ssid) {
                                    Some(ssid) => {
                                        for sec in security {
                                            if !ssid.security.contains(&sec) {
                                                ssid.security.push(sec);
                                            }
                                        }

                                        if !ssid.wps.contains(&has_wps) {
                                            ssid.wps.push(has_wps);
                                        }

                                        if fingerprint_accepted && !ssid.fingerprints.contains(&fingerprint) {
                                            ssid.fingerprints.push(fingerprint.clone());
                                        }

                                        if let Some(rates) = &tagged_parameters.supported_rates {
                                            Self::update_existing_ssid_rates(ssid, rates);
                                        }

                                        if let Some(rates) = &tagged_parameters.extended_supported_rates {
                                            Self::update_existing_ssid_rates(ssid, rates);
                                        }

                                        if !ssid.infrastructure_types.contains(&capabilities.infrastructure_type) {
                                            ssid.infrastructure_types.push(capabilities.infrastructure_type);
                                        }

                                        Self::update_existing_channel_statistics(
                                            FrameSubType::Beacon, header.frequency, length, ssid
                                        );

                                        if let Some(frequency) = declared_frequency {
                                            if !ssid.register_declared_frequency(frequency) {
                                                self.dropped_declared_frequencies.fetch_add(1, Ordering::Relaxed);
                                            }
                                        }

                                        ssid.register_country_code(
                                            &tagged_parameters.country_information,
                                            tagged_parameters.elements_at_usual_offset
                                        );

                                        if let Some(freq) = &header.frequency {
                                            match ssid.signal_strengths.get_mut(freq) {
                                                Some(ss) => ss.push(signal_strength),
                                                None => {
                                                    ssid.signal_strengths.insert(*freq, vec![signal_strength]);
                                                },
                                            }
                                        }

                                        match frame_type {
                                            FrameSubType::Beacon => ssid.beacon_advertisements += 1,
                                            FrameSubType::ProbeResponse => ssid.proberesp_advertisements += 1,
                                            _ => {}
                                        };

                                        ssid.register_destination(&frame_type, destination.as_deref());
                                    }
                                    None if !has_place => {
                                        bssid.dropped_ssid_frames += 1;
                                        self.dropped_ssid_frames.fetch_add(1, Ordering::Relaxed);
                                    }
                                    None => {
                                        // Insert new SSID.
                                        let (beacon_advertisements, proberesp_advertisements) =
                                            match frame_type {
                                                FrameSubType::Beacon => (1,0),
                                                FrameSubType::ProbeResponse => (0,1),
                                                _ => (0,0)
                                            };

                                        let mut network = AdvertisedNetwork {
                                            security,
                                            fingerprints: if fingerprint_accepted { vec![fingerprint.clone()] } else { vec![] },
                                            beacon_advertisements,
                                            proberesp_advertisements,
                                            rates: Self::build_initial_ssid_rates(
                                                &tagged_parameters.supported_rates,
                                                &tagged_parameters.extended_supported_rates
                                            ),
                                            wps: vec![has_wps],
                                            signal_strengths: Self::build_initial_signal_strengths(&header.frequency, signal_strength),
                                            infrastructure_types: vec![capabilities.infrastructure_type],
                                            channel_statistics: Self::build_initial_channel_statistics(
                                                FrameSubType::Beacon, &header.frequency, length
                                            ),
                                            declared_frequencies: declared_frequency.into_iter()
                                                .map(|frequency| (frequency, 1))
                                                .collect(),
                                            proberesp_destinations: HashMap::new(),
                                            country_codes: HashMap::new(),
                                            frames_without_country_code: 0
                                        };
                                        network.register_destination(&frame_type, destination.as_deref());
                                        network.register_country_code(
                                            &tagged_parameters.country_information,
                                            tagged_parameters.elements_at_usual_offset
                                        );

                                        bssid.advertised_networks.insert(ssid, network);
                                    }
                                }
                            }
                            None => {
                                // No SSID.
                                bssid.hidden_ssid_frames += 1;

                                let counted = bssid.hidden_network.get_or_insert_with(AdvertisedNetwork::default)
                                    .register_frame(AdvertisementFrame {
                                        frame_type,
                                        destination: destination.as_deref(),
                                        length,
                                        frequency: header.frequency,
                                        signal_strength,
                                        declared_frequency,
                                        tagged_parameters: &tagged_parameters,
                                        security,
                                        has_wps,
                                        fingerprint: &fingerprint,
                                        fingerprint_accepted,
                                        infrastructure_type: capabilities.infrastructure_type
                                    });

                                if !counted {
                                    self.dropped_declared_frequencies.fetch_add(1, Ordering::Relaxed);
                                }
                            }
                        }

                        // Update BSSID.
                        if fingerprint_accepted {
                            bssid.register_fingerprint(fingerprint, fingerprint_frame_type);
                        }
                        bssid.signal_strengths.push(signal_strength);
                    }
                    None => {
                        // BSSID not yet in table.
                        let (beacon_advertisements, proberesp_advertisements) =
                            match frame_type {
                                FrameSubType::Beacon => (1,0),
                                FrameSubType::ProbeResponse => (0,1),
                                _ => (0,0)
                            };

                        let (advertised_networks, hidden_network) = match tagged_parameters.ssid {
                            Some(ssid) => {
                                let mut network = AdvertisedNetwork {
                                    security,
                                    fingerprints: vec![fingerprint.clone()],
                                    beacon_advertisements,
                                    proberesp_advertisements,
                                    rates: Self::build_initial_ssid_rates(
                                        &tagged_parameters.supported_rates,
                                        &tagged_parameters.extended_supported_rates
                                    ),
                                    wps: vec![has_wps],
                                    signal_strengths: Self::build_initial_signal_strengths(
                                        &header.frequency, signal_strength
                                    ),
                                    infrastructure_types: vec![capabilities.infrastructure_type],
                                    channel_statistics: Self::build_initial_channel_statistics(
                                        FrameSubType::Beacon, &header.frequency, length
                                    ),
                                    declared_frequencies: declared_frequency.into_iter()
                                        .map(|frequency| (frequency, 1))
                                        .collect(),
                                    proberesp_destinations: HashMap::new(),
                                    country_codes: HashMap::new(),
                                    frames_without_country_code: 0
                                };
                                network.register_destination(&frame_type, destination.as_deref());
                                network.register_country_code(
                                    &tagged_parameters.country_information,
                                    tagged_parameters.elements_at_usual_offset
                                );

                                (HashMap::from([(ssid, network)]), None)
                            },
                            None => {
                                let mut network = AdvertisedNetwork::default();
                                network.register_frame(AdvertisementFrame {
                                    frame_type,
                                    destination: destination.as_deref(),
                                    length,
                                    frequency: header.frequency,
                                    signal_strength,
                                    declared_frequency,
                                    tagged_parameters: &tagged_parameters,
                                    security,
                                    has_wps,
                                    fingerprint: &fingerprint,
                                    fingerprint_accepted,
                                    infrastructure_type: capabilities.infrastructure_type
                                });

                                (HashMap::new(), Some(network))
                            }
                        };

                        bssids.insert(
                            transmitter,
                            Bssid {
                                advertised_networks,
                                hidden_ssid_frames: if hidden_network.is_some() { 1 } else { 0 },
                                dropped_ssid_frames: 0,
                                hidden_network,
                                clients: HashMap::new(),
                                signal_strengths: vec![signal_strength],
                                fingerprint_frame_types: vec![fingerprint_frame_type],
                                fingerprints: vec![fingerprint]
                            },
                        );
                    }
                };
            }
            Err(e) => error!("Could not acquire BSSIDs table mutex: {}", e),
        }

        // Not for a fingerprint that is not reported, and not while the table of BSSIDs is locked.
        if fingerprint_accepted {
            self.register_fingerprint_parameters(&parameters_fingerprint, fingerprint_parameters);
        }
    }

    fn register_fingerprint_parameters(&self, fingerprint: &str, parameters: FingerprintParameters) {
        match self.fingerprint_parameters.lock() {
            Ok(mut known) => {
                if known.contains_key(fingerprint) {
                    return;
                }

                if known.len() >= MAX_FINGERPRINT_PARAMETER_SETS || parameters.size() > MAX_FINGERPRINT_PARAMETERS_SIZE {
                    self.dropped_fingerprint_parameters.fetch_add(1, Ordering::Relaxed);
                    return;
                }

                known.insert(fingerprint.to_string(), parameters);
            },
            Err(e) => error!("Could not acquire fingerprint parameters table mutex: {}", e)
        }
    }

    pub fn register_probe_request_frame(&self, frame: Dot11ProbeRequestFrame) {
        let signal_strength: i8 = frame.header.antenna_signal.unwrap_or(0);
        let frequency_signal = match (frame.header.frequency, frame.header.antenna_signal) {
            (Some(frequency), Some(signal_strength)) => Some((frequency, signal_strength)),
            _ => None
        };

        match self.clients.lock() {
            Ok(mut clients) => {
                match clients.get_mut(&frame.transmitter) {
                    Some(client) => {
                        // Update existing client.
                        match frame.ssid {
                            Some(ssid) => {
                                // Specific/SSID request.
                                match client.probe_request_ssids.get_mut(&ssid) {
                                    None => {
                                        // First time this client is seeing this SSID.
                                        client.probe_request_ssids.insert(ssid, 1);
                                    }
                                    Some(count) => {
                                        // Client has previously seen this SSID.
                                        *count += 1;
                                    }
                                }
                            },
                            None => {
                                // Wildcard request.
                                client.wildcard_probe_requests += 1;
                            }
                        }

                        // Update signal strength
                        client.signal_strengths.push(signal_strength);
                        if let Some((frequency, signal_strength)) = frequency_signal {
                            client.signal_by_frequency.register(frequency, signal_strength);
                        }
                    },
                    None => {
                        // First time we are seeing this client.
                        let (probe_request_ssids, wildcard_probe_requests) = match frame.ssid {
                            Some(ssid) => {
                                let mut ssids = HashMap::new();
                                ssids.insert(ssid, 1);
                                (ssids, 0)
                            },
                            None => (HashMap::new(), 1),
                        };

                        let mut signal_by_frequency = ClientSignalStrengths::default();
                        if let Some((frequency, signal_strength)) = frequency_signal {
                            signal_by_frequency.register(frequency, signal_strength);
                        }

                        clients.insert(
                            frame.transmitter,
                            Client {
                                probe_request_ssids,
                                wildcard_probe_requests,
                                signal_strengths: vec![signal_strength],
                                signal_by_frequency
                            }
                        );
                    }
                }
            },
            Err(e) => error!("Could not acquire clients table mutex: {}", e)
        }
    }

    pub fn register_data_frame(&self, frame: Dot11DataFrame) {
        let sent_by_client = frame.ds.direction == Dot11DataFrameDirection::Leaving;
        let signal_strength = match (sent_by_client, frame.header.frequency, frame.header.antenna_signal) {
            (true, Some(frequency), Some(signal_strength)) => Some((frequency, signal_strength)),
            _ => None
        };

        let (sta, tx_frames, tx_bytes, rx_frames, rx_bytes) = match frame.ds.direction {
            Dot11DataFrameDirection::Entering => {
                (frame.ds.destination, 0, 0, 1, frame.length)
            },
            Dot11DataFrameDirection::Leaving => {
                (frame.ds.source, 1, frame.length, 0, 0)
            },
            Dot11DataFrameDirection::NotLeavingOrAdHoc |
            Dot11DataFrameDirection::WDS => return
        };

        if frame.ds.direction == Dot11DataFrameDirection::Entering && sta == "FF:FF:FF:FF:FF:FF" {
            // Ignore entering frames with wildcard destination.
            return
        }

        if is_mac_address_multicast(&sta) {
            // Not interested in multicast frames.
            return
        }

        match self.bssids.lock() {
            Ok(mut bssids) => {
                if let Some(bssid) = bssids.get_mut(&frame.ds.bssid) {
                    match bssid.clients.get_mut(&sta) {
                        Some(client) => {
                            // Update existing client.
                            client.tx_frames += tx_frames;
                            client.tx_bytes += tx_bytes as u128;
                            client.rx_frames += rx_frames;
                            client.rx_bytes += rx_bytes as u128;

                            if let Some((frequency, signal_strength)) = signal_strength {
                                client.signal_strengths.register(frequency, signal_strength);
                            }
                        },
                        None => {
                            // First time seeing this client.
                            let mut signal_strengths = ClientSignalStrengths::default();
                            if let Some((frequency, signal_strength)) = signal_strength {
                                signal_strengths.register(frequency, signal_strength);
                            }

                            bssid.clients.insert(sta, Dot11ClientStatistics {
                                tx_frames,
                                tx_bytes: tx_bytes as u128,
                                rx_frames,
                                rx_bytes: rx_bytes as u128,
                                signal_strengths
                            });
                        },
                    }
                }
            },
            Err(e) => error!("Could not acquire BSSIDs table mutex: {}", e),
        }
    }

    pub fn register_deauthentication_frame(&self, frame: Dot11DeauthenticationFrame) {
        self.register_disco_frame(
            DiscoType::Deauthentication,
            frame.transmitter,
            frame.destination,
            frame.bssid,
            &frame.details,
            &frame.header
        );
    }

    pub fn register_disassociation_frame(&self, frame: Dot11DisassociationFrame) {
        self.register_disco_frame(
            DiscoType::Disassociation,
            frame.transmitter,
            frame.destination,
            frame.bssid,
            &frame.details,
            &frame.header
        );
    }

    // Counts every action frame, so the metrics show if a capture delivers them at all.
    pub fn register_action_frame(&self, channel_switch: Option<Dot11ChannelSwitchActionFrame>) {
        match self.channel_switches.lock() {
            Ok(mut channel_switches) => {
                channel_switches.action_frames += 1;

                if let Some(frame) = channel_switch {
                    channel_switches.register_frame(
                        &frame.bssid,
                        ChannelSwitchFrameType::Action,
                        frame.header.frequency,
                        frame.header.antenna_signal,
                        &frame.announcement,
                        frame.header.captured_at
                    );
                }
            },
            Err(e) => error!("Could not acquire channel switch table mutex: {}", e)
        }
    }

    fn register_disco_frame(&self,
                            disco_type: DiscoType,
                            transmitter: String,
                            receiver: String,
                            bssid: String,
                            details: &DisconnectionFrameDetails,
                            header: &RadiotapHeader) {
        let is_known_access_point = self.knows_access_point(&bssid);

        match self.disco.lock() {
            Ok(mut disco) => {
                disco.register(disco_type, transmitter, receiver, bssid, details, header, is_known_access_point)
            },
            Err(e) => error!("Could not acquire disco table: {}", e)
        }
    }

    pub fn register_connection_frame(&self, frame: Dot11ConnectionFrame) {
        let is_known_access_point = self.knows_access_point(&frame.bssid);

        match self.connection_frames.lock() {
            Ok(mut connection_frames) => connection_frames.register(frame, is_known_access_point),
            Err(e) => error!("Could not acquire connection frames table mutex: {}", e)
        }
    }

    /*
     * An access point counts as known once it has been sending beacons for a while. One beacon is not enough: it
     * could be sent right before the frames it is meant to make room for.
     */
    fn knows_access_point(&self, bssid: &str) -> bool {
        match self.channel_switches.lock() {
            Ok(channel_switches) => channel_switches.has_beaconed_for(bssid, KNOWN_ACCESS_POINT_MINIMUM_AGE),
            Err(e) => {
                error!("Could not acquire channel switch table mutex: {}", e);
                false
            }
        }
    }

    pub fn build_initial_channel_statistics(frame_subtype: FrameSubType, frequency: &Option<u16>, frame_length: usize) 
            -> HashMap<u16, HashMap<FrameSubType, Dot11ChannelStatistics>> {
        let mut channel_statistics = HashMap::new();
        if let Some(freq) = frequency {
            let mut stats = HashMap::new();
            stats.insert(
                frame_subtype,
                Dot11ChannelStatistics {
                    frames: 1,
                    bytes: frame_length as u128
                }
            );

            channel_statistics.insert(*freq, stats);
        }

        channel_statistics
    }

    pub fn update_existing_channel_statistics(frame_subtype: FrameSubType, frequency: Option<u16>, frame_length: usize,
            ssid: &mut AdvertisedNetwork) {
        if let Some(freq) = frequency {
            match ssid.channel_statistics.get_mut(&freq) {
                Some(types) => {
                    match types.get_mut(&frame_subtype) {
                        Some(stats) => {
                            // Add frame to stats.
                            stats.frames += 1;
                            stats.bytes += frame_length as u128;
                        },
                        None => {
                            // First frame of this subtype on this frequency.
                            types.insert(frame_subtype, Dot11ChannelStatistics {
                                frames: 1,
                                bytes: frame_length as u128
                            });
                        }
                    }
                },
                None => {
                    // First frame for this frequency. 
                    let mut stats = HashMap::new();
                    stats.insert(frame_subtype, Dot11ChannelStatistics {
                        frames: 1,
                        bytes: frame_length as u128
                    });
                    ssid.channel_statistics.insert(freq, stats);
                }
            }
        }
    }

    pub fn build_initial_ssid_rates(rates: &Option<Vec<f32>>, extended_rates: &Option<Vec<f32>>) -> Vec<f32> {
        let mut result = Vec::new();
        if let Some(rates) = rates {
            for rate in rates {
                result.push(*rate)
            }
        }

        if let Some(rates) = extended_rates {
            for rate in rates {
                result.push(*rate)
            }
        }

        result
    }

    pub fn update_existing_ssid_rates(ssid: &mut AdvertisedNetwork, rates: &Vec<f32>) {
        for rate in rates {
            if !ssid.rates.contains(rate) {
                ssid.rates.push(*rate);
            }
        }
    }

    pub fn build_initial_signal_strengths(channel: &Option<u16>, signal_strength: i8) -> HashMap<u16, Vec<i8>> {
        let mut map = HashMap::new();

        match channel {
            Some(channel) => map.insert(*channel, vec![signal_strength]),
            None => return map,
        };

        map
    }

    pub fn process_report(&self) {
        // Generate JSON.
        let report = match serde_json::to_string(&self.generate_report()) {
            Ok(report) => report,
            Err(e) => {
                error!("Could not serialize 802.11 report: {}", e);
                return;
            }
        };

        // Send report.
        self.reports.submit("dot11/summary", report);

        self.end_report();
    }

    fn end_report(&self) {
        clear_mutex_hashmap(&self.bssids);
        clear_mutex_hashmap(&self.clients);
        let fingerprint_parameter_sets = match self.fingerprint_parameters.lock() {
            Ok(sets) => sets.len(),
            Err(_) => 0
        };
        clear_mutex_hashmap(&self.fingerprint_parameters);
        match self.metrics.lock() {
            Ok(mut metrics) => {
                metrics.set_gauge("tables.dot11.fingerprint_parameters.size", fingerprint_parameter_sets as i128);
                metrics.set_gauge(
                    "tables.dot11.bssids.fingerprints.dropped_frames",
                    self.dropped_fingerprints.swap(0, Ordering::Relaxed) as i128
                );
                metrics.set_gauge(
                    "tables.dot11.bssids.declared_frequencies.dropped",
                    self.dropped_declared_frequencies.swap(0, Ordering::Relaxed) as i128
                );
                metrics.set_gauge(
                    "tables.dot11.fingerprint_parameters.dropped_frames",
                    self.dropped_fingerprint_parameters.swap(0, Ordering::Relaxed) as i128
                );
                metrics.set_gauge(
                    "tables.dot11.bssids.dropped_ssid_frames",
                    self.dropped_ssid_frames.swap(0, Ordering::Relaxed) as i128
                );
                metrics.set_gauge(
                    "tables.dot11.alerts.dropped",
                    self.dropped_alerts.swap(0, Ordering::Relaxed) as i128
                );
            },
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }
        match self.advertised_names.lock() {
            Ok(mut names) => {
                match self.metrics.lock() {
                    Ok(mut metrics) => {
                        metrics.set_gauge("tables.dot11.advertised_names.size", names.len() as i128);
                        metrics.set_gauge("tables.dot11.advertised_names.rejected", names.rejected as i128);
                    },
                    Err(e) => error!("Could not acquire metrics mutex: {}", e)
                }

                names.rejected = 0;
                names.end_report(Instant::now());
            },
            Err(e) => error!("Could not acquire advertised names mutex: {}", e)
        }
        match self.senders.lock() {
            Ok(mut senders) => {
                match self.metrics.lock() {
                    Ok(mut metrics) => {
                        metrics.set_gauge("tables.dot11.senders.size", senders.len() as i128);
                        metrics.set_gauge("tables.dot11.senders.rejected", senders.rejected as i128);
                    },
                    Err(e) => error!("Could not acquire metrics mutex: {}", e)
                }

                senders.rejected = 0;
                senders.end_report(sender_clock_micros(Instant::now()));
            },
            Err(e) => error!("Could not acquire senders mutex: {}", e)
        }
        match self.disco.lock() {
            Ok(mut disco) => {
                match self.metrics.lock() {
                    Ok(mut metrics) => {
                        metrics.set_gauge("tables.dot11.disco.frames.size", disco.table.entries.len() as i128);
                        metrics.set_gauge("tables.dot11.disco.frames.dropped", disco.table.dropped_frames as i128);
                        metrics.set_gauge("tables.dot11.disco.frames.overflow", disco.table.overflow.len() as i128);
                    },
                    Err(e) => error!("Could not acquire metrics mutex: {}", e)
                }

                disco.clear();
            },
            Err(e) => error!("Could not acquire disco table mutex: {}", e)
        }

        match self.connection_frames.lock() {
            Ok(mut connection_frames) => {
                match self.metrics.lock() {
                    Ok(mut metrics) => {
                        metrics.set_gauge(
                            "tables.dot11.connection_frames.size", connection_frames.table.entries.len() as i128
                        );
                        metrics.set_gauge(
                            "tables.dot11.connection_frames.dropped", connection_frames.table.dropped_frames as i128
                        );
                        metrics.set_gauge(
                            "tables.dot11.connection_frames.overflow", connection_frames.table.overflow.len() as i128
                        );
                    },
                    Err(e) => error!("Could not acquire metrics mutex: {}", e)
                }

                connection_frames.clear();
            },
            Err(e) => error!("Could not acquire connection frames table mutex: {}", e)
        }

        match self.channel_switches.lock() {
            Ok(mut channel_switches) => {
                match self.metrics.lock() {
                    Ok(mut metrics) => {
                        metrics.set_gauge(
                            "tables.dot11.channel_switches.size", channel_switches.entries.len() as i128
                        );
                        metrics.set_gauge(
                            "tables.dot11.channel_switches.dropped", channel_switches.dropped_frames as i128
                        );
                        metrics.set_gauge(
                            "tables.dot11.channel_switches.action_frames", channel_switches.action_frames as i128
                        );
                        metrics.set_gauge(
                            "tables.dot11.channel_switches.beacon_states.size",
                            channel_switches.beacon_state_count() as i128
                        );
                        metrics.set_gauge(
                            "tables.dot11.channel_switches.declared_frequencies.dropped",
                            channel_switches.dropped_declared_frequencies as i128
                        );
                        metrics.set_gauge(
                            "tables.dot11.channel_switches.beacon_states.rejected",
                            channel_switches.rejected_beacon_states as i128
                        );
                    },
                    Err(e) => error!("Could not acquire metrics mutex: {}", e)
                }

                channel_switches.end_report(Instant::now());
            },
            Err(e) => error!("Could not acquire channel switch table mutex: {}", e)
        }

        clear_mutex_vector(&self.alerts);
    }

    fn generate_report(&self) -> Dot11TableReport {
        let mut bssid_report: HashMap<String, BssidReport> = HashMap::new();

        let mut declared_frequencies = match self.channel_switches.lock() {
            Ok(channel_switches) => channel_switches.declared_frequencies(),
            Err(e) => {
                error!("Could not acquire channel switch table mutex: {}", e);
                HashMap::new()
            }
        };

        let advertised_names = match self.advertised_names.lock() {
            Ok(names) => Some(names),
            Err(e) => {
                error!("Could not acquire advertised names mutex: {}", e);
                None
            }
        };
        let recent_at = Instant::now();

        let mut senders = match self.senders.lock() {
            Ok(senders) => Some(senders),
            Err(e) => {
                error!("Could not acquire senders mutex: {}", e);
                None
            }
        };

        match self.bssids.lock() {
            Ok(bssids) => for (bssid, info) in &*bssids {
                let mut advertised_networks: HashMap<String, AdvertisedNetworkReport> =
                    HashMap::new();
                for (ssid, netinfo) in &info.advertised_networks {
                    advertised_networks.insert(ssid.clone(), advertised_network_report(netinfo));
                }

                let mut clients = HashMap::new();
                for (sta, stats) in &info.clients {
                    clients.insert(sta.clone(), Dot11ClientStatisticsReport {
                        tx_frames: stats.tx_frames,
                        tx_bytes: stats.tx_bytes,
                        rx_frames: stats.rx_frames,
                        rx_bytes: stats.rx_bytes,
                        signal_strength: stats.signal_strengths.total(),
                        signal_by_frequency: stats.signal_strengths.by_frequency()
                    });
                }

                bssid_report.insert(
                    bssid.clone(),
                    BssidReport {
                        advertised_networks,
                        clients,
                        hidden_ssid_frames: info.hidden_ssid_frames,
                        recent_ssids: advertised_names.as_ref()
                            .and_then(|names| names.recent(bssid, recent_at))
                            .unwrap_or(0)
                            .max(info.advertised_networks.keys()
                                .filter_map(|name| countable_name(name))
                                .collect::<HashSet<String>>()
                                .len())
                            .min(MAX_REMEMBERED_NAMES) as u32,
                        dropped_ssid_frames: info.dropped_ssid_frames,
                        hidden_network: info.hidden_network.as_ref().map(advertised_network_report),
                        signal_strength: calculate_1d_signal_strength_report(
                            &info.signal_strengths,
                        ),
                        fingerprints: info.fingerprints.clone(),
                        fingerprint_frame_types: info.fingerprint_frame_types.clone(),
                        declared_frequencies: declared_frequencies.remove(bssid).unwrap_or_default(),
                        senders: senders.as_mut()
                            .map(|senders| senders.take_report(bssid, sender_clock_micros(recent_at)))
                            .unwrap_or_default()
                            .into_iter()
                            .map(|sender| BssidSenderReport {
                                started_age_ms: sender.started_age_micros.map(|age| age / 1000),
                                fixed_timestamp: sender.fixed_timestamp,
                                frames: sender.frames,
                                signal_strength: sender.signal_strength
                            })
                            .collect()
                    },
                );
            },
            Err(e) => error!("Could not acquire BSSIDs table mutex: {}", e),
        }

        let mut clients_report: HashMap<String, Dot11ClientReport> = HashMap::new();
        match self.clients.lock() {
            Ok(clients) => {
                for (client, info) in &*clients {
                    clients_report.insert(
                        client.clone(),
                        Dot11ClientReport {
                            probe_request_ssids: info.probe_request_ssids.clone(),
                            wildcard_probe_requests: info.wildcard_probe_requests,
                            signal_strength: calculate_1d_signal_strength_report(
                                &info.signal_strengths
                            ),
                            signal_by_frequency: info.signal_by_frequency.by_frequency()
                        }
                    );
                }
            },
            Err(e) => error!("Could not acquire BSSIDs table mutex: {}", e),
        }

        // One instant for both, so that the frame ages of a report compare.
        let now = Instant::now();

        let disco_report = match self.disco.lock() {
            Ok(disco) => disco.to_report(now),
            Err(e) => {
                error!("Could not acquire disco table mutex: {}", e);
                Dot11DiscoReport { frames: Vec::new(), overflow: Vec::new() }
            }
        };

        let (connection_frames_report, connection_frame_overflow_report) = match self.connection_frames.lock() {
            Ok(connection_frames) => (connection_frames.to_report(now), connection_frames.overflow_report(now)),
            Err(e) => {
                error!("Could not acquire connection frames table mutex: {}", e);
                (Vec::new(), Vec::new())
            }
        };

        let channel_switches_report = match self.channel_switches.lock() {
            Ok(channel_switches) => channel_switches.to_report(),
            Err(e) => {
                error!("Could not acquire channel switch table mutex: {}", e);
                Vec::new()
            }
        };

        let mut alerts_report: Vec<Dot11AlertReport> = Vec::new();
        match self.alerts.lock() {
            Ok(alerts) => {
                for alert in &*alerts {
                    alerts_report.push(
                        Dot11AlertReport {
                            alert_type: alert.alert_type.clone(),
                            signal_strength: alert.signal_strength,
                            attributes: alert.attributes.clone()
                        }
                    );
                }
            },
            Err(e) => error!("Could not acquire alerts table mutex: {}", e),
        }

        let fingerprint_parameters_report = match self.fingerprint_parameters.lock() {
            Ok(parameters) => parameters.iter()
                .map(|(fingerprint, parameters)| (fingerprint.clone(), fingerprint_parameters_report(parameters)))
                .collect(),
            Err(e) => {
                error!("Could not acquire fingerprint parameters table mutex: {}", e);
                HashMap::new()
            }
        };

        Dot11TableReport {
            bssids: bssid_report,
            fingerprint_parameters: fingerprint_parameters_report,
            clients: clients_report,
            disco: disco_report,
            connection_frames: connection_frames_report,
            connection_frame_overflow: connection_frame_overflow_report,
            channel_switches: channel_switches_report,
            alerts: alerts_report
        }
    }
}

fn fingerprint_parameters_report(parameters: &FingerprintParameters) -> HashMap<&'static str, String> {
    parameters.values().into_iter()
        .map(|(name, value)| (name, to_hex(value)))
        .collect()
}

// yo this all below here needs some serious refactoring and dedup lmao

fn calculate_signal_strength_report(signal_strengths: &HashMap<u16, Vec<i8>>) -> SignalStrengthReport {
    let mut sum: i128 = 0;
    let mut min = 0;
    let mut max = -100;
    let mut count = 0;

    for channel in signal_strengths.values() {
        for ss in channel {
            count += 1;
            sum += *ss as i128;

            if ss > &max {
                max = *ss;
            }

            if ss < &min {
                min = *ss;
            }
        }
    }

    
    let average = if count > 0 { (sum / count) as f32 } else { 0.0 };

    SignalStrengthReport {
        min,
        max,
        average,
    }
}

fn calculate_1d_signal_strength_report(signal_strengths: &Vec<i8>) -> SignalStrengthReport {
    let mut sum: i128 = 0;
    let mut min = 0;
    let mut max = -100;
    for ss in signal_strengths {
        sum += *ss as i128;

        if ss > &max {
            max = *ss;
        }

        if ss < &min {
            min = *ss;
        }
    }

    let count = signal_strengths.len() as i128;
    let average = (sum / count) as f32;

    SignalStrengthReport {
        min,
        max,
        average,
    }
}

fn advertised_network_report(netinfo: &AdvertisedNetwork) -> AdvertisedNetworkReport {
    let mut netsec_report: Vec<SecurityInformationReport> = Vec::new();

    for netsecinfo in &netinfo.security {
        let mut protocols: Vec<String> = Vec::new();
        for protocol in &netsecinfo.protocols {
            protocols.push(protocol.to_string());
        }

        let suites: Dot11CipherSuites = match &netsecinfo.suites {
            Some(suite) => {
                let mut pairwise_ciphers: Vec<String> = Vec::new();
                for cipher in &suite.pairwise_ciphers {
                    pairwise_ciphers.push(cipher.to_string());
                }

                let mut key_management_modes: Vec<String> = Vec::new();
                for mode in &suite.key_management_modes {
                    key_management_modes.push(mode.to_string());
                }

                Dot11CipherSuites {
                    group_cipher: suite.group_cipher.to_string(),
                    pairwise_ciphers,
                    key_management_modes
                }
            },
            None => Dot11CipherSuites {
                group_cipher: "".to_string(),
                pairwise_ciphers: Vec::new(),
                key_management_modes: Vec::new(),
            },
        };

        let pmf = match netsecinfo.pmf {
            PmfMode::Required => PmfReport::Required,
            PmfMode::Optional => PmfReport::Optional,
            PmfMode::Disabled => PmfReport::Disabled,
            PmfMode::Unavailable => PmfReport::Unavailable
        };

        netsec_report.push(SecurityInformationReport {
            protocols,
            suites,
            pmf,
            operating_channel_validation: netsecinfo.operating_channel_validation,
            beacon_protection: netsecinfo.beacon_protection
        });
    }

    let mut channel_statistics = HashMap::new();
    for (frequency, frame_types) in &netinfo.channel_statistics {
        let mut frame_type_summary = HashMap::new();
        for (frame_type, stats) in frame_types {
            frame_type_summary.insert(
                frame_type.to_string().to_lowercase(),
                Dot11ChannelStatisticsReport {
                    frames: stats.frames,
                    bytes: stats.bytes
                });
        }

        channel_statistics.insert(*frequency, frame_type_summary);
    }

    let mut infrastructure_types: Vec<String> = Vec::new();
    for t in &netinfo.infrastructure_types {
        infrastructure_types.push(t.to_string());
    }

    AdvertisedNetworkReport {
        security: netsec_report,
        fingerprints: netinfo.fingerprints.clone(),
        beacon_advertisements: netinfo.beacon_advertisements,
        proberesp_advertisements: netinfo.proberesp_advertisements,
        rates: netinfo.rates.clone(),
        wps: netinfo.wps.clone(),
        signal_strength: calculate_signal_strength_report(
            &netinfo.signal_strengths,
        ),
        signal_histogram: calculate_signal_histogram(&netinfo.signal_strengths),
        infrastructure_types,
        channel_statistics,
        declared_frequencies: netinfo.declared_frequencies.clone(),
        proberesp_destinations: netinfo.proberesp_destinations.clone(),
        country_codes: netinfo.country_codes.clone(),
        frames_without_country_code: netinfo.frames_without_country_code
    }
}

fn calculate_signal_histogram(signal_strengths: &HashMap<u16, Vec<i8>>) -> HashMap<u16, HashMap<i8, u128>> {
    let mut histograms: HashMap<u16, HashMap<i8, u128>> = HashMap::new();

    for (channel, signals) in signal_strengths {
        match histograms.get_mut(channel) {
            Some(channel) => {
                // Update existing channel.
                for signal in signals {
                    match channel.get_mut(signal) {
                        Some(existing) => { *existing += 1; },
                        None => { channel.insert(*signal, 1); }
                    }
                }
            },
            None => {
                // First time channel.
                let mut histogram: HashMap<i8, u128> = HashMap::new();
                for signal in signals {
                    match histogram.get_mut(signal) {
                        Some(existing) => { *existing += 1; },
                        None => { histogram.insert(*signal, 1); }
                    }
                }
                histograms.insert(*channel, histogram);
            },
        }
    }

    histograms
}

#[cfg(test)]
mod advertised_network_tests {
    use std::collections::HashMap;

    use crate::wireless::dot11::frames::{CountryInformation, RegulatoryEnvironment};

    use super::{AdvertisedNetwork, MAX_COUNTRY_CODES_PER_NETWORK, MAX_DECLARED_FREQUENCIES_PER_NETWORK};

    fn network() -> AdvertisedNetwork {
        AdvertisedNetwork {
            security: Vec::new(),
            beacon_advertisements: 0,
            proberesp_advertisements: 0,
            fingerprints: Vec::new(),
            rates: Vec::new(),
            wps: Vec::new(),
            signal_strengths: HashMap::new(),
            infrastructure_types: Vec::new(),
            channel_statistics: HashMap::new(),
            declared_frequencies: HashMap::new(),
            proberesp_destinations: HashMap::new(),
            country_codes: HashMap::new(),
            frames_without_country_code: 0
        }
    }

    fn country(code: &str) -> Option<CountryInformation> {
        Some(CountryInformation {
            country_code: code.to_string(),
            environment: RegulatoryEnvironment::All,
            first_channel: 1,
            channel_count: 11,
            max_transmit_power: 30
        })
    }

    #[test]
    fn counts_frames_per_country_code_and_without_one() {
        let mut network = network();

        network.register_country_code(&country("US"), true);
        network.register_country_code(&country("US"), true);
        network.register_country_code(&country("DE"), true);
        network.register_country_code(&None, true);

        assert_eq!(network.country_codes, HashMap::from([("US".to_string(), 2), ("DE".to_string(), 1)]));
        assert_eq!(network.frames_without_country_code, 1);
    }

    #[test]
    fn frames_whose_elements_are_elsewhere_count_for_no_country_code() {
        let mut network = network();

        network.register_country_code(&country("XX"), false);
        network.register_country_code(&None, false);

        assert!(network.country_codes.is_empty());
        assert_eq!(network.frames_without_country_code, 0);
    }

    #[test]
    fn reports_country_codes_under_the_names_the_node_reads() {
        let mut network = network();
        network.register_country_code(&country("US"), true);
        network.register_country_code(&None, true);

        let report = serde_json::to_value(super::advertised_network_report(&network)).unwrap();

        assert_eq!(report["country_codes"], serde_json::json!({"US": 1}));
        assert_eq!(report["frames_without_country_code"], serde_json::json!(1));
    }

    #[test]
    fn keeps_counting_known_country_codes_when_full() {
        let mut network = network();

        for i in 0..MAX_COUNTRY_CODES_PER_NETWORK {
            network.register_country_code(&country(&format!("A{}", i)), true);
        }

        network.register_country_code(&country("ZZ"), true);
        network.register_country_code(&country("A0"), true);

        assert_eq!(network.country_codes.len(), MAX_COUNTRY_CODES_PER_NETWORK);
        assert_eq!(network.country_codes["A0"], 2);
        assert!(!network.country_codes.contains_key("ZZ"));
    }

    #[test]
    fn counts_frames_per_declared_frequency() {
        let mut network = network();

        assert!(network.register_declared_frequency(2437));
        assert!(network.register_declared_frequency(2437));
        assert!(network.register_declared_frequency(5180));

        assert_eq!(network.declared_frequencies, HashMap::from([(2437, 2), (5180, 1)]));
    }

    #[test]
    fn keeps_counting_known_frequencies_when_full() {
        let mut network = network();

        for i in 0..MAX_DECLARED_FREQUENCIES_PER_NETWORK as u16 {
            assert!(network.register_declared_frequency(5180 + i * 20));
        }

        assert!(!network.register_declared_frequency(2412));
        assert!(network.register_declared_frequency(5180));

        assert_eq!(network.declared_frequencies.len(), MAX_DECLARED_FREQUENCIES_PER_NETWORK);
        assert_eq!(network.declared_frequencies[&5180], 2);
        assert!(!network.declared_frequencies.contains_key(&2412));
    }
}

#[cfg(test)]
mod fingerprint_parameter_tests {
    use std::collections::HashMap;

    use crate::wireless::dot11::frames::{FingerprintParameters, FrameSubType, FINGERPRINT_PARAMETERS};

    use super::{fingerprint_frame_type, fingerprint_parameters_report, Bssid};

    #[test]
    fn keeps_the_frame_types_each_fingerprint_came_from() {
        let mut bssid = Bssid {
            advertised_networks: HashMap::new(),
            hidden_network: None,
            clients: HashMap::new(),
            hidden_ssid_frames: 0,
            dropped_ssid_frames: 0,
            signal_strengths: Vec::new(),
            fingerprints: Vec::new(),
            fingerprint_frame_types: Vec::new()
        };

        bssid.register_fingerprint("aa".to_string(), fingerprint_frame_type(&FrameSubType::Beacon));
        bssid.register_fingerprint("bb".to_string(), fingerprint_frame_type(&FrameSubType::ProbeResponse));
        bssid.register_fingerprint("aa".to_string(), fingerprint_frame_type(&FrameSubType::Beacon));
        bssid.register_fingerprint("cc".to_string(), fingerprint_frame_type(&FrameSubType::ProbeResponse));
        bssid.register_fingerprint("cc".to_string(), fingerprint_frame_type(&FrameSubType::Beacon));

        assert_eq!(bssid.fingerprints, vec!["aa".to_string(), "bb".to_string(), "cc".to_string()]);
        assert_eq!(bssid.fingerprint_frame_types, vec![1, 2, 3]);
    }

    #[test]
    fn reports_every_parameter_as_hex_of_its_hashed_bytes() {
        let parameters = FingerprintParameters::new([
            &[1], &[1], &[0], &[0], &[0], &[1], &[0], &[0x82, 0x0c], &[], &[0xad, 0x01], &[], &[0x23, 0x01], &[0x04, 0xff],
            &[0], &[0x01, 0x00]
        ]);

        let report = fingerprint_parameters_report(&parameters);

        assert_eq!(report.len(), FINGERPRINT_PARAMETERS.len());
        assert_eq!(report["infrastructure_type"], "01");
        assert_eq!(report["supported_rates"], "820c");
        assert_eq!(report["extended_supported_rates"], "");
        assert_eq!(report["ht_capabilities"], "ad01");
        assert_eq!(report["vht_capabilities"], "");
        assert_eq!(report["he_capabilities"], "2301");
        assert_eq!(report["extended_capabilities"], "04ff");
        assert_eq!(report["wps"], "00");
        assert_eq!(report["security"], "0100");

        assert_eq!(
            serde_json::to_value(&report).unwrap()["short_slot_time"],
            serde_json::Value::String("01".to_string())
        );
    }
}

#[cfg(test)]
mod hidden_network_tests {
    use crate::wireless::dot11::frames::{FrameSubType, InfraStructureType, TaggedParameters};

    use super::{advertised_network_report, AdvertisedNetwork, AdvertisementFrame};

    fn parameters(rates: Option<Vec<f32>>) -> TaggedParameters {
        TaggedParameters {
            ssid: None,
            supported_rates: rates,
            extended_supported_rates: Some(vec![54.0]),
            supported_rates_bytes: None,
            extended_supported_rates_bytes: None,
            country_information: None,
            elements_at_usual_offset: true,
            pwnagotchi_data: None,
            channel_switch: None,
            current_frequency: None,
            ht_capabilities: None,
            vht_capabilities: None,
            he_capabilities: None,
            extended_capabilities: None
        }
    }

    fn frame<'a>(frame_type: FrameSubType, frequency: Option<u16>, signal_strength: i8, declared_frequency: Option<u16>,
                 tagged_parameters: &'a TaggedParameters, fingerprint: &'a str) -> AdvertisementFrame<'a> {
        AdvertisementFrame {
            frame_type,
            destination: None,
            length: 200,
            frequency,
            signal_strength,
            declared_frequency,
            tagged_parameters,
            security: Vec::new(),
            has_wps: false,
            fingerprint,
            fingerprint_accepted: true,
            infrastructure_type: InfraStructureType::AccessPoint
        }
    }

    #[test]
    fn frames_without_a_name_are_kept_with_the_detail_of_a_named_network() {
        let tagged = parameters(Some(vec![1.0, 2.0]));
        let mut network = AdvertisedNetwork::default();

        assert!(network.register_frame(frame(FrameSubType::Beacon, Some(2437), -60, Some(2437), &tagged, "aa")));
        assert!(network.register_frame(frame(FrameSubType::Beacon, Some(2437), -62, Some(2437), &tagged, "aa")));
        assert!(network.register_frame(frame(FrameSubType::Beacon, Some(2432), -70, Some(2437), &tagged, "bb")));
        assert!(network.register_frame(frame(FrameSubType::ProbeResponse, Some(2437), -60, None, &tagged, "aa")));
        assert!(network.register_frame(frame(FrameSubType::Beacon, None, -55, None, &tagged, "aa")));

        let report = advertised_network_report(&network);

        assert_eq!(report.beacon_advertisements, 4);
        assert_eq!(report.proberesp_advertisements, 1);
        assert_eq!(report.fingerprints, vec!["aa".to_string(), "bb".to_string()]);
        assert_eq!(report.rates, vec![1.0, 2.0, 54.0]);
        assert_eq!(report.wps, vec![false]);
        assert_eq!(report.infrastructure_types.len(), 1);
        assert_eq!(report.declared_frequencies[&2437], 3);

        assert_eq!(report.signal_histogram[&2437][&-60], 2);
        assert_eq!(report.signal_histogram[&2437][&-62], 1);
        assert_eq!(report.signal_histogram[&2432][&-70], 1);
        assert_eq!(report.signal_histogram.len(), 2);

        assert_eq!(report.channel_statistics[&2437]["beacon"].frames, 2);
        assert_eq!(report.channel_statistics[&2437]["beacon"].bytes, 400);
        assert_eq!(report.channel_statistics[&2437]["proberesponse"].frames, 1);
        assert_eq!(report.channel_statistics[&2432]["beacon"].frames, 1);
    }
}

#[cfg(test)]
mod client_signal_strength_tests {
    use super::ClientSignalStrengths;

    #[test]
    fn a_client_that_sent_nothing_has_no_signal_strength() {
        let strengths = ClientSignalStrengths::default();

        assert!(strengths.total().is_none());
        assert!(strengths.by_frequency().is_empty());
    }

    #[test]
    fn signal_strength_is_kept_per_frequency() {
        let mut strengths = ClientSignalStrengths::default();
        strengths.register(2437, -60);
        strengths.register(2437, -64);
        strengths.register(2442, -80);

        let total = strengths.total().unwrap();
        assert_eq!((total.min, total.max), (-80, -60));
        assert!((total.average - -68.0).abs() < 0.01);

        let by_frequency = strengths.by_frequency();
        assert_eq!(by_frequency.len(), 2);
        assert_eq!((by_frequency[&2437].min, by_frequency[&2437].max, by_frequency[&2437].frames), (-64, -60, 2));
        assert!((by_frequency[&2437].average - -62.0).abs() < 0.01);
        assert_eq!((by_frequency[&2442].min, by_frequency[&2442].max, by_frequency[&2442].frames), (-80, -80, 1));
    }
}

#[cfg(test)]
mod advertising_frame_tests {
    use std::sync::{Arc, Mutex};
    use std::time::Instant;

    use nzyme_tap_journal::JournalConfig;

    use super::*;
    use crate::configuration::Configuration;
    use crate::state::tables::dot11_advertised_names::{ESTABLISHED_NAMES, MAX_REMEMBERED_BSSIDS};
    use crate::link::report_queue::core::Outgoing;
    use crate::link::report_queue::transport::{SendResult, Transport};
    use crate::link::report_queue::ReportQueue;
    use crate::log_monitor::LogMonitor;
    use crate::messagebus::bus::Bus;
    use crate::protocols::parsers::dot11::management::{beacon_frame_parser, probe_response_frame_parser};
    use crate::telemetry::EventLog;
    use crate::wireless::dot11::frames::{Dot11Frame, RadiotapHeader};

    struct NoTransport;
    impl Transport for NoTransport {
        fn send(&self, _: &Outgoing) -> SendResult { unimplemented!() }
    }

    struct Rig { table: Dot11Table, bus: Arc<Bus>, metrics: Arc<Mutex<Metrics>>, _journal: tempfile::TempDir }

    fn rig() -> Rig {
        let metrics = Arc::new(Mutex::new(Metrics::new(Arc::new(LogMonitor::default()))));
        let configuration: Configuration = toml::from_str(include_str!("../../../nzyme-tap.conf.example")).unwrap();
        let bus = Arc::new(Bus::new(metrics.clone(), "test".to_string(), configuration));
        let journal = tempfile::tempdir().unwrap();
        let reports = ReportQueue::with_transport(
            JournalConfig::new(journal.path().to_path_buf(), 16 * 1024 * 1024), Box::new(NoTransport), metrics.clone(),
            Arc::new(EventLog::new())
        );

        Rig { table: Dot11Table::new(reports, metrics.clone()), bus, metrics, _journal: journal }
    }

    fn element(number: u8, body: &[u8]) -> Vec<u8> {
        let mut element = vec![number, body.len() as u8];
        element.extend_from_slice(body);
        element
    }

    fn frame(beacon: bool, bssid: [u8; 6], elements: &[Vec<u8>]) -> Arc<Dot11Frame> {
        frame_with_capabilities(beacon, bssid, [0x11, 0x04], elements)
    }

    fn frame_with_capabilities(beacon: bool, bssid: [u8; 6], capabilities: [u8; 2], elements: &[Vec<u8>]) -> Arc<Dot11Frame> {
        frame_to(beacon, [0xff; 6], bssid, capabilities, b"corp", elements)
    }

    fn frame_to(beacon: bool, destination: [u8; 6], bssid: [u8; 6], capabilities: [u8; 2], ssid: &[u8],
                elements: &[Vec<u8>]) -> Arc<Dot11Frame> {
        let mut payload = vec![if beacon { 0x80 } else { 0x50 }, 0x00, 0, 0];
        payload.extend(destination);
        payload.extend(bssid);
        payload.extend(bssid);
        payload.extend([0u8; 10]);
        payload.extend([0x64, 0x00]);
        payload.extend(capabilities);
        payload.extend(element(0, ssid));
        for element in elements {
            payload.extend(element);
        }

        Arc::new(Dot11Frame {
            header: RadiotapHeader {
                is_wep: None, data_rate: None, frequency: Some(2412), channel: None, antenna_signal: Some(-50),
                antenna: None, captured_at: Instant::now()
            },
            frame_type: if beacon { FrameSubType::Beacon } else { FrameSubType::ProbeResponse },
            length: payload.len(),
            payload
        })
    }

    fn register(rig: &mut Rig, beacon: bool, bssid: [u8; 6], elements: &[Vec<u8>]) -> String {
        let frame = frame(beacon, bssid, elements);
        if beacon {
            let parsed = beacon_frame_parser::parse(&frame, rig.bus.clone(), rig.metrics.clone()).unwrap();
            let fingerprint = parsed.fingerprint.clone();
            rig.table.register_beacon_frame(parsed);
            fingerprint
        } else {
            let parsed = probe_response_frame_parser::parse(&frame, rig.bus.clone(), rig.metrics.clone()).unwrap();
            let fingerprint = parsed.fingerprint.clone();
            rig.table.register_probe_response_frame(parsed);
            fingerprint
        }
    }

    fn advertise(rig: &mut Rig, beacon: bool, destination: [u8; 6], bssid: [u8; 6], ssid: &str) {
        let frame = frame_to(beacon, destination, bssid, [0x11, 0x04], ssid.as_bytes(), &[]);
        if beacon {
            rig.table.register_beacon_frame(
                beacon_frame_parser::parse(&frame, rig.bus.clone(), rig.metrics.clone()).unwrap()
            );
        } else {
            rig.table.register_probe_response_frame(
                probe_response_frame_parser::parse(&frame, rig.bus.clone(), rig.metrics.clone()).unwrap()
            );
        }
    }

    fn gauge(rig: &Rig, name: &str) -> i128 {
        rig.metrics.lock().unwrap().get_gauges_long()[name]
    }

    const AP: [u8; 6] = [0xaa, 0xbb, 0xcc, 0x00, 0x00, 0x01];
    const AP_ADDRESS: &str = "AA:BB:CC:00:00:01";
    const BROADCAST: [u8; 6] = [0xff; 6];
    const CLIENT_A: [u8; 6] = [0x10, 0x00, 0x00, 0x00, 0x00, 0x0a];
    const CLIENT_B: [u8; 6] = [0x10, 0x00, 0x00, 0x00, 0x00, 0x0b];
    const SAE: [u8; 20] = [1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f, 0xac, 8, 0xc0, 0x00];
    const PSK_WITHOUT_CAPABILITIES: [u8; 18] = [1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f, 0xac, 2];
    const WPA: [u8; 22] = [0x00, 0x50, 0xf2, 0x01, 1, 0, 0x00, 0x50, 0xf2, 2, 1, 0, 0x00, 0x50, 0xf2, 2, 1, 0, 0x00, 0x50, 0xf2, 2];

    #[test]
    fn first_element_of_a_kind_is_hashed_like_a_client_reads_it() {
        let mut rig = rig();

        for number in [1u8, 50, 45, 127] {
            let own = element(number, &[0x82, 0x84, 0x8b, 0x96]);
            let other = element(number, &[0x0c, 0x12, 0x18, 0x24]);

            let alone = register(&mut rig, true, AP, &[own.clone()]);
            let followed = register(&mut rig, true, AP, &[own.clone(), other.clone()]);
            let preceded = register(&mut rig, true, AP, &[other.clone(), own.clone()]);

            assert_eq!(alone, followed, "element {}", number);
            assert_ne!(alone, preceded, "element {}", number);
        }
    }

    #[test]
    fn rsn_element_that_cannot_be_parsed_is_still_hashed() {
        let mut rig = rig();

        let expected = register(&mut rig, true, AP, &[element(48, &SAE)]);

        for first in [PSK_WITHOUT_CAPABILITIES.to_vec(), vec![1, 0], vec![1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f, 0xac, 4]] {
            let downgraded = register(&mut rig, true, AP, &[element(48, &first), element(48, &SAE)]);
            assert_ne!(expected, downgraded);
        }

        assert_ne!(expected, register(&mut rig, true, AP, &[]));
    }

    #[test]
    fn elements_a_client_acts_on_are_part_of_the_fingerprint() {
        let mut rig = rig();

        let base = [element(1, &[0x82]), element(48, &SAE)];
        let expected = register(&mut rig, true, AP, &base);

        let added: [Vec<u8>; 7] = [
            element(191, &[0xb2, 0x01, 0x80, 0x33, 0xea, 0xff, 0x00, 0x00, 0xea, 0xff, 0x00, 0x00]),
            element(255, &[35, 0x01, 0x02, 0x03]),
            element(244, &[0x20]),
            element(54, &[0xa1, 0xb2, 0x01]),
            element(221, &[0x50, 0x6f, 0x9a, 0x28, 1, 0, 0x00, 0x0f, 0xac, 4]),
            element(221, &[0x50, 0x6f, 0x9a, 0x29, 1, 0, 0x00, 0x0f, 0xac, 9]),
            element(221, &[0x50, 0x6f, 0x9a, 0x2a, 0x20])
        ];

        let mut seen = vec![expected.clone()];
        for element in &added {
            let fingerprint = register(&mut rig, true, AP, &[base[0].clone(), base[1].clone(), element.clone()]);
            assert!(!seen.contains(&fingerprint));
            seen.push(fingerprint);
        }

        // Not HE capabilities, and other elements of the Wi-Fi Alliance.
        assert_eq!(expected, register(&mut rig, true, AP, &[base[0].clone(), base[1].clone(), element(255, &[36, 0x01])]));
        assert_eq!(expected, register(&mut rig, true, AP, &[base[0].clone(), base[1].clone(), element(221, &[0x50, 0x6f, 0x9a, 0x09, 1])]));

        // The first of two counts.
        let first = register(&mut rig, true, AP, &[base[0].clone(), base[1].clone(), element(244, &[0x20])]);
        assert_eq!(first, register(&mut rig, true, AP, &[base[0].clone(), base[1].clone(), element(244, &[0x20]), element(244, &[0x00])]));
    }

    #[test]
    fn privacy_without_security_elements_is_wep_and_unreadable_elements_are_not_open() {
        let rig = rig();
        let security = |capabilities: [u8; 2], elements: &[Vec<u8>]| {
            let frame = frame_with_capabilities(true, AP, capabilities, elements);
            beacon_frame_parser::parse(&frame, rig.bus.clone(), rig.metrics.clone()).unwrap().security
                .iter().flat_map(|security| security.protocols.iter().map(|protocol| format!("{:?}", protocol))).collect::<Vec<String>>()
        };

        assert_eq!(security([0x01, 0x04], &[]), vec!["None"]);
        assert_eq!(security([0x11, 0x04], &[]), vec!["WEP"]);
        assert_eq!(security([0x11, 0x04], &[element(48, &SAE)]), vec!["WPA3Personal"]);
        assert_eq!(security([0x11, 0x04], &[element(48, &[1, 0])]), vec!["Invalid"]);
        assert_eq!(security([0x11, 0x04], &[element(48, &[1, 0, 0x00, 0x40, 0x96, 0, 1, 0, 0x00, 0x40, 0x96, 0, 1, 0, 0x00, 0x40, 0x96, 0, 0, 0])]), vec!["Invalid"]);
        assert_eq!(security([0x01, 0x04], &[element(48, &[1, 0])]), vec!["Invalid"]);
        assert_eq!(security([0x11, 0x04], &[element(221, &[0x00, 0x50, 0xf2, 0x01, 1])]), vec!["Invalid"]);
    }

    #[test]
    fn security_elements_keep_their_boundaries() {
        let mut rig = rig();

        let two = register(&mut rig, true, AP, &[element(48, &SAE), element(221, &WPA)]);

        let mut joined = SAE.to_vec();
        joined.extend(WPA);
        let one = register(&mut rig, true, AP, &[element(48, &joined)]);

        assert_ne!(two, one);
        assert_eq!(two, register(&mut rig, true, AP, &[element(221, &WPA), element(48, &SAE)]));
    }

    #[test]
    fn bssid_keeps_the_fingerprints_it_had_first() {
        let mut rig = rig();

        let own = register(&mut rig, true, AP, &[element(1, &[0x82])]);
        let mut made_up = Vec::new();
        for i in 0..(MAX_FINGERPRINTS_PER_BSSID as u8 + 20) {
            made_up.push(register(&mut rig, i % 2 == 0, AP, &[element(1, &[0x82, i + 1])]));
        }
        let own_in_probe_response = register(&mut rig, false, AP, &[element(1, &[0x82])]);
        assert_eq!(own, own_in_probe_response);

        let other_ap = [0xaa, 0xbb, 0xcc, 0x00, 0x00, 0x02];
        let other = register(&mut rig, true, other_ap, &[element(1, &[0x8c])]);

        let report = rig.table.generate_report();
        let bssid = report.bssids.get("AA:BB:CC:00:00:01").unwrap();
        assert_eq!(bssid.fingerprints.len(), MAX_FINGERPRINTS_PER_BSSID);
        assert_eq!(bssid.fingerprint_frame_types.len(), MAX_FINGERPRINTS_PER_BSSID);
        assert_eq!(bssid.fingerprints[0], own);
        assert_eq!(bssid.fingerprint_frame_types[0], FINGERPRINT_IN_BEACONS | FINGERPRINT_IN_PROBE_RESPONSES);
        assert!(!bssid.fingerprints.contains(made_up.last().unwrap()));
        assert_eq!(bssid.advertised_networks.get("corp").unwrap().fingerprints.len(), MAX_FINGERPRINTS_PER_BSSID);

        // Only what is reported for a BSSID takes a place among the parameter sets.
        assert_eq!(report.fingerprint_parameters.len(), MAX_FINGERPRINTS_PER_BSSID + 1);
        assert!(report.fingerprint_parameters.contains_key(&other));
        assert!(!report.fingerprint_parameters.contains_key(made_up.last().unwrap()));
        assert_eq!(rig.table.dropped_fingerprints.load(Ordering::Relaxed), 21);
    }

    #[test]
    fn parameter_sets_are_limited_in_number_and_size() {
        let mut rig = rig();

        for i in 0..(MAX_FINGERPRINT_PARAMETER_SETS + 10) {
            let bssid = [0x02, 0x00, 0x00, 0x00, (i >> 8) as u8, i as u8];
            register(&mut rig, true, bssid, &[element(1, &[0x82, (i >> 8) as u8, i as u8])]);
        }

        let report = rig.table.generate_report();
        assert_eq!(report.bssids.len(), MAX_FINGERPRINT_PARAMETER_SETS + 10);
        assert_eq!(report.fingerprint_parameters.len(), MAX_FINGERPRINT_PARAMETER_SETS);
        assert_eq!(rig.table.dropped_fingerprint_parameters.load(Ordering::Relaxed), 10);

        let mut large = super::advertising_frame_tests::rig();
        let fits = [element(1, &[0x82; 255]), element(50, &[0x0c; 255]), element(45, &[0x01; 255]), element(127, &[0x02; 251])];
        let too_large = [element(1, &[0x82; 255]), element(50, &[0x0c; 255]), element(45, &[0x01; 255]), element(127, &[0x02; 252])];
        let kept = register(&mut large, true, AP, &fits);
        let dropped = register(&mut large, true, [0xaa, 0xbb, 0xcc, 0x00, 0x00, 0x02], &too_large);

        let report = large.table.generate_report();
        assert!(report.fingerprint_parameters.contains_key(&kept));
        assert!(!report.fingerprint_parameters.contains_key(&dropped));
    }

    #[test]
    fn a_report_takes_a_limited_number_of_names_of_a_bssid() {
        let mut rig = rig();

        for i in 0..MAX_NETWORKS_PER_BSSID + 1 {
            advertise(&mut rig, true, BROADCAST, AP, &format!("name-{}", i));
        }
        advertise(&mut rig, false, CLIENT_A, AP, &format!("name-{}", MAX_NETWORKS_PER_BSSID));
        advertise(&mut rig, true, BROADCAST, AP, "name-0");

        let report = rig.table.generate_report();
        let bssid = report.bssids.get(AP_ADDRESS).unwrap();

        assert_eq!(bssid.advertised_networks.len(), MAX_NETWORKS_PER_BSSID);
        assert!(!bssid.advertised_networks.contains_key(&format!("name-{}", MAX_NETWORKS_PER_BSSID)));
        assert_eq!(bssid.advertised_networks["name-0"].beacon_advertisements, 2);
        assert_eq!(bssid.dropped_ssid_frames, 2);
        assert_eq!(bssid.recent_ssids, MAX_NETWORKS_PER_BSSID as u32 + 1);

        let other = [0xaa, 0xbb, 0xcc, 0x00, 0x00, 0x02];
        advertise(&mut rig, true, BROADCAST, other, "other");
        let report = rig.table.generate_report();
        assert_eq!(report.bssids["AA:BB:CC:00:00:02"].advertised_networks.len(), 1);
        assert_eq!(report.bssids["AA:BB:CC:00:00:02"].dropped_ssid_frames, 0);

        rig.table.end_report();
        assert_eq!(gauge(&rig, "tables.dot11.bssids.dropped_ssid_frames"), 2);
        assert_eq!(gauge(&rig, "tables.dot11.advertised_names.size"), 2);
        assert_eq!(gauge(&rig, "tables.dot11.advertised_names.rejected"), 0);

        rig.table.end_report();
        assert_eq!(gauge(&rig, "tables.dot11.bssids.dropped_ssid_frames"), 0);
    }

    #[test]
    fn names_of_earlier_reports_keep_their_place_among_made_up_ones() {
        let mut rig = rig();

        for i in 0..ESTABLISHED_NAMES + 1 {
            advertise(&mut rig, true, BROADCAST, AP, &format!("own-{}", i));
        }
        rig.table.end_report();

        for i in 0..MAX_NETWORKS_PER_BSSID {
            advertise(&mut rig, true, BROADCAST, AP, &format!("made-up-{}", i));
        }
        for i in 0..ESTABLISHED_NAMES + 1 {
            advertise(&mut rig, true, BROADCAST, AP, &format!("own-{}", i));
        }
        advertise(&mut rig, true, BROADCAST, AP, "made-up-late");

        let report = rig.table.generate_report();
        let bssid = report.bssids.get(AP_ADDRESS).unwrap();

        assert_eq!(bssid.advertised_networks.len(), MAX_NETWORKS_PER_BSSID + ESTABLISHED_NAMES);
        for i in 0..ESTABLISHED_NAMES {
            assert!(bssid.advertised_networks.contains_key(&format!("own-{}", i)), "name {}", i);
        }
        assert!(!bssid.advertised_networks.contains_key(&format!("own-{}", ESTABLISHED_NAMES)));
        assert!(!bssid.advertised_networks.contains_key("made-up-late"));
        assert_eq!(bssid.dropped_ssid_frames, 2);
        assert_eq!(bssid.recent_ssids, (MAX_NETWORKS_PER_BSSID + ESTABLISHED_NAMES + 2) as u32);
    }

    #[test]
    fn made_up_names_that_come_first_in_a_report_do_not_push_out_the_name_of_an_earlier_one() {
        let mut rig = rig();

        advertise(&mut rig, true, BROADCAST, AP, "corp");
        rig.table.end_report();

        for i in 0..MAX_NETWORKS_PER_BSSID {
            advertise(&mut rig, false, CLIENT_A, AP, &format!("made-up-{}", i));
        }
        advertise(&mut rig, true, BROADCAST, AP, "corp");

        let report = rig.table.generate_report();
        let bssid = report.bssids.get(AP_ADDRESS).unwrap();
        assert_eq!(bssid.advertised_networks["corp"].beacon_advertisements, 1);
        assert_eq!(bssid.dropped_ssid_frames, 0);
    }

    #[test]
    fn remembered_names_are_counted_over_reports() {
        let mut rig = rig();

        advertise(&mut rig, false, CLIENT_A, AP, "home");
        assert_eq!(rig.table.generate_report().bssids[AP_ADDRESS].recent_ssids, 1);
        rig.table.end_report();

        advertise(&mut rig, false, CLIENT_A, AP, "airport");
        rig.table.end_report();

        advertise(&mut rig, false, CLIENT_B, AP, "hotel");
        let report = rig.table.generate_report();
        assert_eq!(report.bssids[AP_ADDRESS].advertised_networks.len(), 1);
        assert_eq!(report.bssids[AP_ADDRESS].recent_ssids, 3);

        let hidden = [0xaa, 0xbb, 0xcc, 0x00, 0x00, 0x03];
        advertise(&mut rig, true, BROADCAST, hidden, "");
        advertise(&mut rig, false, CLIENT_A, hidden, "revealed");
        let report = rig.table.generate_report();
        assert_eq!(report.bssids["AA:BB:CC:00:00:03"].recent_ssids, 1);
        assert_eq!(report.bssids["AA:BB:CC:00:00:03"].hidden_ssid_frames, 1);
    }

    #[test]
    fn a_bssid_that_is_not_remembered_is_counted_by_the_names_of_the_report() {
        let mut rig = rig();

        {
            let mut names = rig.table.advertised_names.lock().unwrap();
            for i in 0..MAX_REMEMBERED_BSSIDS {
                names.register(&format!("02:00:00:{:02X}:{:02X}:{:02X}", i / 65536, (i / 256) % 256, i % 256), "name", Instant::now());
            }
        }

        advertise(&mut rig, false, CLIENT_A, AP, "home");
        advertise(&mut rig, false, CLIENT_A, AP, "airport");
        advertise(&mut rig, false, CLIENT_A, AP, "airport");

        let report = rig.table.generate_report();
        assert_eq!(report.bssids[AP_ADDRESS].recent_ssids, 2);
        assert_eq!(report.bssids[AP_ADDRESS].advertised_networks.len(), 2);

        rig.table.end_report();
        assert_eq!(gauge(&rig, "tables.dot11.advertised_names.size"), MAX_REMEMBERED_BSSIDS as i128);
        assert_eq!(gauge(&rig, "tables.dot11.advertised_names.rejected"), 3);

        assert_eq!(rig.table.advertised_names.lock().unwrap().len(), MAX_REMEMBERED_BSSIDS);
        rig.table.end_report();
        assert_eq!(gauge(&rig, "tables.dot11.advertised_names.rejected"), 0);
    }

    fn country_codes_of(rig: &mut Rig, change: fn(&mut Vec<u8>), elements: &[Vec<u8>]) -> (HashMap<String, u64>, u64) {
        let frame = frame_to(true, BROADCAST, AP, [0x11, 0x04], b"corp", elements);
        let mut frame = Arc::try_unwrap(frame).ok().unwrap();
        change(&mut frame.payload);

        rig.table.register_beacon_frame(
            beacon_frame_parser::parse(&Arc::new(frame), rig.bus.clone(), rig.metrics.clone()).unwrap()
        );

        let report = rig.table.generate_report();
        let network = &report.bssids[AP_ADDRESS].advertised_networks["corp"];
        (network.country_codes.clone(), network.frames_without_country_code)
    }

    #[test]
    fn country_code_is_read_like_a_client_reads_it() {
        let us = element(7, &[b'U', b'S', 32, 1, 11, 30]);
        let de = element(7, &[b'D', b'E', 32, 1, 13, 20]);

        let (codes, without) = country_codes_of(&mut rig(), |_| {}, &[us.clone(), de.clone()]);
        assert_eq!(codes, HashMap::from([("US".to_string(), 1)]));
        assert_eq!(without, 0);

        let (codes, without) = country_codes_of(&mut rig(), |_| {}, &[element(7, &[b'U', b'S', 32]), de.clone()]);
        assert_eq!(codes, HashMap::from([(String::new(), 1)]));
        assert_eq!(without, 0);

        let (codes, without) = country_codes_of(&mut rig(), |_| {}, &[]);
        assert!(codes.is_empty());
        assert_eq!(without, 1);

        let (codes, without) = country_codes_of(&mut rig(), |payload| payload[1] |= 0x80, &[us.clone()]);
        assert!(codes.is_empty());
        assert_eq!(without, 0);

        let (codes, without) = country_codes_of(&mut rig(), |payload| payload[22] |= 0x01, &[us]);
        assert!(codes.is_empty());
        assert_eq!(without, 0);
    }

    #[test]
    fn names_the_node_does_not_keep_are_not_counted() {
        let mut rig = rig();

        advertise(&mut rig, false, CLIENT_A, AP, "corp");
        advertise(&mut rig, false, CLIENT_A, AP, "corp ");
        advertise(&mut rig, false, CLIENT_A, AP, "\u{200B}");
        advertise(&mut rig, false, CLIENT_A, AP, "\u{200C}\u{200B}");
        advertise(&mut rig, false, CLIENT_A, AP, "\u{FEFF}\u{FEFF}\u{FEFF}");

        let report = rig.table.generate_report();
        assert_eq!(report.bssids[AP_ADDRESS].recent_ssids, 1);
    }

    #[test]
    fn receivers_of_probe_responses_are_counted_per_network() {
        let mut rig = rig();

        advertise(&mut rig, true, BROADCAST, AP, "home");
        advertise(&mut rig, false, CLIENT_A, AP, "home");
        advertise(&mut rig, false, CLIENT_A, AP, "home");
        advertise(&mut rig, false, CLIENT_B, AP, "home");
        advertise(&mut rig, false, BROADCAST, AP, "home");
        advertise(&mut rig, false, [0x01, 0x00, 0x5e, 0x00, 0x00, 0x01], AP, "home");
        advertise(&mut rig, false, [0x33, 0x33, 0x00, 0x00, 0x00, 0x01], AP, "home");
        advertise(&mut rig, false, CLIENT_B, AP, "airport");
        advertise(&mut rig, true, CLIENT_A, AP, "beacons-only");

        let report = rig.table.generate_report();
        let bssid = report.bssids.get(AP_ADDRESS).unwrap();

        assert_eq!(
            bssid.advertised_networks["home"].proberesp_destinations,
            HashMap::from([("10:00:00:00:00:0A".to_string(), 2), ("10:00:00:00:00:0B".to_string(), 1)])
        );
        assert_eq!(bssid.advertised_networks["home"].proberesp_advertisements, 6);
        assert_eq!(
            bssid.advertised_networks["airport"].proberesp_destinations,
            HashMap::from([("10:00:00:00:00:0B".to_string(), 1)])
        );
        assert!(bssid.advertised_networks["beacons-only"].proberesp_destinations.is_empty());

        let other = [0xaa, 0xbb, 0xcc, 0x00, 0x00, 0x02];
        let hidden = [0xaa, 0xbb, 0xcc, 0x00, 0x00, 0x03];
        advertise(&mut rig, false, CLIENT_A, other, "home");
        advertise(&mut rig, false, CLIENT_A, hidden, "");
        advertise(&mut rig, false, CLIENT_B, hidden, "");
        advertise(&mut rig, false, CLIENT_B, hidden, "");
        advertise(&mut rig, true, BROADCAST, hidden, "");

        let report = rig.table.generate_report();
        assert_eq!(
            report.bssids["AA:BB:CC:00:00:02"].advertised_networks["home"].proberesp_destinations,
            HashMap::from([("10:00:00:00:00:0A".to_string(), 1)])
        );
        assert_eq!(
            report.bssids["AA:BB:CC:00:00:03"].hidden_network.as_ref().unwrap().proberesp_destinations,
            HashMap::from([("10:00:00:00:00:0A".to_string(), 1), ("10:00:00:00:00:0B".to_string(), 2)])
        );
    }

    #[test]
    fn a_network_keeps_a_limited_number_of_receivers() {
        let mut rig = rig();

        for i in 0..MAX_PROBE_RESPONSE_DESTINATIONS as u8 + 1 {
            advertise(&mut rig, false, [0x10, 0x00, 0x00, 0x00, 0x01, i], AP, "home");
        }
        advertise(&mut rig, false, [0x10, 0x00, 0x00, 0x00, 0x01, 0], AP, "home");
        advertise(&mut rig, false, [0x10, 0x00, 0x00, 0x00, 0x01, 7], AP, "home");

        let report = rig.table.generate_report();
        let destinations = &report.bssids[AP_ADDRESS].advertised_networks["home"].proberesp_destinations;

        assert_eq!(destinations.len(), MAX_PROBE_RESPONSE_DESTINATIONS);
        assert!(!destinations.contains_key("10:00:00:00:01:08"));
        assert_eq!(destinations["10:00:00:00:01:00"], 2);
        assert_eq!(destinations["10:00:00:00:01:07"], 2);
        assert_eq!(report.bssids[AP_ADDRESS].advertised_networks["home"].proberesp_advertisements, 11);
    }

    #[test]
    fn a_bssid_that_answers_with_many_names_shows_in_the_report() {
        let mut rig = rig();

        advertise(&mut rig, false, CLIENT_A, AP, "home");
        advertise(&mut rig, false, CLIENT_A, AP, "airport");
        advertise(&mut rig, false, CLIENT_B, AP, "airport");
        advertise(&mut rig, false, CLIENT_B, AP, "hotel");

        let json = serde_json::to_value(rig.table.generate_report()).unwrap();
        let bssid = &json["bssids"][AP_ADDRESS];

        assert_eq!(bssid["recent_ssids"], 3);
        assert_eq!(bssid["dropped_ssid_frames"], 0);
        assert_eq!(bssid["advertised_networks"]["home"]["proberesp_destinations"], serde_json::json!({"10:00:00:00:00:0A": 1}));
        assert_eq!(
            bssid["advertised_networks"]["airport"]["proberesp_destinations"],
            serde_json::json!({"10:00:00:00:00:0A": 1, "10:00:00:00:00:0B": 1})
        );
        assert_eq!(bssid["advertised_networks"]["hotel"]["proberesp_destinations"], serde_json::json!({"10:00:00:00:00:0B": 1}));
        assert_eq!(bssid["advertised_networks"]["hotel"]["beacon_advertisements"], 0);
    }

    #[test]
    fn a_bssid_reports_the_devices_that_send_from_it() {
        let mut rig = rig();
        let now = Instant::now();

        for second in 0..=8u64 {
            for uptime in [3_600_000_000u64, 600_000_000] {
                let mut frame = Arc::into_inner(frame_to(true, BROADCAST, AP, [0x11, 0x04], b"corp", &[])).unwrap();
                frame.payload[24..32].copy_from_slice(&(uptime + second * 1_000_000).to_le_bytes());
                frame.header.captured_at = now - std::time::Duration::from_secs(8 - second);

                rig.table.register_beacon_frame(
                    beacon_frame_parser::parse(&Arc::new(frame), rig.bus.clone(), rig.metrics.clone()).unwrap()
                );
            }
        }

        advertise(&mut rig, true, BROADCAST, CLIENT_A, "quiet");

        let json = serde_json::to_value(rig.table.generate_report()).unwrap();
        let senders = json["bssids"][AP_ADDRESS]["senders"].as_array().unwrap();

        assert_eq!(senders.len(), 2);
        let mut ages: Vec<i64> = Vec::new();
        for sender in senders {
            assert_eq!(sender["frames"], 9);
            assert_eq!(sender["signal_strength"], -50.0);

            assert!(sender["fixed_timestamp"].is_null());
            ages.push(sender["started_age_ms"].as_i64().unwrap() / 1000);
        }
        ages.sort();
        assert!((606..=612).contains(&ages[0]), "{:?}", ages);
        assert!((3606..=3612).contains(&ages[1]), "{:?}", ages);

        assert_eq!(json["bssids"]["10:00:00:00:00:0A"]["senders"], serde_json::json!([]));

        rig.table.end_report();
        assert_eq!(gauge(&rig, "tables.dot11.senders.size"), 2);

        let json = serde_json::to_value(rig.table.generate_report()).unwrap();
        assert!(json["bssids"].get(AP_ADDRESS).is_none());
    }
}
