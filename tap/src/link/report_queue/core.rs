use std::collections::{HashMap, VecDeque};
use std::sync::Arc;

use log::{error, info, warn};

use crate::link::report_queue::progress;
use nzyme_tap_journal::{inspect, AppendError, Compression, Counters, Journal, JournalConfig, NewRecord};

pub const SPILL_AFTER_MS: u64 = 30_000;
pub const MEMORY_SPILL_BYTES: u64 = 8 * 1024 * 1024;
pub const MEMORY_MAX_BYTES: u64 = 32 * 1024 * 1024;

const JOURNAL_RETRY_MS: u64 = 10_000;
/// How long delivery waits for a journal that cannot be opened before it goes on without it.
pub const JOURNAL_HOLD_MS: u64 = 120_000;

pub const UNAUTHORIZED_RETRY_MS: u64 = 60_000;
pub const UNAUTHORIZED_GRACE_MS: u64 = 24 * 3600 * 1000;

const BACKOFF_MAX_MS: u64 = 60_000;
const RETRY_AFTER_MAX_MS: u64 = 300_000;

/// A leader that only asks to wait for this long is not delivering either.
pub const DEFERRED_IS_FAILING_MS: u64 = 30_000;

/// A report the leader fails on (HTTP 500) this often and for this long is tested against the report behind it.
pub const POISON_SERVER_ERRORS: u32 = 4;
pub const POISON_AFTER_MS: u64 = 2 * 60_000;
/// The same for a report that fails in any other way, like one the leader never answers in time.
pub const POISON_FAILURES: u32 = 5;
pub const POISON_STUCK_MS: u64 = 15 * 60_000;
/// After a report was given up, the next reports of its table are tested after their first failure for this long.
pub const FAILING_TABLE_MS: u64 = 10 * 60_000;
/// How far behind a failing report a report of another table is looked for to test it against.
const PROBE_LOOKAHEAD: usize = 8;
/// The leader fails in general if it fails on this many reports of other tables too.
const PROBES_BEFORE_STARTING_OVER: usize = 3;
/// A report that is not answered after the one behind it was taken is given up after this many such rounds. A
/// single one says little on a link that loses requests.
const UNANSWERED_ROUNDS_BEFORE_GIVING_UP: u32 = 3;

const JOURNAL_ERROR_REMINDER_MS: u64 = 10 * 60_000;
const REFUSAL_LOG_INTERVAL_MS: u64 = 60_000;

const LATE_AFTER_MS: i64 = 60_000;
const RECENT_WINDOW_MS: u64 = 3_600_000;
const CLEAR_CHECK_INTERVAL_MS: u64 = 1_000;
const SPACE_CHECK_INTERVAL_MS: u64 = 10_000;

#[derive(Clone, Copy, Debug)]
pub struct Now {
    pub boot_clock_ms: u64,
    pub wall_ms: i64,
}

#[derive(Clone, Debug)]
pub struct QueuedReport {
    pub id: [u8; 16],
    pub path: String,
    pub generated_at_ms: i64,
    pub boot_id: [u8; 16],
    pub boot_clock_ms: u64,
    pub tap_version: String,
    pub gzip_body: Arc<Vec<u8>>,
}

/// What a report takes in memory next to its body. Reports of empty tables are little else.
const REPORT_OVERHEAD_BYTES: u64 = 300;

impl QueuedReport {
    pub fn size(&self) -> u64 {
        self.gzip_body.len() as u64 + REPORT_OVERHEAD_BYTES
    }
}

#[derive(Clone, Debug)]
pub struct Outgoing {
    pub id: [u8; 16],
    pub path: String,
    pub generated_at_ms: i64,
    pub age_ms: i64,
    pub gzip_body: Arc<Vec<u8>>,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Outcome {
    Delivered,
    /// The leader will never take this report.
    Rejected { status: u16 },
    /// The leader knows this tap as deleted.
    Gone,
    Unauthorized,
    ServerError,
    Unavailable { retry_after_ms: Option<u64> },
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum State {
    Live,
    Buffering,
    CatchingUp,
    Suspended,
}

impl State {
    pub fn as_gauge(self) -> i128 {
        match self {
            State::Live => 0,
            State::Buffering => 1,
            State::CatchingUp => 2,
            State::Suspended => 3,
        }
    }
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Totals {
    pub delivered: u64,
    pub delivered_late: u64,
    pub failed_attempts: u64,
    /// Attempts the leader answered by asking to wait.
    pub deferred: u64,
    pub written_bytes: u64,
    pub discarded_overflow: u64,
    /// The part of `discarded_overflow` that made room on a file system that ran low, and the part that did not
    /// fit into memory. The rest made room in a journal that had reached its size.
    pub discarded_low_space: u64,
    pub discarded_memory: u64,
    pub discarded_rejected: u64,
    pub discarded_damaged: u64,
    pub discarded_unauthorized: u64,
    pub discarded_cleared: u64,
    pub damaged_bytes: u64,
    pub io_errors: u64,
}

#[derive(Clone, Copy, Debug)]
pub struct Snapshot {
    pub state: State,
    pub disk_usable: bool,
    pub disk_low: bool,
    pub disk_bytes: u64,
    pub disk_max_bytes: u64,
    pub memory_bytes: u64,
    pub pending_reports: u64,
    pub disk_reports: u64,
    pub oldest_age_ms: i64,
    pub unauthorized: bool,
    pub unauthorized_for_ms: u64,
    pub waiting_for_journal: bool,
    pub overflow_last_hour: u64,
    pub rejected_last_hour: u64,
    pub totals: Totals,
}

struct InFlight {
    id: [u8; 16],
    is_probe: bool,
}

struct HeadTrouble {
    id: [u8; 16],
    failures: u32,
    server_errors: u32,
    first_ms: u64,
    /// The leader took a report behind this one after it failed, and this one has not been tried since.
    probed: bool,
    failed_probes: Vec<[u8; 16]>,
    unanswered_rounds: u32,
}

#[derive(Default)]
struct RefusalLog {
    last_ms: Option<u64>,
    unreported: u64,
}

#[derive(Default)]
struct RecentCounter {
    minutes: VecDeque<(u64, u64)>,
}

impl RecentCounter {
    fn add(&mut self, now_ms: u64, count: u64) {
        if count == 0 {
            return;
        }

        let minute = now_ms / 60_000;
        match self.minutes.back_mut() {
            Some((last, total)) if *last == minute => *total += count,
            _ => self.minutes.push_back((minute, count)),
        }
    }

    fn total(&mut self, now_ms: u64) -> u64 {
        let oldest = now_ms.saturating_sub(RECENT_WINDOW_MS) / 60_000;
        while self.minutes.front().is_some_and(|(minute, _)| *minute < oldest) {
            self.minutes.pop_front();
        }

        self.minutes.iter().map(|(_, count)| count).sum()
    }
}

pub struct QueueCore {
    journal_config: JournalConfig,
    boot_id: [u8; 16],
    memory: VecDeque<QueuedReport>,
    memory_bytes: u64,
    journal: Option<Journal>,
    journal_counters_seen: Counters,
    journal_unusable_since_ms: Option<u64>,
    journal_retry_at_ms: u64,
    last_journal_error: Option<String>,
    /// Reports went out while the journal could not be read. What it still holds is older than those.
    delivered_past_journal: bool,
    disk_head: Option<(u64, QueuedReport)>,
    disk_low: bool,
    last_space_check_ms: u64,
    last_disk: (u64, u64),
    last_journal_error_ms: u64,
    suspended: bool,
    unauthorized_since_ms: Option<u64>,
    unauthorized_last_ms: Option<u64>,
    unauthorized_for_ms: u64,
    failing_tables: HashMap<String, u64>,
    refusal_log: RefusalLog,
    failures: u32,
    deferred_since_ms: Option<u64>,
    next_attempt_ms: u64,
    head_trouble: Option<HeadTrouble>,
    /// The leader has these reports already: they were sent ahead of one in front of them to test that one.
    answered_ahead: VecDeque<[u8; 16]>,
    in_flight: Option<InFlight>,
    last_clear_check_ms: u64,
    totals: Totals,
    recent_overflow: RecentCounter,
    recent_rejected: RecentCounter,
    jitter: u64,
}

impl QueueCore {
    pub fn new(journal_config: JournalConfig, boot_id: [u8; 16], jitter_seed: u64) -> Self {
        Self {
            journal_config,
            boot_id,
            memory: VecDeque::new(),
            memory_bytes: 0,
            journal: None,
            journal_counters_seen: Counters::default(),
            journal_unusable_since_ms: None,
            journal_retry_at_ms: 0,
            last_journal_error: None,
            delivered_past_journal: false,
            disk_head: None,
            disk_low: false,
            last_space_check_ms: 0,
            last_disk: (0, 0),
            last_journal_error_ms: 0,
            suspended: false,
            unauthorized_since_ms: None,
            unauthorized_last_ms: None,
            unauthorized_for_ms: 0,
            failing_tables: HashMap::new(),
            refusal_log: RefusalLog::default(),
            failures: 0,
            deferred_since_ms: None,
            next_attempt_ms: 0,
            head_trouble: None,
            answered_ahead: VecDeque::new(),
            in_flight: None,
            last_clear_check_ms: 0,
            totals: Totals::default(),
            recent_overflow: RecentCounter::default(),
            recent_rejected: RecentCounter::default(),
            jitter: jitter_seed | 1,
        }
    }

    pub fn accept(&mut self, report: QueuedReport, now: Now) {
        if self.suspended {
            // One report is kept to find out when the leader takes reports again.
            let dropped = self.memory.len() as u64;
            self.memory.clear();
            self.memory_bytes = 0;
            self.totals.discarded_unauthorized += dropped;
        }

        self.memory_bytes += report.size();
        self.memory.push_back(report);
        self.enforce_memory_limit(now);
    }

    /// For reports that were dropped because memory was full.
    pub fn count_overflow(&mut self, reports: u64, now: Now) {
        self.totals.discarded_overflow += reports;
        self.totals.discarded_memory += reports;
        self.recent_overflow.add(now.boot_clock_ms, reports);
    }

    pub fn maintain(&mut self, now: Now) -> bool {
        self.open_journal_if_due(now);
        self.handle_clear_request(now);

        let wrote = self.spill_if_due(now, false);
        self.check_free_space(now);

        if let Some(journal) = self.journal.as_mut() && let Err(e) = journal.sync() {
            self.journal_failed(&e.to_string(), now);
        }

        self.collect_journal_counters(now);

        wrote
    }

    pub fn flush(&mut self, now: Now) {
        self.journal_retry_at_ms = 0;
        self.open_journal_if_due(now);
        self.spill_if_due(now, true);

        if let Some(journal) = self.journal.as_mut() && let Err(e) = journal.sync_now() {
            self.journal_failed(&e.to_string(), now);
        }
    }

    fn open_journal_if_due(&mut self, now: Now) {
        if self.journal.is_some() || now.boot_clock_ms < self.journal_retry_at_ms {
            return;
        }

        match Journal::open(self.journal_config.clone()) {
            Ok(journal) => {
                if self.last_journal_error.take().is_some() {
                    info!("Journal at [{}] is usable again.", self.journal_config.directory.display());
                }

                if self.delivered_past_journal && !journal.is_empty() {
                    warn!("Journal holds <{}> reports that could not be read while it was unusable. They are older \
                        than reports that were delivered meanwhile.", journal.pending_records());
                }

                if !journal.is_empty() {
                    info!("Journal at [{}] holds <{}> reports that were not delivered yet ({} of {}). They are \
                        delivered first, oldest first.", self.journal_config.directory.display(),
                        journal.pending_records(), progress::bytes(journal.size_bytes()),
                        progress::bytes(self.journal_config.max_size_bytes));
                }

                self.delivered_past_journal = false;
                self.journal_unusable_since_ms = None;
                self.journal_counters_seen = Counters::default();
                self.disk_head = None;
                self.journal = Some(journal);
            },
            Err(e) => self.journal_failed(&e.to_string(), now)
        }
    }

    fn journal_failed(&mut self, error: &str, now: Now) {
        if self.last_journal_error.as_deref() != Some(error)
            || now.boot_clock_ms.saturating_sub(self.last_journal_error_ms) >= JOURNAL_ERROR_REMINDER_MS {
            error!("Journal at [{}] is not usable. Undelivered reports are held in memory only. {}",
                self.journal_config.directory.display(), error);
            self.last_journal_error = Some(error.to_string());
            self.last_journal_error_ms = now.boot_clock_ms;
        }

        self.collect_journal_counters(now);
        self.journal = None;
        self.disk_head = None;
        self.totals.io_errors += 1;
        self.journal_unusable_since_ms.get_or_insert(now.boot_clock_ms);
        self.journal_retry_at_ms = now.boot_clock_ms + JOURNAL_RETRY_MS;
    }

    /// Appends tell whether there is room, and a tap that delivers appends nothing. Without this look, the space a
    /// journal lacks would only show with the next outage, and space that is back would not show before it.
    fn check_free_space(&mut self, now: Now) {
        if now.boot_clock_ms < self.last_space_check_ms + SPACE_CHECK_INTERVAL_MS {
            return;
        }
        self.last_space_check_ms = now.boot_clock_ms;

        let Some(journal) = self.journal.as_ref() else {
            return;
        };

        if let Ok(has_space) = journal.has_free_space() {
            // A journal that holds reports may still make room by giving up its oldest ones.
            if has_space || journal.is_empty() {
                self.disk_low = !has_space;
            }
        }
    }

    fn collect_journal_counters(&mut self, now: Now) {
        let Some(journal) = self.journal.as_ref() else {
            return;
        };

        let counters = journal.counters();
        let seen = self.journal_counters_seen;

        let overflow = counters.overflow_records - seen.overflow_records;
        self.totals.discarded_overflow += overflow;
        self.recent_overflow.add(now.boot_clock_ms, overflow);
        self.totals.discarded_low_space += counters.low_space_records - seen.low_space_records;
        self.totals.discarded_damaged += counters.damaged_records - seen.damaged_records;
        self.totals.damaged_bytes += counters.damaged_bytes - seen.damaged_bytes;
        self.totals.written_bytes += counters.written_bytes - seen.written_bytes;
        self.totals.io_errors += counters.failed_writes - seen.failed_writes;

        self.journal_counters_seen = counters;
        self.last_disk = (journal.size_bytes(), journal.pending_records());
    }

    fn handle_clear_request(&mut self, now: Now) {
        if now.boot_clock_ms < self.last_clear_check_ms + CLEAR_CHECK_INTERVAL_MS {
            return;
        }
        self.last_clear_check_ms = now.boot_clock_ms;

        let directory = self.journal_config.directory.clone();
        if !inspect::clear_requested(&directory) {
            return;
        }

        // A journal that is not open cannot be cleared. The request waits until it is.
        let Some(journal) = self.journal.as_mut() else {
            return;
        };

        let mut cleared = match journal.clear() {
            Ok(reports) => reports,
            Err(e) => {
                self.journal_failed(&e.to_string(), now);
                return;
            }
        };

        cleared += self.memory.len() as u64;
        self.memory.clear();
        self.memory_bytes = 0;
        self.disk_head = None;
        self.head_trouble = None;
        self.answered_ahead.clear();

        if let Err(e) = inspect::remove_clear_request(&directory) {
            error!("Could not remove journal clear request: {}", e);
        }

        self.totals.discarded_cleared += cleared;
        warn!("Journal cleared on request. Discarded <{}> reports that were not delivered yet.", cleared);
    }

    fn spill_if_due(&mut self, now: Now, force: bool) -> bool {
        if self.suspended || self.memory.is_empty() {
            return false;
        }

        let Some(journal) = self.journal.as_mut() else {
            return false;
        };

        let oldest_waits_ms = now.boot_clock_ms.saturating_sub(self.memory[0].boot_clock_ms);
        let due = force
            || !journal.is_empty()
            || oldest_waits_ms >= SPILL_AFTER_MS
            || self.memory_bytes >= MEMORY_SPILL_BYTES;

        if !due {
            return false;
        }

        let mut wrote = false;
        let mut failure = None;

        while let Some(report) = self.memory.pop_front() {
            let result = journal.append(NewRecord {
                id: report.id,
                generated_at_ms: report.generated_at_ms,
                boot_id: report.boot_id,
                boot_clock_ms: report.boot_clock_ms,
                compression: Compression::Gzip,
                tap_version: &report.tap_version,
                path: &report.path,
                payload: &report.gzip_body,
            });

            match result {
                Ok(_) => {
                    self.memory_bytes -= report.size();
                    self.disk_low = false;
                    wrote = true;
                },
                Err(AppendError::TooLarge) => {
                    warn!("Discarded a [{}] report of <{}> bytes that is too large for the journal.",
                        report.path, report.size());
                    self.memory_bytes -= report.size();
                    self.totals.discarded_overflow += 1;
                    self.totals.discarded_memory += 1;
                    self.recent_overflow.add(now.boot_clock_ms, 1);
                },
                Err(AppendError::NoSpace) => {
                    self.memory.push_front(report);
                    self.disk_low = true;
                    break;
                },
                Err(AppendError::Io(e)) => {
                    self.memory.push_front(report);
                    failure = Some(e.to_string());
                    break;
                }
            }
        }

        if let Some(error) = failure {
            self.journal_failed(&error, now);
        }

        self.enforce_memory_limit(now);

        wrote
    }

    fn enforce_memory_limit(&mut self, now: Now) {
        let mut dropped = 0;
        while self.memory_bytes > MEMORY_MAX_BYTES && self.memory.len() > 1 {
            if let Some(report) = self.memory.pop_front() {
                self.memory_bytes -= report.size();
                dropped += 1;
            }
        }

        self.count_overflow(dropped, now);
    }

    fn is_waiting_for_journal(&self, now: Now) -> bool {
        self.journal.is_none()
            && !self.delivered_past_journal
            && self.journal_unusable_since_ms
                .is_some_and(|since| now.boot_clock_ms.saturating_sub(since) < JOURNAL_HOLD_MS)
    }

    fn disk_head(&mut self, now: Now) -> Option<QueuedReport> {
        let journal = self.journal.as_mut()?;
        if journal.is_empty() {
            return None;
        }

        let record = match journal.peek() {
            Ok(Some(record)) => record,
            Ok(None) => return None,
            Err(e) => {
                let error = e.to_string();
                self.journal_failed(&error, now);
                return None;
            }
        };

        if self.disk_head.as_ref().map(|(seq, _)| *seq) != Some(record.seq) {
            self.disk_head = Some((record.seq, from_record(record.clone())));
        }

        self.disk_head.as_ref().map(|(_, report)| report.clone())
    }

    fn head(&mut self, now: Now) -> Option<QueuedReport> {
        self.disk_head(now).or_else(|| self.memory.front().cloned())
    }

    fn behind_head(&mut self, now: Now) -> Vec<QueuedReport> {
        let mut reports: Vec<QueuedReport> = Vec::new();

        if self.disk_head(now).is_some() {
            let Some(journal) = self.journal.as_mut() else {
                return reports;
            };

            match journal.peek_behind(PROBE_LOOKAHEAD) {
                Ok(records) => reports.extend(records.into_iter().map(from_record)),
                Err(e) => {
                    let error = e.to_string();
                    self.journal_failed(&error, now);
                    return Vec::new();
                }
            }

            let room = PROBE_LOOKAHEAD - reports.len();
            reports.extend(self.memory.iter().take(room).cloned());
        } else {
            reports.extend(self.memory.iter().skip(1).take(PROBE_LOOKAHEAD).cloned());
        }

        reports
    }

    /// The report a failing head is tested against: the first one behind it of a table that is not known to fail.
    /// Two tables that fail together follow each other in every cycle.
    fn probe_for(&mut self, head: &QueuedReport, now: Now) -> Option<QueuedReport> {
        let failed_probes = self.head_trouble.as_ref().map(|trouble| trouble.failed_probes.clone()).unwrap_or_default();

        let candidates: Vec<QueuedReport> = self.behind_head(now).into_iter().filter(|report|
            report.path != head.path
                && !self.failing_tables.contains_key(&report.path)
                && !failed_probes.contains(&report.id)
        ).collect();

        // One the leader has not seen yet, if there is one. The leader recognizes the others and takes them again.
        candidates.iter().find(|report| !self.answered_ahead.contains(&report.id))
            .or(candidates.first())
            .cloned()
    }

    pub fn next(&mut self, now: Now) -> Option<Outgoing> {
        if self.in_flight.is_some() || now.boot_clock_ms < self.next_attempt_ms || self.is_waiting_for_journal(now) {
            return None;
        }

        let mut head = self.head(now)?;

        while self.answered_ahead.contains(&head.id) {
            self.answered_ahead.retain(|id| *id != head.id);
            self.remove(head.id, now);
            head = self.head(now)?;
        }

        self.failing_tables.retain(|_, until| now.boot_clock_ms < *until);
        let table_is_failing = self.failing_tables.contains_key(&head.path);

        /*
         * A report that keeps failing holds up everything behind it. Whether it is the report or the leader is
         * found out with the report behind it: if the leader takes that one, the first gets one more attempt and is
         * given up if that fails too.
         */
        let probe_due = self.head_trouble.as_ref().is_some_and(|trouble| {
            let failing_for = now.boot_clock_ms.saturating_sub(trouble.first_ms);

            trouble.id == head.id && !trouble.probed && (
                table_is_failing
                    || (trouble.server_errors >= POISON_SERVER_ERRORS && failing_for >= POISON_AFTER_MS)
                    || (trouble.failures >= POISON_FAILURES && failing_for >= POISON_STUCK_MS)
            )
        });

        if probe_due {
            if let Some(probe) = self.probe_for(&head, now) {
                self.in_flight = Some(InFlight { id: probe.id, is_probe: true });
                return Some(self.outgoing(&probe, now));
            }

            // The leader failed on every report this one could be tested against. Start over.
            if self.head_trouble.as_ref().is_some_and(|trouble| !trouble.failed_probes.is_empty()) {
                self.head_trouble = None;
            }
        }

        self.in_flight = Some(InFlight { id: head.id, is_probe: false });
        Some(self.outgoing(&head, now))
    }

    fn outgoing(&self, report: &QueuedReport, now: Now) -> Outgoing {
        let age_ms = self.age(report, now);

        Outgoing {
            id: report.id,
            path: report.path.clone(),
            generated_at_ms: now.wall_ms - age_ms,
            age_ms,
            gzip_body: report.gzip_body.clone(),
        }
    }

    /// The wall clock of a tap can be wrong, and often is exactly while it cannot reach the leader or a time server.
    /// Within one boot, the time since the report was built is known for certain. For a report of an earlier boot
    /// there is only the wall clock of then and now.
    fn age(&self, report: &QueuedReport, now: Now) -> i64 {
        if report.boot_id == self.boot_id && report.boot_clock_ms <= now.boot_clock_ms {
            (now.boot_clock_ms - report.boot_clock_ms) as i64
        } else {
            now.wall_ms.saturating_sub(report.generated_at_ms).max(0)
        }
    }

    pub fn complete(&mut self, id: [u8; 16], outcome: Outcome, now: Now) {
        let Some(flight) = self.in_flight.take_if(|flight| flight.id == id) else {
            return;
        };

        match outcome {
            Outcome::Delivered => {
                self.leader_answered(now);

                if flight.is_probe {
                    if !self.answered_ahead.contains(&id) {
                        self.totals.delivered += 1;
                    }
                    self.head_was_overtaken(id);
                    return;
                }

                if let Some(report) = self.remove(id, now) {
                    self.failing_tables.remove(&report.path);
                    self.totals.delivered += 1;
                    if self.age(&report, now) > LATE_AFTER_MS {
                        self.totals.delivered_late += 1;
                    }
                }
            },
            Outcome::Rejected { status } => {
                self.leader_answered(now);

                if flight.is_probe {
                    // The leader judged another report on its content, so it is not failing in general.
                    self.head_was_overtaken(id);
                    self.count_rejected(now);
                } else if let Some(report) = self.remove(id, now) {
                    self.count_rejected(now);
                    self.log_refusal(&report, status, now);
                }
            },
            Outcome::Gone => self.suspend("The leader knows this tap as deleted.", now),
            Outcome::Unauthorized => {
                // Only time in which the leader kept answering this counts. A leader that was away says nothing.
                if let Some(last) = self.unauthorized_last_ms {
                    self.unauthorized_for_ms += now.boot_clock_ms.saturating_sub(last).min(2 * UNAUTHORIZED_RETRY_MS);
                }
                self.unauthorized_last_ms = Some(now.boot_clock_ms);
                self.unauthorized_since_ms.get_or_insert(now.boot_clock_ms);

                if !self.suspended && self.unauthorized_for_ms >= UNAUTHORIZED_GRACE_MS {
                    self.suspend("The leader has not accepted the secret of this tap for a day.", now);
                }

                self.failures += 1;
                self.totals.failed_attempts += 1;
                self.next_attempt_ms = now.boot_clock_ms + UNAUTHORIZED_RETRY_MS + self.random_below(UNAUTHORIZED_RETRY_MS / 4);
            },
            Outcome::ServerError | Outcome::Unavailable { .. } => {
                let asked_to_wait = matches!(outcome, Outcome::Unavailable { retry_after_ms: Some(_) });

                // Where the next step is a test or the next report, and the leader is known to work, waiting first
                // would only let reports of a table that fails pile up in front of the others.
                let mut goes_on_at_once = false;

                if flight.is_probe {
                    // The leader fails for reports of other tables too. After a few of them, start over before
                    // blaming this one.
                    if let Some(trouble) = self.head_trouble.as_mut() && !asked_to_wait {
                        trouble.failed_probes.push(id);
                        if trouble.failed_probes.len() >= PROBES_BEFORE_STARTING_OVER {
                            self.head_trouble = None;
                        }
                    }
                } else if self.head_trouble.as_ref().is_some_and(|trouble| trouble.id == id && trouble.probed) {
                    /*
                     * The verdict on a report whose successor the leader took. A leader that asks to wait says
                     * nothing about the report, and does so a lot while taps catch up. One that fails on it again
                     * does. No answer at all can be the link, and has to repeat.
                     */
                    if outcome == Outcome::ServerError {
                        self.discard_poisoned_head(now);
                        goes_on_at_once = true;
                    } else if !asked_to_wait && let Some(trouble) = self.head_trouble.as_mut() {
                        trouble.unanswered_rounds += 1;
                        trouble.failures += 1;
                        trouble.probed = false;

                        if trouble.unanswered_rounds >= UNANSWERED_ROUNDS_BEFORE_GIVING_UP {
                            self.discard_poisoned_head(now);
                        }
                    }
                } else {
                    let is_server_error = outcome == Outcome::ServerError;
                    let table = self.head(now).filter(|head| head.id == id).map(|head| head.path);
                    goes_on_at_once = is_server_error && table.is_some_and(|table| self.failing_tables.contains_key(&table));

                    match self.head_trouble.as_mut().filter(|trouble| trouble.id == id) {
                        Some(trouble) => {
                            trouble.failures += 1;
                            trouble.server_errors += is_server_error as u32;
                        },
                        None => self.head_trouble = Some(HeadTrouble {
                            id,
                            failures: 1,
                            server_errors: is_server_error as u32,
                            first_ms: now.boot_clock_ms,
                            probed: false,
                            failed_probes: Vec::new(),
                            unanswered_rounds: 0,
                        })
                    }
                }

                match outcome {
                    Outcome::Unavailable { retry_after_ms } => self.back_off(retry_after_ms, now),
                    _ if goes_on_at_once => self.totals.failed_attempts += 1,
                    _ => self.back_off(None, now)
                }
            }
        }
    }

    fn head_was_overtaken(&mut self, by: [u8; 16]) {
        if !self.answered_ahead.contains(&by) {
            self.answered_ahead.push_back(by);
        }
        if self.answered_ahead.len() > PROBE_LOOKAHEAD {
            self.answered_ahead.pop_front();
        }

        if let Some(trouble) = self.head_trouble.as_mut() {
            trouble.probed = true;
            trouble.failed_probes.clear();
        }
    }

    /// For a worker that starts again after it failed while a report was on its way. Nothing is known about that
    /// report, so it counts as not delivered.
    pub fn abandon_in_flight(&mut self, now: Now) {
        if self.in_flight.take().is_some() {
            self.back_off(None, now);
        }
    }

    // One line for the first refusal and then one a minute: a tap of another version than the leader gets every
    // report refused.
    fn log_refusal(&mut self, report: &QueuedReport, status: u16, now: Now) {
        let due = self.refusal_log.last_ms
            .is_none_or(|last| now.boot_clock_ms.saturating_sub(last) >= REFUSAL_LOG_INTERVAL_MS);

        if !due {
            self.refusal_log.unreported += 1;
            return;
        }

        warn!("Leader refused the [{}] report [{}] of {} for good (HTTP {}) and it was discarded{}. Reports are \
            refused if tap and leader are of different versions, if a report is older than the leader accepts, or \
            if the leader cannot store what it holds. The log of the leader names the report and the reason.",
            report.path, progress::report_id(&report.id), progress::time(now.wall_ms - self.age(report, now)), status,
            match self.refusal_log.unreported {
                0 => String::new(),
                more => format!(", like <{}> more reports since the last such line", more)
            });

        self.refusal_log = RefusalLog { last_ms: Some(now.boot_clock_ms), unreported: 0 };
    }

    fn leader_answered(&mut self, now: Now) {
        self.failures = 0;
        self.deferred_since_ms = None;
        self.next_attempt_ms = 0;
        self.unauthorized_since_ms = None;
        self.unauthorized_last_ms = None;
        self.unauthorized_for_ms = 0;

        if self.suspended {
            info!("Leader accepts reports of this tap again. Journal is in use again.");
            self.suspended = false;
            self.journal_retry_at_ms = now.boot_clock_ms;
        }
    }

    fn discard_poisoned_head(&mut self, now: Now) {
        let Some(trouble) = self.head_trouble.take() else {
            return;
        };

        if let Some(report) = self.remove(trouble.id, now) {
            error!("Leader failed <{}> times over {} on the [{}] report [{}] of {} while it takes the report behind \
                it. Discarded it. For the next {}, reports of this table are tested this way after their first failure.",
                trouble.failures + 1, progress::duration(now.boot_clock_ms.saturating_sub(trouble.first_ms) as i64),
                report.path, progress::report_id(&report.id), progress::time(now.wall_ms - self.age(&report, now)),
                progress::duration(FAILING_TABLE_MS as i64));
            self.failing_tables.insert(report.path.clone(), now.boot_clock_ms + FAILING_TABLE_MS);
            self.count_rejected(now);
        }
    }

    fn count_rejected(&mut self, now: Now) {
        self.totals.discarded_rejected += 1;
        self.recent_rejected.add(now.boot_clock_ms, 1);
    }

    fn remove(&mut self, id: [u8; 16], now: Now) -> Option<QueuedReport> {
        if self.head_trouble.as_ref().is_some_and(|trouble| trouble.id == id) {
            self.head_trouble = None;
        }

        if let Some(report) = self.disk_head(now).filter(|report| report.id == id) {
            let seq = self.disk_head.take().map(|(seq, _)| seq)?;
            if let Some(journal) = self.journal.as_mut() && let Err(e) = journal.acknowledge(seq) {
                self.journal_failed(&e.to_string(), now);
            }
            return Some(report);
        }

        if self.memory.front().is_some_and(|report| report.id == id) {
            let report = self.memory.pop_front()?;
            self.memory_bytes -= report.size();

            if self.journal.is_none() {
                self.delivered_past_journal = true;
            }

            return Some(report);
        }

        None
    }

    fn suspend(&mut self, reason: &str, now: Now) {
        let mut discarded = self.memory.len() as u64;
        self.memory.clear();
        self.memory_bytes = 0;

        if let Some(journal) = self.journal.as_mut() {
            match journal.clear() {
                Ok(reports) => discarded += reports,
                Err(e) => self.journal_failed(&e.to_string(), now)
            }
        }
        self.disk_head = None;
        self.head_trouble = None;
        self.answered_ahead.clear();

        if !self.suspended {
            error!("{} Discarded <{}> undelivered reports. Reports are not journaled until the leader accepts \
                this tap again.", reason, discarded);
        }

        self.totals.discarded_unauthorized += discarded;
        self.suspended = true;
        self.unauthorized_since_ms.get_or_insert(now.boot_clock_ms);
        self.next_attempt_ms = now.boot_clock_ms + UNAUTHORIZED_RETRY_MS;
    }

    fn back_off(&mut self, retry_after_ms: Option<u64>, now: Now) {
        let delay = match retry_after_ms {
            // The leader is there and has no room right now, as when many taps deliver a backlog at once.
            Some(asked) => {
                self.totals.deferred += 1;
                self.deferred_since_ms.get_or_insert(now.boot_clock_ms);

                let asked = asked.clamp(1_000, RETRY_AFTER_MAX_MS);
                asked + self.random_below(asked / 4)
            },
            None => {
                self.failures += 1;
                self.totals.failed_attempts += 1;

                let ceiling = (1_000u64 << (self.failures - 1).min(6)).min(BACKOFF_MAX_MS);
                ceiling / 2 + self.random_below(ceiling / 2)
            }
        };

        self.next_attempt_ms = now.boot_clock_ms + delay;
    }

    // Taps that lost the leader at the same moment must not come back at the same moment.
    fn random_below(&mut self, limit: u64) -> u64 {
        self.jitter ^= self.jitter << 13;
        self.jitter ^= self.jitter >> 7;
        self.jitter ^= self.jitter << 17;

        if limit == 0 { 0 } else { self.jitter % limit }
    }

    pub fn snapshot(&mut self, now: Now) -> Snapshot {
        self.collect_journal_counters(now);

        let oldest_age_ms = self.head(now).map(|head| self.age(&head, now)).unwrap_or(0);

        // A journal that cannot be opened still holds what it held.
        let (disk_bytes, disk_pending) = self.journal.as_ref()
            .map(|journal| (journal.size_bytes(), journal.pending_records()))
            .unwrap_or(self.last_disk);

        let only_deferred = self.deferred_since_ms
            .is_some_and(|since| now.boot_clock_ms.saturating_sub(since) >= DEFERRED_IS_FAILING_MS);

        let state = if self.suspended {
            State::Suspended
        } else if self.failures > 0 || only_deferred {
            State::Buffering
        } else if disk_pending > 0 {
            State::CatchingUp
        } else {
            State::Live
        };

        Snapshot {
            state,
            disk_usable: self.journal.is_some() && !self.disk_low,
            disk_low: self.disk_low,
            disk_bytes,
            disk_max_bytes: self.journal_config.max_size_bytes,
            memory_bytes: self.memory_bytes,
            pending_reports: disk_pending + self.memory.len() as u64,
            disk_reports: disk_pending,
            oldest_age_ms,
            unauthorized: self.unauthorized_since_ms.is_some(),
            unauthorized_for_ms: self.unauthorized_for_ms,
            waiting_for_journal: self.is_waiting_for_journal(now),
            overflow_last_hour: self.recent_overflow.total(now.boot_clock_ms),
            rejected_last_hour: self.recent_rejected.total(now.boot_clock_ms),
            totals: self.totals,
        }
    }
}

fn from_record(record: nzyme_tap_journal::Record) -> QueuedReport {
    QueuedReport {
        id: record.id,
        path: record.path,
        generated_at_ms: record.generated_at_ms,
        boot_id: record.boot_id,
        boot_clock_ms: record.boot_clock_ms,
        tap_version: record.tap_version,
        gzip_body: Arc::new(record.payload),
    }
}
