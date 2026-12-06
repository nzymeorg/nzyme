use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use log::error;
use crate::wired::packets::SocksTunnel;
use crate::protocols::parsers::l4_key::L4Key;
use crate::helpers::timer::{record_timer, Timer};
use crate::link::report_queue::ReportQueue;
use crate::link::reports::socks_tunnels_report;
use crate::metrics::Metrics;
use crate::state::tables::table_helpers::clear_mutex_hashmap;

pub struct SocksTable {
    reports: Arc<ReportQueue>,
    metrics: Arc<Mutex<Metrics>>,
    tunnels: Mutex<HashMap<L4Key, SocksTunnel>>
}

impl SocksTable {

    pub fn new(reports: Arc<ReportQueue>, metrics: Arc<Mutex<Metrics>>) -> Self {
        Self {
            reports,
            metrics,
            tunnels: Mutex::new(HashMap::new())
        }
    }

    pub fn register_tunnel(&mut self, tunnel_ref: Arc<SocksTunnel>) {
        let tunnel = (*tunnel_ref.clone()).clone(); // Escape Arc.

        match self.tunnels.lock() {
            Ok(mut tunnels) => {
                /*
                 * We insert new tunnel or overwrite existing one. The tagger always returns a
                 * fully up-to-date representation of the tunnel with all members accurate.
                 */
                tunnels.insert(tunnel.tcp_session_key.clone(), tunnel);
            },
            Err(e) => error!("Could not acquired SOCKS tunnels table mutex: {}", e)
        }
    }

    pub fn process_report(&self) {
        match self.tunnels.lock() {
            Ok(tunnels) => {
                // Generate JSON.
                let mut timer = Timer::new();
                let report = match serde_json::to_string(&socks_tunnels_report::generate(&tunnels)) {
                    Ok(report) => report,
                    Err(e) => {
                        error!("Could not serialize SOCKS tunnels report: {}", e);
                        return;
                    }
                };
                timer.stop();
                record_timer(
                    timer.elapsed_microseconds(),
                    "tables.socks.timer.report_generation",
                    &self.metrics
                );

                // Send report.
                self.reports.submit("socks/tunnels", report);
            },
            Err(e) => {
                error!("Could not acquire SOCKS tunnels table mutex for report generation: {}", e);
            }
        }

        // Clean up.
        clear_mutex_hashmap(&self.tunnels);
    }

    pub fn calculate_metrics(&self) {
        let tunnels_size: i128 = match self.tunnels.lock() {
            Ok(d) => d.len() as i128,
            Err(e) => {
                error!("Could not acquire mutex to calculate SOCKS tunnels table size: {}", e);

                -1
            }
        };

        match self.metrics.lock() {
            Ok(mut metrics) => {
                metrics.set_gauge("tables.socks.tunnels.size", tunnels_size);
            },
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }
    }

}