use std::{thread, time::Duration, sync::{Mutex, Arc}, collections::HashMap};
use std::collections::BTreeMap;
use anyhow::Error;
use chrono::{DateTime, Utc};
use strum::IntoEnumIterator;
use strum_macros::Display;
use statrs::statistics::{Distribution, OrderStatistics, Data};

use log::{warn, error};
use crate::log_monitor::{LogCounts, LogMonitor};
use crate::wired::offloads::Offload;
use crate::messagebus::channel_names::{BluetoothChannelName, Dot11ChannelName, GenericChannelName, WiredChannelName};

#[derive(Default, Clone)]
pub struct TotalWithAverage {
    pub avg: u128,
    avg_tmp: u128,
    pub total: u128,
    last_raw: Option<u32>
}

impl TotalWithAverage {

    pub fn accumulate(&mut self, raw: u32) {
        let delta = match self.last_raw {
            // A Sona counts since it was powered on, so its first reading is where counting starts.
            None => 0,
            Some(prev) => raw.saturating_sub(prev)
        };
        self.last_raw = Some(raw);
        self.increment(delta);
    }

    pub fn start_from_zero(&mut self) {
        self.last_raw = Some(0);
    }

    pub fn start_from_next_reading(&mut self) {
        self.last_raw = None;
    }

    pub fn increment(&mut self, x: u32) {
        self.total += u128::from(x);
        self.avg_tmp += u128::from(x);
    }

    pub fn calculate_averages(&mut self) {
        self.avg = self.avg_tmp;
        self.avg_tmp = 0;
    }
}

#[derive(Debug, Clone)]
pub struct TimerSnapshot {
    pub mean: f64,
    pub p99: f64
}

#[derive(Default, Clone)]
pub struct ChannelUtilization {
    pub watermark: u128,
    pub errors: TotalWithAverage,
    pub throughput_bytes: TotalWithAverage,
    pub throughput_messages: TotalWithAverage,
    pub capacity: u128
}

#[derive(Default)]
pub struct Channels {
    ethernet_broker: ChannelUtilization,
    dot11_broker: ChannelUtilization,

    dot11_frames_pipeline: ChannelUtilization,

    bluetooth_devices_pipeline: ChannelUtilization,

    ethernet_pipeline: ChannelUtilization,
    arp_pipeline: ChannelUtilization,
    icmp_pipeline: ChannelUtilization,
    ndp_pipeline: ChannelUtilization,
    tcp_pipeline: ChannelUtilization,
    udp_pipeline: ChannelUtilization,
    dns_pipeline: ChannelUtilization,
    socks_pipeline: ChannelUtilization,
    remote_access_pipeline: ChannelUtilization,
    tls_pipeline: ChannelUtilization,
    dhcpv4_pipeline: ChannelUtilization,
    dhcpv6_pipeline: ChannelUtilization,
    ntp_pipeline: ChannelUtilization,
    rtsp_pipeline: ChannelUtilization,
    stun_pipeline: ChannelUtilization,
    webrtc_pipeline: ChannelUtilization,
    vpn_pipeline: ChannelUtilization,
    ipv6_transition_pipeline: ChannelUtilization,

    uav_remote_id_pipeline: ChannelUtilization,
}

#[derive(Clone, Display)]
pub enum CaptureType {
    Ethernet,
    RawIp,
    WiFi,
    WiFiEngagement,
    Bluetooth
}

#[derive(Clone)]
pub struct Capture {
    pub capture_type: CaptureType,
    pub interface_name: String,
    pub is_running: bool,
    pub received: u128,
    pub dropped_buffer: TotalWithAverage,
    pub dropped_interface: TotalWithAverage,
    pub offloads: Option<Vec<Offload>>
}

#[derive(Clone)]
pub struct EngagementLogEntry {
    pub message: String,
    pub timestamp: DateTime<Utc>
}

pub const AVERAGE_INTERVAL: u8 = 10;

pub struct Metrics {
    captures: HashMap<String, Capture>,
    processed_bytes: TotalWithAverage,
    channels: Channels,
    engagement_log: Vec<EngagementLogEntry>,
    gauges_long: HashMap<String, i128>,
    gauges_float: HashMap<String, f32>,
    timers: Mutex<HashMap<String, BTreeMap<DateTime<Utc>, i64>>>,
    timer_snapshot_cache: HashMap<String, TimerSnapshot>,
    timer_snapshot_generation: u64,
    log_monitor: Arc<LogMonitor>
}

impl Metrics {

    pub fn new(log_monitor: Arc<LogMonitor>) -> Self {
        Metrics {
            processed_bytes: TotalWithAverage::default(),
            channels: Channels::default(),
            captures: HashMap::new(),
            engagement_log: Vec::new(),
            gauges_long: HashMap::new(),
            gauges_float: HashMap::new(),
            timers: Mutex::new(HashMap::new()),
            timer_snapshot_cache: HashMap::new(),
            timer_snapshot_generation: 0,
            log_monitor
        }
    }

    pub fn calculate_averages(&mut self) {
        self.processed_bytes.calculate_averages();

        for capture in self.captures.values_mut() {
            capture.dropped_buffer.calculate_averages();
            capture.dropped_interface.calculate_averages();
        }

        for channel in WiredChannelName::iter() {
            let c = self.select_channel(&channel.to_string());
            c.throughput_bytes.calculate_averages();
            c.throughput_messages.calculate_averages();
            c.errors.calculate_averages();
        }

        for channel in Dot11ChannelName::iter() {
            let c = self.select_channel(&channel.to_string());
            c.throughput_bytes.calculate_averages();
            c.throughput_messages.calculate_averages();
            c.errors.calculate_averages();
        }

        for channel in BluetoothChannelName::iter() {
            let c = self.select_channel(&channel.to_string());
            c.throughput_bytes.calculate_averages();
            c.throughput_messages.calculate_averages();
            c.errors.calculate_averages();
        }

        for channel in GenericChannelName::iter() {
            let c = self.select_channel(&channel.to_string());
            c.throughput_bytes.calculate_averages();
            c.throughput_messages.calculate_averages();
            c.errors.calculate_averages();
        }
    }
    
    pub fn register_new_capture(&mut self, name: &str, capture_type: CaptureType) {
        if self.captures.contains_key(name) {
            error!("Attempt to re-register new capture. Ignoring.");
        } else {
            let sname = name.to_string();
            self.captures.insert(sname.clone(), Capture {
                capture_type,
                interface_name: sname,
                is_running: false,
                received: 0,
                dropped_buffer: TotalWithAverage::default(),
                dropped_interface: TotalWithAverage::default(),
                offloads: None
            });
        }
    }

    pub fn set_capture_offloads(&mut self, name: &str, offloads: Option<Vec<Offload>>) {
        if let Some(capture) = self.captures.get_mut(name) {
            capture.offloads = offloads;
        }
    }

    pub fn start_capture_drop_counters_from_zero(&mut self, name: &str) {
        if let Some(capture) = self.captures.get_mut(name) {
            capture.dropped_buffer.start_from_zero();
            capture.dropped_interface.start_from_zero();
        }
    }

    pub fn update_capture(&mut self,
                          name: &str,
                          is_running: bool,
                          dropped_buffer: Option<u32>,
                          dropped_interface: Option<u32>,
                          increased_received: bool) {
        match self.captures.get_mut(name) {
            Some(capture) => {
                capture.is_running = is_running;

                if increased_received {
                    capture.received = capture.received + 1;
                }

                if let Some(dropped_buffer) = dropped_buffer {
                    capture.dropped_buffer.accumulate(dropped_buffer);
                }

                if let Some(dropped_interface) = dropped_interface {
                    capture.dropped_interface.accumulate(dropped_interface);
                }
            },
            None => {
                error!("Capture [{}] not found during attempted metric update. Ignoring.", name);
            }
        }
    }

    pub fn mark_capture_as_failed(&mut self, name: &str) {
        match self.captures.get_mut(name) {
            Some(capture) => {
                capture.is_running = false;

                capture.dropped_buffer.start_from_next_reading();
                capture.dropped_interface.start_from_next_reading();
            },
            None => {
                error!("Capture [{}] not found during attempted metric update. Ignoring.", name);
            }
        }
    }

    pub fn select_channel(&mut self, channel: &str) -> &mut ChannelUtilization {
        match channel {
            "EthernetBroker" => &mut self.channels.ethernet_broker,
            "Dot11Broker" => &mut self.channels.dot11_broker,
            "Dot11FramesPipeline" => &mut self.channels.dot11_frames_pipeline,
            "BluetoothDevicesPipeline" => &mut self.channels.bluetooth_devices_pipeline,
            "EthernetPipeline" => &mut self.channels.ethernet_pipeline,
            "ArpPipeline" => &mut self.channels.arp_pipeline,
            "IcmpPipeline" => &mut self.channels.icmp_pipeline,
            "NdpPipeline" => &mut self.channels.ndp_pipeline,
            "TcpPipeline" => &mut self.channels.tcp_pipeline,
            "UdpPipeline" => &mut self.channels.udp_pipeline,
            "DnsPipeline" => &mut self.channels.dns_pipeline,
            "SocksPipeline" => &mut self.channels.socks_pipeline,
            "RemoteAccessPipeline" => &mut self.channels.remote_access_pipeline,
            "TlsPipeline" => &mut self.channels.tls_pipeline,
            "Dhcpv4Pipeline" => &mut self.channels.dhcpv4_pipeline,
            "Dhcpv6Pipeline" => &mut self.channels.dhcpv6_pipeline,
            "NtpPipeline" => &mut self.channels.ntp_pipeline,
            "RtspPipeline" => &mut self.channels.rtsp_pipeline,
            "StunPipeline" => &mut self.channels.stun_pipeline,
            "WebRtcPipeline" => &mut self.channels.webrtc_pipeline,
            "VpnPipeline" => &mut self.channels.vpn_pipeline,
            "Ipv6TransitionPipeline" => &mut self.channels.ipv6_transition_pipeline,
            "UavRemoteIdPipeline" => &mut self.channels.uav_remote_id_pipeline,
            _ => panic!("Unknown channel {}", channel)
        }
    }

    /// Snapshot of every channel, in a fixed order, for the telemetry feed.
    pub fn channel_utilizations(&self) -> Vec<(&'static str, ChannelUtilization)> {
        let c = &self.channels;
        vec![
            ("EthernetBroker", c.ethernet_broker.clone()),
            ("Dot11Broker", c.dot11_broker.clone()),
            ("Dot11FramesPipeline", c.dot11_frames_pipeline.clone()),
            ("BluetoothDevicesPipeline", c.bluetooth_devices_pipeline.clone()),
            ("ArpPipeline", c.arp_pipeline.clone()),
            ("IcmpPipeline", c.icmp_pipeline.clone()),
            ("NdpPipeline", c.ndp_pipeline.clone()),
            ("TcpPipeline", c.tcp_pipeline.clone()),
            ("UdpPipeline", c.udp_pipeline.clone()),
            ("DnsPipeline", c.dns_pipeline.clone()),
            ("SocksPipeline", c.socks_pipeline.clone()),
            ("RemoteAccessPipeline", c.remote_access_pipeline.clone()),
            ("TlsPipeline", c.tls_pipeline.clone()),
            ("Dhcpv4Pipeline", c.dhcpv4_pipeline.clone()),
            ("Dhcpv6Pipeline", c.dhcpv6_pipeline.clone()),
            ("NtpPipeline", c.ntp_pipeline.clone()),
            ("RtspPipeline", c.rtsp_pipeline.clone()),
            ("StunPipeline", c.stun_pipeline.clone()),
            ("WebRtcPipeline", c.webrtc_pipeline.clone()),
            ("VpnPipeline", c.vpn_pipeline.clone()),
            ("Ipv6TransitionPipeline", c.ipv6_transition_pipeline.clone()),
            ("UavRemoteIdPipeline", c.uav_remote_id_pipeline.clone()),
        ]
    }

    pub fn increment_channel_errors(&mut self, channel: &str, x: u32) {
        self.select_channel(channel).errors.increment(x);
    }

    pub fn increment_channel_throughput_bytes(&mut self, channel: &str, x: u32) {
        self.select_channel(channel).throughput_bytes.increment(x);
    }
    
    pub fn increment_channel_throughput_messages(&mut self, channel: &str, x: u32) {
        self.select_channel(channel).throughput_messages.increment(x);
    }

    pub fn record_channel_watermark(&mut self, channel: &str, watermark: u128) {
        self.select_channel(channel).watermark = watermark;
    }
    
    pub fn record_channel_capacity(&mut self, channel: &str, capacity: u128) {
        self.select_channel(channel).capacity = capacity;
    }

    pub fn record_engagement_log(&mut self, message: String) {
        self.engagement_log.push(EngagementLogEntry {
            message, timestamp: Utc::now(),
        });
    }

    pub fn get_engagement_logs(&mut self) -> Vec<EngagementLogEntry> {
        self.engagement_log.clone()
    }

    pub fn clear_engagement_log(&mut self) {
        self.engagement_log.clear();
    }

    pub fn increment_processed_bytes_total(&mut self, x: u32) {
        self.processed_bytes.increment(x);
    }

    pub fn set_gauge(&mut self, name: &str, value: i128) {
        self.gauges_long.insert(name.to_string(), value);
    }

    pub fn set_gauge_float(&mut self, name: &str, value: f32) {
        self.gauges_float.insert(name.to_string(), value);
    }

    pub fn record_timer(&mut self, name: &str, microseconds: i64) {
        match self.timers.lock() {
            Ok(mut timers) => {
                match timers.get_mut(name) {
                    Some(timer) => {
                        timer.insert(Utc::now(), microseconds);
                    },
                    None => {
                        // Timer not seen before. Insert new, with initial value.
                        let mut timer: BTreeMap<DateTime<Utc>, i64> = BTreeMap::new();
                        timer.insert(Utc::now(), microseconds);
                        timers.insert(name.to_string(), timer);
                    }
                }
            },
            Err(e) => {
                error!("Could not acquire metrics timers mutex: {}", e);
            }
        }
    }

    /*
     * GETTERS
     */

    pub fn get_processed_bytes(&self) -> TotalWithAverage {
        self.processed_bytes.clone()
    }

    pub fn get_channel_errors(&mut self, channel: &str) -> TotalWithAverage {
        self.select_channel(channel).errors.clone()
    }

    pub fn get_captures(&self) -> HashMap<String, Capture> {
        let mut cloned = HashMap::new();
        cloned.clone_from(&self.captures);

        cloned
    }

    pub fn get_gauges_long(&self) -> HashMap<String, i128> {
        let mut cloned = HashMap::new();
        cloned.clone_from(&self.gauges_long);
        
        cloned
    }

    pub fn get_gauges_float(&self) -> HashMap<String, f32> {
        let mut cloned = HashMap::new();
        cloned.clone_from(&self.gauges_float);

        cloned
    }

    /// Computes mean and p99 of every timer over its sample window. This sorts every sample of every timer and
    /// can take a while under load, so the result is also cached for `cached_timer_snapshots`.
    pub fn get_timer_snapshots(&mut self) -> HashMap<String, TimerSnapshot> {
        let mut snapshots = HashMap::new();

        match self.timers.lock() {
            Ok(timers) => {
                for (name, timer) in timers.iter() {
                    let timings: Vec<f64> = timer.values().map(|v| *v as f64).collect();

                    if timings.is_empty() {
                        continue
                    }

                    let mut sdata = Data::new(timings);

                    snapshots.insert(name.clone(), TimerSnapshot {
                        mean: sdata.mean().unwrap(),
                        p99: sdata.percentile(99)
                    });
                }
            },
            Err(e) => {
                error!("Could not acquire metrics timers mutex: {}", e);
            }
        }

        self.timer_snapshot_cache = snapshots.clone();
        self.timer_snapshot_generation += 1;

        snapshots
    }

    /// The last computed timer snapshots and their generation.
    pub fn cached_timer_snapshots(&self) -> (u64, HashMap<String, TimerSnapshot>) {
        (self.timer_snapshot_generation, self.timer_snapshot_cache.clone())
    }

    pub fn get_log_counts(&self) -> Result<LogCounts, Error> {
        self.log_monitor.get_counts()
    }

    pub fn reset_log_counts(&self) -> Result<(), Error> {
        self.log_monitor.reset_counts()
    }

    pub fn run_timer_maintenance(&self) {
        match self.timers.lock() {
            Ok(mut timers) => {
                for (name, timer) in timers.clone().iter() {
                    // Get rid of all timings older than 60 seconds.
                    let new_map: BTreeMap<DateTime<Utc>, i64> = timer
                        .range(Utc::now()-Duration::from_secs(60)..)
                        .map(|(&key, &value)| (key, value))
                        .collect();

                    timers.insert(name.clone(), new_map);
                }
            },
            Err(e) => {
                error!("Could not acquire metrics timers mutex for maintenance: {}", e);
            }
        }
    }
}

pub struct MetricsMonitor {
    metrics: Arc<Mutex<Metrics>>
}

impl MetricsMonitor {

    pub fn new(metrics: Arc<Mutex<Metrics>>) -> Self {
        Self { metrics }
    }

    pub fn run(&mut self) {
        loop {
            thread::sleep(Duration::from_secs(AVERAGE_INTERVAL.try_into().unwrap()));

            let mut all_channel_names: Vec<String> = vec![];
            all_channel_names.extend(WiredChannelName::iter().map(|c| c.to_string()));
            all_channel_names.extend(Dot11ChannelName::iter().map(|c| c.to_string()));
            all_channel_names.extend(BluetoothChannelName::iter().map(|c| c.to_string()));
            all_channel_names.extend(GenericChannelName::iter().map(|c| c.to_string()));

            match self.metrics.lock() {
                Ok(mut metrics) => {
                    for channel in all_channel_names {
                        let errors = metrics.get_channel_errors(&channel.to_string()).avg;

                        if errors > 0 { 
                            error!("Channel [{}] had <{}> submit errors in last <{}> seconds. \
                                You are losing packets/frames.", channel, errors, AVERAGE_INTERVAL);
                        }
                    }
                },
                Err(e) => error!("Could not acquire metrics mutex: {}", e)
            }
        }
    }

}

pub struct MetricsAggregator {
    metrics: Arc<Mutex<Metrics>>
}

impl MetricsAggregator {

    pub fn new(metrics: Arc<Mutex<Metrics>>) -> Self {
        Self { metrics }
    }

    pub fn run(&mut self) {
        loop {
            match self.metrics.lock() {
                Ok(mut metrics) => {
                    metrics.run_timer_maintenance();
                    metrics.calculate_averages();
                },
                Err(e) => { warn!("Could not acquire metrics mutex in aggregator: {}", e) }
            }

            thread::sleep(Duration::from_secs(AVERAGE_INTERVAL.try_into().unwrap()));
        }
    }

}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn accumulate_takes_the_first_reading_as_where_counting_starts() {
        let mut dropped = TotalWithAverage::default();
        dropped.accumulate(130);
        dropped.accumulate(130);
        dropped.accumulate(140);
        assert_eq!(dropped.total, 10);
    }

    #[test]
    fn accumulate_counts_the_first_reading_of_a_counter_that_starts_from_zero() {
        let mut dropped = TotalWithAverage::default();
        dropped.start_from_zero();
        dropped.accumulate(50);
        dropped.accumulate(50);
        dropped.accumulate(80);
        assert_eq!(dropped.total, 80);
    }

    #[test]
    fn a_new_capture_handle_counts_from_zero_again() {
        let mut dropped = TotalWithAverage::default();
        dropped.start_from_zero();
        dropped.accumulate(500);
        dropped.start_from_zero();
        dropped.accumulate(20);
        assert_eq!(dropped.total, 520);
    }

    #[test]
    fn accumulate_does_not_count_a_counter_that_steps_back() {
        let mut dropped = TotalWithAverage::default();
        dropped.accumulate(100);
        dropped.accumulate(130);
        dropped.accumulate(3);
        dropped.accumulate(5);
        assert_eq!(dropped.total, 32);
    }

    #[test]
    fn the_first_reading_after_a_reconnect_is_where_counting_starts_again() {
        let mut dropped = TotalWithAverage::default();
        dropped.accumulate(100);
        dropped.accumulate(130);
        dropped.start_from_next_reading();
        dropped.accumulate(400);
        dropped.accumulate(410);
        assert_eq!(dropped.total, 40);
    }

    #[test]
    fn a_capture_counts_drops_after_readings_of_zero() {
        let mut metrics = Metrics::new(Arc::new(LogMonitor::default()));
        metrics.register_new_capture("sona-test", CaptureType::WiFi);

        metrics.update_capture("sona-test", true, None, None, true);
        metrics.update_capture("sona-test", true, Some(0), None, false);
        metrics.update_capture("sona-test", true, None, None, true);
        metrics.update_capture("sona-test", true, Some(50), None, false);
        metrics.update_capture("sona-test", true, Some(80), None, false);

        assert_eq!(metrics.captures.get("sona-test").unwrap().dropped_buffer.total, 80);
    }

    #[test]
    fn a_capture_that_failed_takes_its_next_reading_as_where_counting_starts() {
        let mut metrics = Metrics::new(Arc::new(LogMonitor::default()));
        metrics.register_new_capture("sona-test", CaptureType::WiFi);

        metrics.update_capture("sona-test", true, Some(10), None, false);
        metrics.update_capture("sona-test", true, Some(30), None, false);
        metrics.mark_capture_as_failed("sona-test");
        metrics.update_capture("sona-test", true, Some(5), None, false);
        metrics.update_capture("sona-test", true, Some(9), None, false);

        assert_eq!(metrics.captures.get("sona-test").unwrap().dropped_buffer.total, 24);
    }

}
