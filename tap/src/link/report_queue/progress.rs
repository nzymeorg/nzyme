use log::Level;

use crate::link::report_queue::core::{Snapshot, State, Totals, UNAUTHORIZED_GRACE_MS};

const FAILING_LINE_EVERY_MS: u64 = 60_000;
const FAILING_LINE_LATER_EVERY_MS: u64 = 300_000;
const FAILING_LATER_AFTER_MS: u64 = 300_000;
const CATCHING_UP_LINE_EVERY_MS: u64 = 30_000;
const SUSPENDED_LINE_EVERY_MS: u64 = 600_000;
const DISCARD_LINE_EVERY_MS: u64 = 60_000;

/// Reports that wait this long are a backlog. Less is what one report cycle leaves behind.
const BACKLOG_AGE_MS: i64 = 30_000;
/// A backlog is gone when nothing waits this long any more. Lower than where it starts, so that a tap at the edge
/// does not report both in turns.
const CAUGHT_UP_AGE_MS: i64 = 15_000;
const CATCHING_UP_LATER_AFTER_MS: u64 = 300_000;
const CATCHING_UP_LINE_LATER_EVERY_MS: u64 = 300_000;

#[derive(Debug, PartialEq, Eq)]
pub struct Line {
    pub level: Level,
    pub text: String,
}

enum Phase {
    Delivering,
    Failing { since_ms: u64, last_line_ms: u64, before: Totals },
    CatchingUp {
        since_ms: u64,
        delivered_at_start: u64,
        last_line_ms: u64,
        last_lag_ms: i64,
        last_pending: u64,
        last_totals: Totals,
        stalled_since_ms: Option<u64>,
    },
    Suspended { last_line_ms: u64 },
}

pub struct ProgressLog {
    directory: String,
    phase: Phase,
    previous: Option<Totals>,
    on_disk: bool,
    told_waiting_for_journal: bool,
    told_disk_low: bool,
    overflow_not_told: u64,
    low_space_not_told: u64,
    memory_not_told: u64,
    overflow_told_at_ms: Option<u64>,
}

impl ProgressLog {
    pub fn new(directory: String) -> Self {
        Self {
            directory,
            phase: Phase::Delivering,
            previous: None,
            on_disk: false,
            told_waiting_for_journal: false,
            told_disk_low: false,
            overflow_not_told: 0,
            low_space_not_told: 0,
            memory_not_told: 0,
            overflow_told_at_ms: None,
        }
    }

    pub fn observe(&mut self, snapshot: &Snapshot, last_failure: Option<&str>, now_ms: u64) -> Vec<Line> {
        let mut lines = Vec::new();

        // What is in the journal when the tap starts was written before it started.
        if self.previous.is_none() {
            self.on_disk = snapshot.disk_reports > 0;
        }

        let previous = self.previous.replace(snapshot.totals).unwrap_or(snapshot.totals);

        self.tell_journal_use(snapshot, &mut lines);
        self.tell_discards(snapshot, &previous, now_ms, &mut lines);
        self.tell_delivery(snapshot, &previous, last_failure, now_ms, &mut lines);

        lines
    }

    fn tell_journal_use(&mut self, snapshot: &Snapshot, lines: &mut Vec<Line>) {
        if snapshot.waiting_for_journal && !self.told_waiting_for_journal {
            lines.push(warn(format!(
                "Journal at [{}] cannot be opened. It may hold older reports, so nothing is delivered for up to two \
                 minutes while opening it is retried. After that, reports are delivered without it.",
                self.directory
            )));
        }
        self.told_waiting_for_journal = snapshot.waiting_for_journal;

        if snapshot.disk_low && !self.told_disk_low {
            lines.push(warn(format!(
                "The file system of the journal at [{}] has less than {} free, which the journal leaves to the rest \
                 of the system. Reports that cannot be delivered are held in memory only until there is more.",
                self.directory, bytes(nzyme_tap_journal::journal::DEFAULT_MIN_FREE_SPACE)
            )));
        } else if !snapshot.disk_low && self.told_disk_low {
            lines.push(info(format!(
                "The file system of the journal at [{}] has enough free space again.", self.directory
            )));
        }
        self.told_disk_low = snapshot.disk_low;

        if snapshot.disk_reports > 0 && !self.on_disk {
            lines.push(info(format!(
                "Reports that could not be delivered are now written to the journal at [{}]. {}",
                self.directory, waiting(snapshot)
            )));
        }
        self.on_disk = snapshot.disk_reports > 0;
    }

    fn tell_discards(&mut self, snapshot: &Snapshot, previous: &Totals, now_ms: u64, lines: &mut Vec<Line>) {
        let totals = &snapshot.totals;

        let damaged = totals.discarded_damaged - previous.discarded_damaged;
        let damaged_bytes = totals.damaged_bytes - previous.damaged_bytes;
        if damaged > 0 || damaged_bytes > 0 {
            lines.push(warn(format!(
                "Journal at [{}] has damaged parts: skipped <{}> reports and <{}> that could not be read. Intact \
                 reports are not affected. <{}> reports were lost this way since the tap started.",
                self.directory, damaged, bytes(damaged_bytes), totals.discarded_damaged
            )));
        }

        let discarded_now = totals.discarded_overflow - previous.discarded_overflow;
        self.overflow_not_told += discarded_now;
        self.low_space_not_told += totals.discarded_low_space - previous.discarded_low_space;
        self.memory_not_told += totals.discarded_memory - previous.discarded_memory;

        let due = self.overflow_told_at_ms.is_none_or(|at| now_ms.saturating_sub(at) >= DISCARD_LINE_EVERY_MS);
        if self.overflow_not_told > 0 && due {
            let (room, advice) = if self.memory_not_told > 0 && snapshot.disk_low {
                (format!("Memory for undelivered reports is full ({}) and the file system of the journal has too \
                    little free space", bytes(snapshot.memory_bytes)),
                 "Free space on that file system to keep more.")
            } else if self.memory_not_told > 0 && !snapshot.disk_usable {
                (format!("Memory for undelivered reports is full ({}) and the journal is not usable", bytes(snapshot.memory_bytes)),
                 "See the error about the journal above.")
            } else if self.memory_not_told > 0 {
                ("Reports were built faster than they could be delivered or written to the journal".to_string(),
                 "The leader or the disk of the journal is too slow for what this tap records.")
            } else if self.low_space_not_told > 0 {
                (format!("The file system of the journal has less than {} free, which the journal leaves to the rest \
                    of the system", bytes(nzyme_tap_journal::journal::DEFAULT_MIN_FREE_SPACE)),
                 "Free space on that file system to keep more.")
            } else {
                (format!("Journal has reached its size of {}", bytes(snapshot.disk_max_bytes)),
                 "Raise `max_size_bytes` of the journal to keep more.")
            };

            // Told later than it happened, the age of what waits now says nothing about what was lost.
            let lost = if discarded_now > 0 && snapshot.pending_reports > 0 {
                format!(" What the tap recorded more than {} ago is lost.", duration(snapshot.oldest_age_ms))
            } else {
                String::new()
            };

            lines.push(warn(format!(
                "{}: discarded the <{}> oldest undelivered reports to make room, <{}> since the tap started.{} {}",
                room, self.overflow_not_told, totals.discarded_overflow, lost, advice
            )));

            self.overflow_not_told = 0;
            self.low_space_not_told = 0;
            self.memory_not_told = 0;
            self.overflow_told_at_ms = Some(now_ms);
        }
    }

    fn tell_delivery(&mut self, snapshot: &Snapshot, previous: &Totals, last_failure: Option<&str>, now_ms: u64, lines: &mut Vec<Line>) {
        let reason = last_failure.unwrap_or("no attempt was answered");
        let behind = snapshot.pending_reports > 0 && snapshot.oldest_age_ms >= BACKLOG_AGE_MS;
        let caught_up = snapshot.pending_reports == 0 || snapshot.oldest_age_ms < CAUGHT_UP_AGE_MS;

        if snapshot.state == State::Suspended {
            match self.phase {
                Phase::Suspended { last_line_ms } if now_ms.saturating_sub(last_line_ms) < SUSPENDED_LINE_EVERY_MS => {},
                Phase::Suspended { .. } => {
                    lines.push(warn(format!(
                        "Leader still does not accept this tap ({}). Reports are discarded, <{}> so far. Check \
                         `leader_secret` and that the tap exists in the web interface.",
                        reason, snapshot.totals.discarded_unauthorized
                    )));
                    self.phase = Phase::Suspended { last_line_ms: now_ms };
                },
                // The moment itself is logged where it is decided, with what was discarded.
                _ => self.phase = Phase::Suspended { last_line_ms: now_ms },
            }
            return;
        }

        if snapshot.state == State::Buffering {
            match self.phase {
                Phase::Failing { since_ms, last_line_ms, before } => {
                    let lasting = now_ms.saturating_sub(since_ms);
                    let every = if last_line_ms.saturating_sub(since_ms) >= FAILING_LATER_AFTER_MS {
                        FAILING_LINE_LATER_EVERY_MS
                    } else {
                        FAILING_LINE_EVERY_MS
                    };

                    if now_ms.saturating_sub(last_line_ms) >= every {
                        lines.push(warn(format!(
                            "Table reports have not been delivered for {}: {}. {} Journal: {}. In that time, \
                             <{}> attempts failed and <{}> were answered with a request to wait.{}",
                            duration(lasting as i64), reason, waiting(snapshot), journal(snapshot),
                            snapshot.totals.failed_attempts - before.failed_attempts,
                            snapshot.totals.deferred - before.deferred, unauthorized_note(snapshot)
                        )));
                        self.phase = Phase::Failing { since_ms, last_line_ms: now_ms, before };
                    }
                },
                _ => {
                    lines.push(warn(format!(
                        "Table reports are not being delivered: {}. They are kept and delivered later, oldest \
                         first. {}{}",
                        reason, waiting(snapshot), unauthorized_note(snapshot)
                    )));
                    self.phase = Phase::Failing { since_ms: now_ms, last_line_ms: now_ms, before: *previous };
                }
            }
            return;
        }

        match self.phase {
            Phase::Failing { since_ms, before, .. } => {
                let outage = duration(now_ms.saturating_sub(since_ms) as i64);
                let delivered_late = snapshot.totals.delivered_late - before.delivered_late;

                if behind {
                    lines.push(info(format!(
                        "Leader takes table reports again after {}. Catching up: {}", outage, waiting(snapshot)
                    )));
                    self.start_catching_up(snapshot, now_ms);
                } else if delivered_late > 0 {
                    // A short backlog is gone before this looks again.
                    lines.push(info(format!(
                        "Leader takes table reports again after {}. The <{}> reports that waited are delivered. \
                         Nothing is behind.", outage, delivered_late
                    )));
                    self.phase = Phase::Delivering;
                } else {
                    lines.push(info(format!("Leader takes table reports again after {}. Nothing is behind.", outage)));
                    self.phase = Phase::Delivering;
                }
            },
            Phase::Suspended { .. } => self.phase = Phase::Delivering,
            Phase::Delivering => {
                // Not before the first report went out: a tap that starts with a backlog may not reach the leader.
                if behind && snapshot.totals.delivered > 0 {
                    lines.push(info(format!("Delivering reports that waited. {}", waiting(snapshot))));
                    self.start_catching_up(snapshot, now_ms);
                }
            },
            Phase::CatchingUp { since_ms, delivered_at_start, last_line_ms, last_lag_ms, last_pending, last_totals, stalled_since_ms } => {
                let every = if last_line_ms.saturating_sub(since_ms) >= CATCHING_UP_LATER_AFTER_MS {
                    CATCHING_UP_LINE_LATER_EVERY_MS
                } else {
                    CATCHING_UP_LINE_EVERY_MS
                };

                if caught_up {
                    lines.push(info(format!(
                        "Caught up after {}. Delivered <{}> reports in that time. Journal: {}.",
                        duration(now_ms.saturating_sub(since_ms) as i64),
                        snapshot.totals.delivered - delivered_at_start,
                        journal(snapshot)
                    )));
                    self.phase = Phase::Delivering;
                } else if now_ms.saturating_sub(last_line_ms) >= every {
                    let (line, stalled) = catching_up_line(snapshot, now_ms - last_line_ms, last_lag_ms, last_pending, &last_totals);
                    lines.push(line);

                    self.phase = Phase::CatchingUp {
                        since_ms,
                        delivered_at_start,
                        last_line_ms: now_ms,
                        last_lag_ms: snapshot.oldest_age_ms,
                        last_pending: snapshot.pending_reports,
                        last_totals: snapshot.totals,
                        stalled_since_ms: if stalled { stalled_since_ms.or(Some(now_ms)) } else { None },
                    };
                }
            }
        }
    }

    fn start_catching_up(&mut self, snapshot: &Snapshot, now_ms: u64) {
        self.phase = Phase::CatchingUp {
            since_ms: now_ms,
            delivered_at_start: snapshot.totals.delivered,
            last_line_ms: now_ms,
            last_lag_ms: snapshot.oldest_age_ms,
            last_pending: snapshot.pending_reports,
            last_totals: snapshot.totals,
            stalled_since_ms: None,
        };
    }
}

// The line and whether it says that the backlog does not shrink.
fn catching_up_line(snapshot: &Snapshot, elapsed_ms: u64, lag_before_ms: i64, pending_before: u64, before: &Totals) -> (Line, bool) {
    let delivered = snapshot.totals.delivered - before.delivered;
    let deferred = snapshot.totals.deferred - before.deferred;
    let per_second = delivered as f64 / (elapsed_ms as f64 / 1000.0);
    let gained_ms = lag_before_ms - snapshot.oldest_age_ms;

    let asked_to_wait = if deferred > 0 {
        format!(" The leader asked to wait <{}> times, as it does while many taps catch up.", deferred)
    } else {
        String::new()
    };

    let delivered_part = format!(
        "delivered <{}> reports in the last {} ({:.1} per second)", delivered, duration(elapsed_ms as i64), per_second
    );

    // The age of the oldest report moves in steps of a report cycle. Fewer waiting reports are progress too.
    if gained_ms <= 0 && snapshot.pending_reports < pending_before {
        return (info(format!(
            "Catching up: {}. {} That is <{}> fewer than then. Journal: {}.{}",
            delivered_part, waiting(snapshot), pending_before - snapshot.pending_reports, journal(snapshot), asked_to_wait
        )), false);
    }

    if gained_ms <= 0 {
        return (warn(format!(
            "Not catching up: {}, but the oldest waiting report is now {} old (it was {} old then) and no fewer \
             reports are waiting. {} Journal: {}.{}",
            delivered_part, duration(snapshot.oldest_age_ms), duration(lag_before_ms), waiting(snapshot),
            journal(snapshot), asked_to_wait
        )), true);
    }

    // The backlog shrinks by `gained_ms` of recorded time per `elapsed_ms`.
    let remaining_ms = snapshot.oldest_age_ms as f64 * elapsed_ms as f64 / gained_ms as f64;

    (info(format!(
        "Catching up: {}. {} The backlog shrank by {} of recorded time; caught up in about {} at this pace. \
         Journal: {}.{}",
        delivered_part, waiting(snapshot), duration(gained_ms), duration(remaining_ms as i64), journal(snapshot),
        asked_to_wait
    )), false)
}

fn waiting(snapshot: &Snapshot) -> String {
    if snapshot.pending_reports == 0 {
        return "No reports are waiting.".to_string();
    }

    format!(
        "<{}> reports are waiting, the oldest for {} (<{}> in the journal, <{}> in memory).",
        snapshot.pending_reports,
        duration(snapshot.oldest_age_ms),
        snapshot.disk_reports,
        snapshot.pending_reports - snapshot.disk_reports
    )
}

fn journal(snapshot: &Snapshot) -> String {
    if snapshot.disk_low {
        return "too little free space on its file system, reports are held in memory only".to_string();
    }

    if !snapshot.disk_usable {
        return "not usable, reports are held in memory only".to_string();
    }

    let percent = if snapshot.disk_max_bytes > 0 { snapshot.disk_bytes * 100 / snapshot.disk_max_bytes } else { 0 };
    format!("{} of {} ({}%)", bytes(snapshot.disk_bytes), bytes(snapshot.disk_max_bytes), percent)
}

fn unauthorized_note(snapshot: &Snapshot) -> String {
    if !snapshot.unauthorized {
        return String::new();
    }

    format!(
        " Check `leader_secret` and that the tap exists in the web interface. Reports are kept until the leader has \
         refused the secret for {} in total, which it has for {} so far, and are discarded then.",
        duration(UNAUTHORIZED_GRACE_MS as i64), duration(snapshot.unauthorized_for_ms as i64)
    )
}

pub fn report_id(id: &[u8; 16]) -> String {
    uuid::Uuid::from_bytes(*id).to_string()
}

pub fn time(wall_ms: i64) -> String {
    chrono::DateTime::from_timestamp_millis(wall_ms)
        .map(|time| time.format("%Y-%m-%dT%H:%M:%SZ").to_string())
        .unwrap_or_else(|| "an unknown time".to_string())
}

fn info(text: String) -> Line {
    Line { level: Level::Info, text }
}

fn warn(text: String) -> Line {
    Line { level: Level::Warn, text }
}

pub fn duration(ms: i64) -> String {
    let seconds = (ms / 1000).max(0);

    if seconds < 60 {
        format!("{}s", seconds)
    } else if seconds < 3600 {
        format!("{}m {}s", seconds / 60, seconds % 60)
    } else if seconds < 86_400 {
        format!("{}h {}m", seconds / 3600, seconds % 3600 / 60)
    } else {
        format!("{}d {}h", seconds / 86_400, seconds % 86_400 / 3600)
    }
}

pub fn bytes(bytes: u64) -> String {
    const UNITS: [&str; 4] = ["KiB", "MiB", "GiB", "TiB"];

    if bytes < 1024 {
        return format!("{} B", bytes);
    }

    let mut value = bytes as f64 / 1024.0;
    let mut unit = 0;
    while value >= 1024.0 && unit < UNITS.len() - 1 {
        value /= 1024.0;
        unit += 1;
    }

    format!("{:.1} {}", value, UNITS[unit])
}

#[cfg(test)]
mod tests {
    use super::*;

    const GIB: u64 = 1024 * 1024 * 1024;

    fn snapshot(state: State, pending: u64, on_disk: u64, oldest_age_s: i64) -> Snapshot {
        Snapshot {
            state,
            disk_usable: true,
            disk_low: false,
            disk_bytes: on_disk * 4096,
            disk_max_bytes: GIB,
            memory_bytes: (pending - on_disk) * 4096,
            pending_reports: pending,
            disk_reports: on_disk,
            oldest_age_ms: oldest_age_s * 1000,
            unauthorized: false,
            unauthorized_for_ms: 0,
            waiting_for_journal: false,
            overflow_last_hour: 0,
            rejected_last_hour: 0,
            totals: Totals::default(),
        }
    }

    fn texts(lines: &[Line]) -> Vec<&str> {
        lines.iter().map(|line| line.text.as_str()).collect()
    }

    #[test]
    fn a_tap_that_delivers_says_nothing() {
        let mut log = ProgressLog::new("/var/lib/nzyme-tap/journal".to_string());

        for second in 0..600u64 {
            // Between cycles a handful of reports wait for a moment.
            let mut state = snapshot(State::Live, second % 11, 0, (second % 3) as i64);
            state.totals.delivered = second * 2;
            assert!(log.observe(&state, None, second * 1000).is_empty(), "second {}", second);
        }
    }

    #[test]
    fn an_outage_is_told_from_its_first_second_to_the_last_late_report() {
        let mut log = ProgressLog::new("/var/lib/nzyme-tap/journal".to_string());
        let reason = "the leader could not be reached (connection failed: Connection refused)";
        let mut all: Vec<(u64, Level, String)> = Vec::new();
        let mut tell = |log: &mut ProgressLog, state: &Snapshot, failure: Option<&str>, second: u64| {
            for line in log.observe(state, failure, second * 1000) {
                all.push((second, line.level, line.text));
            }
        };

        tell(&mut log, &snapshot(State::Live, 0, 0, 0), None, 0);

        // The leader is gone for an hour. Two reports a second pile up; after 30 seconds they go to the journal.
        for second in 1..=3600u64 {
            let pending = second * 2;
            let on_disk = if second >= 30 { pending } else { 0 };
            let mut state = snapshot(State::Buffering, pending, on_disk, second as i64);
            state.totals.failed_attempts = second / 30;
            tell(&mut log, &state, Some(reason), second);
        }

        // It is back. The tap delivers 20 reports a second while 2 a second are added.
        let mut pending: u64 = 7200;
        let mut delivered: u64 = 0;
        let mut second = 3600u64;
        while pending > 0 {
            second += 1;
            delivered += 20.min(pending + 2);
            pending = (pending + 2).saturating_sub(20);
            let mut state = snapshot(State::CatchingUp, pending, pending, (pending / 2) as i64);
            state.totals.delivered = delivered;
            state.totals.delivered_late = delivered;
            state.totals.failed_attempts = 120;
            tell(&mut log, &state, Some(reason), second);
        }
        tell(&mut log, &snapshot(State::Live, 0, 0, 0), Some(reason), second + 1);

        for (second, level, text) in &all {
            println!("{:>5}s {:5} {}", second, level, text);
        }

        let at = |second: u64| all.iter().filter(|(s, _, _)| *s == second).map(|(_, _, t)| t.as_str()).collect::<Vec<_>>();

        assert!(at(1)[0].starts_with("Table reports are not being delivered: the leader could not be reached"));
        assert!(at(1)[0].contains("<2> reports are waiting"));
        assert!(at(30)[0].contains("now written to the journal at [/var/lib/nzyme-tap/journal]"));
        assert!(at(61)[0].starts_with("Table reports have not been delivered for 1m 0s"));
        assert!(at(61)[0].contains("<122> reports are waiting, the oldest for 1m 1s (<122> in the journal, <0> in memory)"));

        // A line a minute at first, then one every five minutes.
        let failing: Vec<u64> = all.iter().filter(|(_, _, t)| t.starts_with("Table reports have not been delivered for")).map(|(s, _, _)| *s).collect();
        assert_eq!(&failing[..6], &[61, 121, 181, 241, 301, 601]);
        assert_eq!(failing.len(), 5 + 10);

        assert!(at(3601)[0].starts_with("Leader takes table reports again after 1h 0m. Catching up: <7182> reports are waiting"));

        let progress: Vec<&String> = all.iter().filter(|(_, _, t)| t.starts_with("Catching up: delivered")).map(|(_, _, t)| t).collect();
        assert!(progress.len() >= 10, "a line every 30 seconds while catching up");
        assert!(progress[0].contains("delivered <600> reports in the last 30s (20.0 per second)"), "{}", progress[0]);
        assert!(progress[0].contains("The backlog shrank by 4m 30s of recorded time; caught up in about 6m 9s"), "{}", progress[0]);

        let caught_up = all.iter().find(|(_, _, t)| t.starts_with("Caught up after")).unwrap();
        assert!(caught_up.2.contains("Delivered <"), "{}", caught_up.2);
        assert_eq!(caught_up.1, Level::Info);

        assert!(all.iter().filter(|(_, level, _)| *level == Level::Warn).all(|(s, _, _)| *s <= 3600), "no warnings once it delivers");
    }

    #[test]
    fn a_short_interruption_is_two_lines() {
        let mut log = ProgressLog::new("/j".to_string());
        log.observe(&snapshot(State::Live, 0, 0, 0), None, 0);

        let first = log.observe(&snapshot(State::Buffering, 3, 0, 2), Some("the leader asked to wait (HTTP 503)"), 1_000);
        assert_eq!(first.len(), 1);
        assert_eq!(first[0].level, Level::Warn);

        for second in 2..12u64 {
            assert!(log.observe(&snapshot(State::Buffering, second, 0, second as i64), Some("x"), second * 1000).is_empty());
        }

        let back = log.observe(&snapshot(State::Live, 1, 0, 1), Some("x"), 12_000);
        assert_eq!(texts(&back), vec!["Leader takes table reports again after 11s. Nothing is behind."]);
    }

    #[test]
    fn a_backlog_that_is_gone_within_a_second_is_still_mentioned() {
        let mut log = ProgressLog::new("/j".to_string());
        log.observe(&snapshot(State::Live, 0, 0, 0), None, 0);
        log.observe(&snapshot(State::Buffering, 100, 100, 150), Some("x"), 1_000);

        let mut back = snapshot(State::Live, 2, 0, 1);
        back.totals.delivered = 176;
        back.totals.delivered_late = 176;
        let lines = log.observe(&back, Some("x"), 162_000);

        assert_eq!(texts(&lines), vec![
            "Leader takes table reports again after 2m 41s. The <176> reports that waited are delivered. Nothing is behind."
        ]);
    }

    #[test]
    fn a_backlog_that_does_not_shrink_is_a_warning() {
        let mut log = ProgressLog::new("/j".to_string());
        let mut state = snapshot(State::CatchingUp, 5000, 5000, 3600);
        assert!(log.observe(&state, None, 0).is_empty(), "nothing was delivered yet");

        state.totals.delivered = 1;
        let start = log.observe(&state, None, 0);
        assert_eq!(texts(&start), vec!["Delivering reports that waited. <5000> reports are waiting, the oldest for 1h 0m (<5000> in the journal, <0> in memory)."]);

        // Thirty seconds later 30 reports went out, 60 came in, and the leader turned the tap away 12 times.
        state.pending_reports = 5030;
        state.disk_reports = 5030;
        state.oldest_age_ms = 3_615_000;
        state.totals.delivered = 31;
        state.totals.deferred = 12;
        let lines = log.observe(&state, None, 30_000);

        assert_eq!(lines.len(), 1);
        assert_eq!(lines[0].level, Level::Warn);
        assert!(lines[0].text.starts_with("Not catching up: delivered <30> reports in the last 30s (1.0 per second), but the oldest waiting report is now 1h 0m old"), "{}", lines[0].text);
        assert!(lines[0].text.contains("The leader asked to wait <12> times"), "{}", lines[0].text);
    }

    #[test]
    fn discarded_reports_are_told_at_once_and_then_once_a_minute() {
        let mut log = ProgressLog::new("/j".to_string());
        let mut state = snapshot(State::Buffering, 200_000, 200_000, 86_400);
        state.disk_bytes = GIB;
        log.observe(&state, Some("x"), 0);

        let mut told = Vec::new();
        for second in 1..=180u64 {
            state.totals.discarded_overflow = second * 3;
            for line in log.observe(&state, Some("x"), second * 1000) {
                if line.text.contains("discarded the") {
                    told.push((second, line.text));
                }
            }
        }

        assert_eq!(told.iter().map(|(second, _)| *second).collect::<Vec<_>>(), vec![1, 61, 121]);
        assert!(told[0].1.starts_with("Journal has reached its size of 1.0 GiB: discarded the <3> oldest undelivered reports to make room, <3> since the tap started."), "{}", told[0].1);
        assert!(told[1].1.contains("discarded the <180> oldest undelivered reports to make room, <183> since"), "{}", told[1].1);
        assert!(told[1].1.contains("more than 1d 0h ago is lost"), "{}", told[1].1);
    }

    #[test]
    fn a_tap_the_leader_does_not_know_is_told_what_to_check() {
        let mut log = ProgressLog::new("/j".to_string());
        log.observe(&snapshot(State::Live, 0, 0, 0), None, 0);

        let mut state = snapshot(State::Buffering, 5, 0, 3);
        state.unauthorized = true;
        let lines = log.observe(&state, Some("the leader does not accept the secret of this tap (HTTP 401)"), 1_000);
        assert!(lines[0].text.contains("the leader does not accept the secret of this tap (HTTP 401)"));
        assert!(lines[0].text.contains("Check `leader_secret`"));

        // A day later the tap gave up. That moment is logged by the queue itself. After it, a reminder every ten minutes.
        let mut suspended = snapshot(State::Suspended, 1, 0, 5);
        suspended.totals.discarded_unauthorized = 40_000;
        let mut reminders = 0;
        for minute in 0..60u64 {
            reminders += log.observe(&suspended, Some("HTTP 401"), 86_400_000 + minute * 60_000).len();
        }
        assert_eq!(reminders, 5);
    }

    #[test]
    fn damage_and_an_unusable_journal_are_told() {
        let mut log = ProgressLog::new("/j".to_string());
        log.observe(&snapshot(State::Live, 0, 0, 0), None, 0);

        let mut state = snapshot(State::Live, 0, 0, 0);
        state.totals.discarded_damaged = 2;
        state.totals.damaged_bytes = 9000;
        let lines = log.observe(&state, None, 1_000);
        assert!(lines[0].text.contains("skipped <2> reports and <8.8 KiB> that could not be read"), "{}", lines[0].text);
        assert!(log.observe(&state, None, 2_000).is_empty());

        state.waiting_for_journal = true;
        state.disk_usable = false;
        let lines = log.observe(&state, None, 3_000);
        assert!(lines[0].text.starts_with("Journal at [/j] cannot be opened."), "{}", lines[0].text);
        assert!(log.observe(&state, None, 4_000).is_empty());
    }

    #[test]
    fn durations_and_sizes_read_naturally() {
        assert_eq!(duration(999), "0s");
        assert_eq!(duration(61_000), "1m 1s");
        assert_eq!(duration(7_380_000), "2h 3m");
        assert_eq!(duration(90_000_000), "1d 1h");
        assert_eq!(duration(-5), "0s");
        assert_eq!(bytes(512), "512 B");
        assert_eq!(bytes(1536), "1.5 KiB");
        assert_eq!(bytes(GIB), "1.0 GiB");
    }
}
