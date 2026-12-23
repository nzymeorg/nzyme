use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use log::error;
use crate::wired::packets::{RdpSession, RdpUdpTransport};
use crate::protocols::parsers::l4_key::L4Key;
use crate::helpers::timer::{record_timer, Timer};
use crate::link::report_queue::ReportQueue;
use crate::link::reports::rdp_sessions_report;
use crate::metrics::Metrics;
use crate::state::tables::table_helpers::take_mutex_hashmap;

pub struct RdpTable {
    reports: Arc<ReportQueue>,
    metrics: Arc<Mutex<Metrics>>,
    sessions: Mutex<HashMap<L4Key, RdpSession>>,
    udp_transports: Mutex<HashMap<L4Key, RdpUdpTransport>>
}

impl RdpTable {

    pub fn new(reports: Arc<ReportQueue>, metrics: Arc<Mutex<Metrics>>) -> Self {
        Self {
            reports,
            metrics,
            sessions: Mutex::new(HashMap::new()),
            udp_transports: Mutex::new(HashMap::new())
        }
    }

    pub fn register_session(&self, session: &RdpSession) {
        match self.sessions.lock() {
            Ok(mut sessions) => {
                sessions.insert(session.tcp_session_key.clone(), session.clone());
            },
            Err(e) => error!("Could not acquire RDP sessions table mutex: {}", e)
        }
    }

    pub fn register_udp_transports(&self, batch: &[RdpUdpTransport]) {
        match self.udp_transports.lock() {
            Ok(mut transports) => {
                for transport in batch {
                    transports.insert(transport.sockets.clone(), transport.clone());
                }
            },
            Err(e) => error!("Could not acquire RDP UDP transports table mutex: {}", e)
        }
    }

    pub fn process_report(&self) {
        let sessions = take_mutex_hashmap(&self.sessions);
        let udp_transports = take_mutex_hashmap(&self.udp_transports);
        if sessions.is_empty() && udp_transports.is_empty() {
            return;
        }

        let mut timer = Timer::new();
        let report = match serde_json::to_string(&rdp_sessions_report::generate(&sessions, &udp_transports)) {
            Ok(report) => report,
            Err(e) => {
                error!("Could not serialize RDP sessions report: {}", e);
                return;
            }
        };
        timer.stop();
        record_timer(timer.elapsed_microseconds(), "tables.rdp.timer.report_generation", &self.metrics);

        self.reports.submit("rdp/sessions", report);
    }

    pub fn calculate_metrics(&self) {
        let sessions_size: i128 = match self.sessions.lock() {
            Ok(s) => s.len() as i128,
            Err(e) => {
                error!("Could not acquire mutex to calculate RDP sessions table size: {}", e);

                -1
            }
        };

        let udp_transports_size: i128 = match self.udp_transports.lock() {
            Ok(t) => t.len() as i128,
            Err(e) => {
                error!("Could not acquire mutex to calculate RDP UDP transports table size: {}", e);

                -1
            }
        };

        match self.metrics.lock() {
            Ok(mut metrics) => {
                metrics.set_gauge("tables.rdp.sessions.size", sessions_size);
                metrics.set_gauge("tables.rdp.udp_transports.size", udp_transports_size);
            },
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }
    }

}