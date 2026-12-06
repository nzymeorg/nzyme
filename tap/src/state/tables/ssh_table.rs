use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use log::error;
use crate::wired::packets::SshSession;
use crate::protocols::parsers::l4_key::L4Key;
use crate::helpers::timer::{record_timer, Timer};
use crate::link::report_queue::ReportQueue;
use crate::link::reports::ssh_sessions_report;
use crate::metrics::Metrics;
use crate::state::tables::table_helpers::clear_mutex_hashmap;

pub struct SshTable {
    reports: Arc<ReportQueue>,
    metrics: Arc<Mutex<Metrics>>,
    sessions: Mutex<HashMap<L4Key, SshSession>>
}

impl SshTable {

    pub fn new(reports: Arc<ReportQueue>, metrics: Arc<Mutex<Metrics>>) -> Self {
        Self {
            reports,
            metrics,
            sessions: Mutex::new(HashMap::new())
        }
    }

    pub fn register_session(&self, session_ref: Arc<SshSession>) {
        let session = (*session_ref).clone(); // Escape Arc.

        match self.sessions.lock() {
            Ok(mut sessions) => {
                /*
                 * We insert new session or overwrite existing one. The tagger always returns a
                 * fully up-to-date representation of the session with all members accurate.
                 */
                sessions.insert(session.tcp_session_key.clone(), session);
            },
            Err(e) => error!("Could not acquired SSH sessions table mutex: {}", e)
        }
    }

    pub fn process_report(&self) {
        match self.sessions.lock() {
            Ok(sessions) => {
                // Generate JSON.
                let mut timer = Timer::new();
                let report = match serde_json::to_string(&ssh_sessions_report::generate(&sessions)) {
                    Ok(report) => report,
                    Err(e) => {
                        error!("Could not serialize SSH sessions report: {}", e);
                        return;
                    }
                };
                timer.stop();
                record_timer(
                    timer.elapsed_microseconds(),
                    "tables.ssh.timer.report_generation",
                    &self.metrics
                );

                // Send report.
                self.reports.submit("ssh/sessions", report);
            },
            Err(e) => {
                error!("Could not acquire SSH sessions table mutex for report generation: {}", e);
            }
        }

        // Clean up.
        clear_mutex_hashmap(&self.sessions);
    }

    pub fn calculate_metrics(&self) {
        let sessions_size: i128 = match self.sessions.lock() {
            Ok(s) => s.len() as i128,
            Err(e) => {
                error!("Could not acquire mutex to calculate SSH sessions table size: {}", e);

                -1
            }
        };

        match self.metrics.lock() {
            Ok(mut metrics) => {
                metrics.set_gauge("tables.ssh.sessions.size", sessions_size);
            },
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }
    }

}