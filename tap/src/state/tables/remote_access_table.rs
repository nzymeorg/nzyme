use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use chrono::{DateTime, Utc};
use log::error;
use crate::wired::packets::{RemoteAccessProtocol, RemoteAccessSession};
use crate::protocols::parsers::l4_key::L4Key;
use crate::helpers::timer::{record_timer, Timer};
use crate::link::report_queue::ReportQueue;
use crate::link::reports::remote_access_sessions_report;
use crate::metrics::Metrics;
use crate::state::tables::table_helpers::take_mutex_hashmap;

// Two sessions between the same sockets within one report are told apart by their start.
pub type RemoteAccessSessionKey = (RemoteAccessProtocol, L4Key, DateTime<Utc>);

pub struct RemoteAccessTable {
    reports: Arc<ReportQueue>,
    metrics: Arc<Mutex<Metrics>>,
    sessions: Mutex<HashMap<RemoteAccessSessionKey, RemoteAccessSession>>
}

impl RemoteAccessTable {

    pub fn new(reports: Arc<ReportQueue>, metrics: Arc<Mutex<Metrics>>) -> Self {
        Self {
            reports,
            metrics,
            sessions: Mutex::new(HashMap::new())
        }
    }

    pub fn register_session(&self, session: &RemoteAccessSession) {
        let session = session.clone();
        let key = (session.protocol, session.session_key.clone(), session.established_at);

        match self.sessions.lock() {
            Ok(mut sessions) => {
                sessions.insert(key, session);
            },
            Err(e) => error!("Could not acquire remote access sessions table mutex: {}", e)
        }
    }

    pub fn process_report(&self) {
        let sessions = take_mutex_hashmap(&self.sessions);
        if sessions.is_empty() {
            return;
        }

        let mut timer = Timer::new();
        let report = match serde_json::to_string(&remote_access_sessions_report::generate(&sessions)) {
            Ok(report) => report,
            Err(e) => {
                error!("Could not serialize remote access sessions report: {}", e);
                return;
            }
        };
        timer.stop();
        record_timer(timer.elapsed_microseconds(), "tables.remote_access.timer.report_generation", &self.metrics);

        self.reports.submit("remoteaccess/sessions", report);
    }

    pub fn calculate_metrics(&self) {
        let sessions_size: i128 = match self.sessions.lock() {
            Ok(s) => s.len() as i128,
            Err(e) => {
                error!("Could not acquire mutex to calculate remote access sessions table size: {}", e);
                -1
            }
        };

        match self.metrics.lock() {
            Ok(mut metrics) => {
                metrics.set_gauge("tables.remote_access.sessions.size", sessions_size);
            },
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }
    }

}
