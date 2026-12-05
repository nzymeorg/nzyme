use std::sync::{Arc, Mutex};
use std::time::Instant;

use log::{debug, error, info};

use crate::{
    messagebus::bus::Bus,
    metrics::Metrics,
};
use crate::helpers::capture_stats::CaptureDropCounters;
use crate::wireless::dot11::capture_helpers::prepare_device;
use crate::wireless::dot11::channel_change_guard::{micros_since_epoch, rejected_frames_gauge_name, ChannelChangeGuard};
use crate::wireless::dot11::frames::Dot11CaptureSource::Acquisition;
use crate::wireless::dot11::frames::Dot11RawFrame;

pub struct Capture {
    pub metrics: Arc<Mutex<Metrics>>,
    pub bus: Arc<Bus>,
    pub channel_change_guard: Arc<ChannelChangeGuard>,
    pub buffer_size: i32
}

impl Capture {

    pub fn run(&mut self, device_name: &str) {
        info!("Starting WiFi capture on [{}]", device_name);

        if let Err(e) = prepare_device(device_name) {
            error!("Could not prepare device [{}]: {}", device_name, e);
            return;
        }

        let device = match pcap::Capture::from_device(device_name) {
            Ok(device) => {
                // Without a snapshot length, every frame takes 262,144 bytes of the buffer.
                device
                    .immediate_mode(true)
                    .promisc(true)
                    .snaplen(65_535)
                    .buffer_size(self.buffer_size)
            },
            Err(e) => {
                error!("Could not get PCAP device handle on [{}]: {}", device_name, e);
                return;
            }
        };

        let mut handle = match device.open() {
            Ok(handle) => handle,
            Err(e) => {
                error!("Could not get PCAP capture handle on [{}]: {}", device_name, e);
                return;
            }
        };

        if let Err(e) = handle.set_datalink(pcap::Linktype::IEEE802_11_RADIOTAP) {
            error!("Could not set datalink type on [{}]: {}", device_name, e);
            return;
        }

        if let Err(e) = handle.filter("", true) {
            error!("Could not set filter on [{}]: {}", device_name, e);
            return;
        }

        let mut drops = CaptureDropCounters::of_new_handle(&self.metrics, device_name);
        let rejected_frames_gauge = rejected_frames_gauge_name(device_name);

        loop {
            drops.poll(&mut handle, device_name);

            let frame = match handle.next_packet() {
                Ok(packet) => packet,
                Err(pcap::Error::TimeoutExpired) => continue,
                Err(e) => {
                    error!("WiFi capture on [{}] failed: {}", device_name, e);
                    return;
                }
            };

            let captured_at = Instant::now();
            let length = frame.data.len();
            // The fields are 32 bits wide on 32-bit ARM.
            #[allow(clippy::useless_conversion)]
            let received_at = micros_since_epoch(
                i64::from(frame.header.ts.tv_sec), i64::from(frame.header.ts.tv_usec)
            );
            let rejected_frames = self.channel_change_guard.reject(device_name, received_at);

            match self.metrics.lock() {
                Ok(mut metrics) => {
                    if let Some(rejected_frames) = rejected_frames {
                        metrics.set_gauge(&rejected_frames_gauge, i128::from(rejected_frames));
                    }

                    metrics.increment_processed_bytes_total(length as u32);
                    metrics.update_capture(device_name, true, Some(drops.dropped), Some(drops.if_dropped), true);
                },
                Err(e) => error!("Could not acquire metrics mutex: {}", e)
            }

            if rejected_frames.is_some() {
                continue;
            }

            if length < 4 {
                debug!("Packet too small. Wouldn't even fit radiotap length information. \
                    Skipping.");
                continue;
            }

            let data = Dot11RawFrame {
                capture_source: Acquisition,
                interface_name: device_name.to_string(),
                data: frame.data.to_vec(),
                captured_at
            };
        
            // Write to Dot11 broker pipeline.
            match self.bus.dot11_broker.sender.lock() {
                Ok(mut sender) => { sender.send_packet(Arc::new(data), length as u32) },
                Err(e) => error!("Could not acquire 802.11 handler broker mutex: {}", e)
            }
        }
    }
}