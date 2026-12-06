pub mod core;
mod progress;
pub mod transport;

#[cfg(test)]
mod tests;

use std::collections::VecDeque;
use std::io::Write;
use std::path::PathBuf;
use std::sync::{Arc, Mutex, MutexGuard};
use std::thread;
use std::time::{Duration, Instant};

use anyhow::Error;
use chrono::Utc;
use flate2::write::GzEncoder;
use log::{debug, error, info, log, warn};
use nix::time::{clock_gettime, ClockId};
use nzyme_tap_journal::JournalConfig;
use uuid::Uuid;

use crate::configuration::Configuration;
use crate::link::report_queue::core::{Now, Outcome, Outgoing, QueueCore, QueuedReport, Snapshot};
use crate::link::report_queue::progress::ProgressLog;
use crate::link::report_queue::transport::{HttpTransport, SendResult, Transport};
use crate::metrics::Metrics;
use crate::telemetry::{EventLog, TelemetryEvent};

const INBOX_MAX_BYTES: u64 = 32 * 1024 * 1024;
const IDLE_WAIT: Duration = Duration::from_millis(200);
const RESTART_WAIT: Duration = Duration::from_secs(5);
const RESTART_WAIT_MAX: Duration = Duration::from_secs(300);
const METRICS_INTERVAL: Duration = Duration::from_secs(1);
const BOOT_ID_PATH: &str = "/proc/sys/kernel/random/boot_id";

struct Inbox {
    reports: VecDeque<QueuedReport>,
    bytes: u64,
    dropped: u64,
}

pub struct ReportQueue {
    inbox: Mutex<Inbox>,
    core: Mutex<QueueCore>,
    transport: Box<dyn Transport>,
    metrics: Arc<Mutex<Metrics>>,
    events: Arc<EventLog>,
    journal_directory: String,
    boot_id: [u8; 16],
    started: Instant,
}

impl ReportQueue {
    pub fn new(configuration: &Configuration,
               metrics: Arc<Mutex<Metrics>>,
               events: Arc<EventLog>) -> Result<Arc<Self>, Error> {
        let transport = Box::new(HttpTransport::new(configuration)?);
        let journal = JournalConfig::new(
            PathBuf::from(&configuration.journal.directory),
            configuration.journal.max_size_bytes
        );

        Ok(Self::with_transport(journal, transport, metrics, events))
    }

    pub fn with_transport(journal: JournalConfig,
                          transport: Box<dyn Transport>,
                          metrics: Arc<Mutex<Metrics>>,
                          events: Arc<EventLog>) -> Arc<Self> {
        let boot_id = read_boot_id();
        let jitter_seed = u64::from_le_bytes(Uuid::new_v4().as_bytes()[..8].try_into().unwrap_or([1; 8]));
        let journal_directory = journal.directory.display().to_string();

        info!("Table reports that cannot be delivered are kept in the journal at [{}], up to {}.",
            journal_directory, progress::bytes(journal.max_size_bytes));

        Arc::new(Self {
            inbox: Mutex::new(Inbox { reports: VecDeque::new(), bytes: 0, dropped: 0 }),
            core: Mutex::new(QueueCore::new(journal, boot_id, jitter_seed)),
            transport,
            metrics,
            events,
            journal_directory,
            boot_id,
            started: Instant::now(),
        })
    }

    /// Never blocks on the network or the disk: tables call this while they hold their lock.
    pub fn submit(&self, path: &str, report: String) {
        let now = self.now();

        let mut encoder = GzEncoder::new(Vec::with_capacity(report.len() / 8), flate2::Compression::fast());
        let gzip_body = match encoder.write_all(report.as_bytes()).and_then(|_| encoder.finish()) {
            Ok(body) => body,
            Err(e) => {
                error!("Could not compress [{}] report: {}", path, e);
                return;
            }
        };

        let report = QueuedReport {
            id: *Uuid::new_v4().as_bytes(),
            path: path.to_string(),
            generated_at_ms: now.wall_ms,
            boot_id: self.boot_id,
            boot_clock_ms: now.boot_clock_ms,
            tap_version: env!("CARGO_PKG_VERSION").to_string(),
            gzip_body: Arc::new(gzip_body),
        };

        let mut inbox = lock(&self.inbox);
        inbox.bytes += report.size();
        inbox.reports.push_back(report);

        while inbox.bytes > INBOX_MAX_BYTES && inbox.reports.len() > 1 {
            if let Some(oldest) = inbox.reports.pop_front() {
                inbox.bytes -= oldest.size();
                inbox.dropped += 1;
            }
        }
    }

    pub fn spawn(self: &Arc<Self>) {
        let queue = self.clone();

        // Delivery must not end with a defect in it while the tap keeps recording.
        let worker = thread::Builder::new().name("report-queue".to_string()).spawn(move || {
            let mut wait = RESTART_WAIT;

            loop {
                let started = Instant::now();
                if std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| queue.run())).is_ok() {
                    continue;
                }

                // One that fails again right away would fail every few seconds for good.
                wait = if started.elapsed() > RESTART_WAIT_MAX { RESTART_WAIT } else { (wait * 2).min(RESTART_WAIT_MAX) };
                error!("Report delivery failed unexpectedly and is started again in {}. Reports are kept until then. \
                    Please report this.", progress::duration(wait.as_millis() as i64));
                thread::sleep(wait);

                lock(&queue.core).abandon_in_flight(queue.now());
            }
        });

        if let Err(e) = worker {
            error!("Could not start report delivery: {}", e);
        }
    }

    fn run(&self) {
        let mut metrics_published: Option<Instant> = None;
        let mut progress = ProgressLog::new(self.journal_directory.clone());
        let mut last_failure: Option<String> = None;

        loop {
            let now = self.now();

            let (outgoing, snapshot, write_micros) = {
                let mut core = lock(&self.core);
                self.move_inbox(&mut core, now);

                let write_started = Instant::now();
                let write_micros = core.maintain(now).then(|| write_started.elapsed().as_micros() as i64);

                let snapshot = metrics_published.is_none_or(|at| at.elapsed() >= METRICS_INTERVAL)
                    .then(|| core.snapshot(now));

                (core.next(now), snapshot, write_micros)
            };

            if let Some(snapshot) = snapshot {
                self.publish(&snapshot, write_micros);
                metrics_published = Some(Instant::now());

                for line in progress.observe(&snapshot, last_failure.as_deref(), now.boot_clock_ms) {
                    log!(line.level, "{}", line.text);
                }
            }

            let Some(outgoing) = outgoing else {
                thread::sleep(IDLE_WAIT);
                continue;
            };

            let started = Instant::now();
            let result = self.transport.send(&outgoing);
            let rtt_ms = started.elapsed().as_millis() as u64;

            debug!("Report [{}] {} of <{}> bytes, built {} ago: {} after <{}> ms.",
                outgoing.path, Uuid::from_bytes(outgoing.id), outgoing.gzip_body.len(),
                progress::duration(outgoing.age_ms), describe_answer(&result), rtt_ms);

            if !matches!(result.outcome, Outcome::Delivered | Outcome::Rejected { .. }) {
                last_failure = Some(describe_failure(&outgoing, &result));
            }

            self.events.push(TelemetryEvent::Report {
                path: outgoing.path.clone(),
                ok: result.outcome == Outcome::Delivered,
                status: result.status,
                rtt_ms,
                bytes: outgoing.gzip_body.len() as u64,
                error: result.error,
                age_ms: Some(outgoing.age_ms.max(0) as u64),
            });

            lock(&self.core).complete(outgoing.id, result.outcome, self.now());
        }
    }

    pub fn flush(&self) {
        let now = self.now();
        let mut core = lock(&self.core);
        self.move_inbox(&mut core, now);
        core.flush(now);

        let snapshot = core.snapshot(now);
        let in_memory = snapshot.pending_reports - snapshot.disk_reports;

        if snapshot.pending_reports == 0 {
            info!("No table reports were waiting for delivery when the tap stopped.");
        }

        if snapshot.disk_reports > 0 {
            info!("Journal at [{}] holds <{}> undelivered reports ({}), the oldest built {} ago. They are \
                delivered first when the tap starts again.", self.journal_directory, snapshot.disk_reports,
                progress::bytes(snapshot.disk_bytes), progress::duration(snapshot.oldest_age_ms));
        }

        if in_memory > 0 {
            warn!("<{}> undelivered reports could not be written to the journal at [{}] and are lost with the tap \
                stopping: {}.", in_memory, self.journal_directory,
                if snapshot.disk_low { "its file system has too little free space" } else { "it is not usable" });
        }
    }

    fn move_inbox(&self, core: &mut QueueCore, now: Now) {
        let (reports, dropped) = {
            let mut inbox = lock(&self.inbox);
            inbox.bytes = 0;
            (std::mem::take(&mut inbox.reports), std::mem::take(&mut inbox.dropped))
        };

        core.count_overflow(dropped, now);
        for report in reports {
            core.accept(report, now);
        }
    }

    fn publish(&self, snapshot: &Snapshot, write_micros: Option<i64>) {
        let mut metrics = lock(&self.metrics);

        metrics.set_gauge("journal.state", snapshot.state.as_gauge());
        metrics.set_gauge("journal.disk.usable", snapshot.disk_usable as i128);
        metrics.set_gauge("journal.disk.low_space", snapshot.disk_low as i128);
        metrics.set_gauge("journal.disk.bytes", snapshot.disk_bytes as i128);
        metrics.set_gauge("journal.disk.max_bytes", snapshot.disk_max_bytes as i128);
        metrics.set_gauge("journal.memory.bytes", snapshot.memory_bytes as i128);
        metrics.set_gauge("journal.pending.reports", snapshot.pending_reports as i128);
        metrics.set_gauge("journal.pending.oldest_age_seconds", (snapshot.oldest_age_ms / 1000) as i128);
        metrics.set_gauge("journal.discarded.overflow.last_hour", snapshot.overflow_last_hour as i128);
        metrics.set_gauge("journal.discarded.rejected.last_hour", snapshot.rejected_last_hour as i128);

        let totals = &snapshot.totals;
        metrics.set_gauge("journal.delivered.total", totals.delivered as i128);
        metrics.set_gauge("journal.delivered.late.total", totals.delivered_late as i128);
        metrics.set_gauge("journal.written.bytes.total", totals.written_bytes as i128);
        metrics.set_gauge("journal.discarded.overflow.total", totals.discarded_overflow as i128);
        metrics.set_gauge("journal.discarded.rejected.total", totals.discarded_rejected as i128);
        metrics.set_gauge("journal.discarded.damaged.total", totals.discarded_damaged as i128);
        metrics.set_gauge("journal.discarded.unauthorized.total", totals.discarded_unauthorized as i128);
        metrics.set_gauge("journal.discarded.cleared.total", totals.discarded_cleared as i128);
        metrics.set_gauge("journal.errors.io.total", totals.io_errors as i128);

        if let Some(micros) = write_micros {
            metrics.record_timer("journal.timer.write", micros);
        }
    }

    fn now(&self) -> Now {
        let boot_clock_ms = match clock_gettime(ClockId::CLOCK_BOOTTIME) {
            Ok(time) => time.tv_sec() as u64 * 1000 + time.tv_nsec() as u64 / 1_000_000,
            Err(_) => self.started.elapsed().as_millis() as u64,
        };

        Now { boot_clock_ms, wall_ms: Utc::now().timestamp_millis() }
    }
}

fn describe_answer(result: &SendResult) -> String {
    match (&result.error, result.status) {
        (Some(error), _) => format!("no answer ({})", error),
        (None, Some(status)) => format!("HTTP {}", status),
        (None, None) => "no answer".to_string(),
    }
}

fn describe_failure(report: &Outgoing, result: &SendResult) -> String {
    match (&result.error, result.status) {
        (Some(error), _) => format!("the leader could not be reached ({})", error),
        (None, Some(401)) => "the leader does not accept the secret of this tap (HTTP 401)".to_string(),
        (None, Some(410)) => "the leader knows this tap as deleted (HTTP 410)".to_string(),
        (None, Some(500)) => format!(
            "the leader failed to store the [{}] report [{}] (HTTP 500), its log says why",
            report.path, Uuid::from_bytes(report.id)
        ),
        (None, Some(status @ (429 | 503))) => format!(
            "the leader asked to wait (HTTP {}), it is busy or its database is not available", status
        ),
        (None, Some(status)) => format!("the leader answered a [{}] report with HTTP {}", report.path, status),
        (None, None) => "the leader did not answer".to_string(),
    }
}

// A thread that panicked while it held a lock must not take report delivery down with it.
fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

fn read_boot_id() -> [u8; 16] {
    std::fs::read_to_string(BOOT_ID_PATH).ok()
        .and_then(|id| Uuid::parse_str(id.trim()).ok())
        .map(|id| *id.as_bytes())
        // Without a boot ID, reports of an earlier run keep the time they were stamped with.
        .unwrap_or_else(|| *Uuid::new_v4().as_bytes())
}
