use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use log::error;
use crate::wired::packets::VncSession;
use crate::protocols::parsers::l4_key::L4Key;
use crate::helpers::timer::{record_timer, Timer};
use crate::link::report_queue::ReportQueue;
use crate::link::reports::vnc_sessions_report;
use crate::metrics::Metrics;
use crate::state::tables::table_helpers::take_mutex_hashmap;

pub struct VncTable {
    reports: Arc<ReportQueue>,
    metrics: Arc<Mutex<Metrics>>,
    sessions: Mutex<HashMap<L4Key, VncSession>>
}

impl VncTable {

    pub fn new(reports: Arc<ReportQueue>, metrics: Arc<Mutex<Metrics>>) -> Self {
        Self {
            reports,
            metrics,
            sessions: Mutex::new(HashMap::new())
        }
    }

    pub fn register_session(&self, session: &VncSession) {
        let session = session.clone();

        match self.sessions.lock() {
            Ok(mut sessions) => {
                sessions.insert(session.tcp_session_key.clone(), session);
            },
            Err(e) => error!("Could not acquire VNC sessions table mutex: {}", e)
        }
    }

    pub fn process_report(&self) {
        let sessions = take_mutex_hashmap(&self.sessions);
        if sessions.is_empty() {
            return;
        }

        let mut timer = Timer::new();
        let report = match serde_json::to_string(&vnc_sessions_report::generate(&sessions)) {
            Ok(report) => report,
            Err(e) => {
                error!("Could not serialize VNC sessions report: {}", e);
                return;
            }
        };
        timer.stop();
        record_timer(timer.elapsed_microseconds(), "tables.vnc.timer.report_generation", &self.metrics);

        self.reports.submit("vnc/sessions", report);
    }

    pub fn calculate_metrics(&self) {
        let sessions_size: i128 = match self.sessions.lock() {
            Ok(s) => s.len() as i128,
            Err(e) => {
                error!("Could not acquire mutex to calculate VNC sessions table size: {}", e);

                -1
            }
        };

        match self.metrics.lock() {
            Ok(mut metrics) => {
                metrics.set_gauge("tables.vnc.sessions.size", sessions_size);
            },
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }
    }

}