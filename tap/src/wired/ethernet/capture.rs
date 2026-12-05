use std::sync::{Arc, Mutex};
use chrono::Utc;
use log::{debug, error, info};
use pcap::Device;

use crate::{
    messagebus::bus::Bus,
    metrics::Metrics
};
use crate::helpers::capture_stats::CaptureDropCounters;
use crate::wired::packets::EthernetData;

pub struct Capture {
    pub metrics: Arc<Mutex<Metrics>>,
    pub bus: Arc<Bus>,
    pub buffer_size: i32
}

impl Capture<> {

    #[allow(clippy::cast_possible_truncation)]
    pub fn run(&mut self, device_name: &str) {
        info!("Starting ethernet capture on [{}].", &device_name);

        let device = match pcap::Capture::from_device(device_name) {
            Ok(device) => {
                device
                    .immediate_mode(true)
                    .promisc(true)
                    .buffer_size(self.buffer_size)
            },
            Err(e) => {
                error!("Could not get PCAP device handle on [{}]: {}", &device_name, e);
                return;
            }
        };

        let mut handle = match device.open() {
            Ok(handle) => handle,
            Err(e) => {
                error!("Could not get PCAP capture handle on [{}]: {}", &device_name, e);
                return;
            }
        };

        if let Err(e) = handle.set_datalink(pcap::Linktype::ETHERNET) {
            error!("Could not set datalink type on [{}]: {}", &device_name, e);
            return;
        }

        if let Err(e) = handle.filter("ether proto (\\arp or \\ip or \\ip6)", true) {
            error!("Could not set filter on [{}]: {}", &device_name, e);
            return;
        }

        let mut drops = CaptureDropCounters::of_new_handle(&self.metrics, device_name);

        loop {
            drops.poll(&mut handle, device_name);

            let packet = match handle.next_packet() {
                Ok(packet) => packet,
                Err(pcap::Error::TimeoutExpired) => continue,
                Err(e) => {
                    error!("Ethernet capture on [{}] failed: {}", device_name, e);
                    return;
                }
            };

            let len = packet.data.len();

            match self.metrics.lock() {
                Ok(mut metrics) => {
                    metrics.increment_processed_bytes_total(len as u32);
                    metrics.update_capture(device_name, true, Some(drops.dropped), Some(drops.if_dropped), true);
                },
                Err(e) => error!("Could not acquire metrics mutex: {}", e)
            }

            if packet.len() < 15 {
                debug!("Packet too small. Wouldn't even fit Ethernet header. Skipping.");
                continue;
            }
            
            let data = EthernetData {
                data: packet.data.to_vec(),
                timestamp: Utc::now()
            };

            // Write to Ethernet broker pipeline.
            match self.bus.ethernet_broker.sender.lock() {
                Ok(mut sender) => { sender.send_packet(Arc::new(data), len as u32) },
                Err(e) => error!("Could not aquire ethernet broker channel mutex: {}", e)
            }
        }
    }

}