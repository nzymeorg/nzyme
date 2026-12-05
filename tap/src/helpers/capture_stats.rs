use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use log::error;
use pcap::{Active, Capture};
use crate::metrics::Metrics;

const POLL_INTERVAL: Duration = Duration::from_secs(1);

pub struct CaptureDropCounters {
    pub dropped: u32,
    pub if_dropped: u32,
    polled_at: Option<Instant>,
    failing: bool
}

impl CaptureDropCounters {

    pub fn of_new_handle(metrics: &Arc<Mutex<Metrics>>, device_name: &str) -> Self {
        match metrics.lock() {
            Ok(mut metrics) => metrics.start_capture_drop_counters_from_zero(device_name),
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }

        Self { dropped: 0, if_dropped: 0, polled_at: None, failing: false }
    }

    pub fn poll(&mut self, handle: &mut Capture<Active>, device_name: &str) {
        if self.polled_at.is_some_and(|at| at.elapsed() < POLL_INTERVAL) {
            return;
        }

        self.polled_at = Some(Instant::now());

        match handle.stats() {
            Ok(stats) => {
                self.dropped = stats.dropped;
                self.if_dropped = stats.if_dropped;
                self.failing = false;
            },
            Err(e) => {
                if !self.failing {
                    error!("Could not fetch handle stats for capture [{}]: {}", device_name, e);
                }

                self.failing = true;
            }
        }
    }

}
