use std::sync::{Arc, Mutex};
use std::thread;
use clokwerk::{Scheduler, TimeUnits};
use log::{error, info};
use crate::state::arp_state::ArpState;
use crate::metrics::Metrics;
use crate::protocols::tools::checksum;
use crate::protocols::tools::ip_tools::reassembly_metrics;

pub struct State {
    pub arp: Arc<Mutex<ArpState>>,
    metrics: Arc<Mutex<Metrics>>
}

impl State {
    
    pub fn new(metrics: Arc<Mutex<Metrics>>) -> Self {
        Self {
            arp: Arc::new(Mutex::new(ArpState::new(metrics.clone()))),
            metrics
        }
    }

    pub fn initialize(&self) {
        info!("Initializing state.");
        let mut scheduler = Scheduler::new();

        let retention_arp = self.arp.clone();
        scheduler.every(1.minutes()).run(move || {
            Self::retention_clean(&retention_arp);
        });

        let metrics_arp = self.arp.clone();
        let metrics = self.metrics.clone();
        scheduler.every(10.seconds()).run(move || {
            Self::calculate_metrics(&metrics_arp);
            Self::calculate_packet_metrics(&metrics);
        });

        thread::spawn(move || {
            loop {
                scheduler.run_pending();
                thread::sleep(std::time::Duration::from_secs(1));
            }
        });
    }

    fn calculate_metrics(arp: &Arc<Mutex<ArpState>>) {
        match arp.lock() {
            Ok(arp) => arp.calculate_metrics(),
            Err(e) => error!("Could not acquire ARP state for metrics calculation: {}", e)
        }
    }

    fn calculate_packet_metrics(metrics: &Arc<Mutex<Metrics>>) {
        // Also ends the packets that waited too long while no fragment arrived.
        let reassembly = reassembly_metrics();
        let checksums = checksum::counters();

        match metrics.lock() {
            Ok(mut metrics) => {
                metrics.set_gauge("packets.ipv4.fragments.dropped", i128::from(reassembly.counters.dropped_fragments_ipv4));
                metrics.set_gauge("packets.ipv6.fragments.dropped", i128::from(reassembly.counters.dropped_fragments_ipv6));
                metrics.set_gauge("packets.reassembly.completed", i128::from(reassembly.counters.completed));
                metrics.set_gauge("packets.reassembly.timed_out", i128::from(reassembly.counters.timed_out));
                metrics.set_gauge("packets.reassembly.evicted", i128::from(reassembly.counters.evicted));
                metrics.set_gauge("packets.reassembly.discarded", i128::from(reassembly.counters.discarded));
                metrics.set_gauge("packets.reassembly.pending", reassembly.pending_packets as i128);
                metrics.set_gauge("packets.reassembly.pending_bytes", reassembly.pending_bytes as i128);
                metrics.set_gauge("packets.checksums.ipv4.invalid", i128::from(checksums.invalid_ipv4_headers));
                metrics.set_gauge("packets.checksums.tcp.invalid", i128::from(checksums.invalid_tcp));
                metrics.set_gauge("packets.checksums.udp.invalid", i128::from(checksums.invalid_udp));
                metrics.set_gauge("packets.checksums.offloaded", i128::from(checksums.offloaded));
            },
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }
    }

    fn retention_clean(arp: &Arc<Mutex<ArpState>>) {
        match arp.lock() {
            Ok(mut arp) => arp.retention_clean(),
            Err(e) => error!("Could not acquire ARP state for retention cleaning: {}", e)
        }
    }
    
}