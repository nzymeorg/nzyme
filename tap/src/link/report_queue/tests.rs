use std::io::{Read, Write};
use std::net::TcpListener;
use std::path::Path;
use std::sync::Arc;
use std::time::Duration;

use flate2::read::GzDecoder;
use nzyme_tap_journal::{inspect, Journal, JournalConfig};
use tempfile::TempDir;

use crate::link::report_queue::core::*;
use crate::link::report_queue::transport::{classify, Transport};

const BOOT: [u8; 16] = [1; 16];
const WALL_START: i64 = 1_800_000_000_000;

fn journal_config(directory: &Path) -> JournalConfig {
    JournalConfig {
        directory: directory.to_path_buf(),
        max_size_bytes: 64 * 1024,
        segment_size_bytes: 8 * 1024,
        min_free_space_bytes: 0,
        sync_interval: Duration::from_secs(3600),
        cursor_interval_records: 1_000_000,
        segment_max_records: 1_000_000,
    }
}

fn core(directory: &Path) -> QueueCore {
    QueueCore::new(journal_config(directory), BOOT, 42)
}

fn at(ms: u64) -> Now {
    Now { boot_clock_ms: ms, wall_ms: WALL_START + ms as i64 }
}

fn report(number: u8, built_at: Now) -> QueuedReport {
    QueuedReport {
        id: [number; 16],
        path: format!("test/{}", number),
        generated_at_ms: built_at.wall_ms,
        boot_id: BOOT,
        boot_clock_ms: built_at.boot_clock_ms,
        tap_version: "test".to_string(),
        gzip_body: Arc::new(vec![number; 600]),
    }
}

fn number_of(outgoing: &Outgoing) -> u8 {
    outgoing.id[0]
}

/// Sends until nothing is left or the leader stops answering, like the worker thread does.
fn deliver_all(core: &mut QueueCore, mut now_ms: u64) -> Vec<u8> {
    let mut delivered = Vec::new();
    loop {
        core.maintain(at(now_ms));
        let Some(outgoing) = core.next(at(now_ms)) else {
            return delivered;
        };
        delivered.push(number_of(&outgoing));
        core.complete(outgoing.id, Outcome::Delivered, at(now_ms));
        now_ms += 1;
    }
}

fn fail_until(core: &mut QueueCore, from_ms: u64, until_ms: u64, outcome: Outcome) -> Vec<u8> {
    let mut attempted = Vec::new();
    let mut now_ms = from_ms;
    while now_ms < until_ms {
        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            attempted.push(number_of(&outgoing));
            core.complete(outgoing.id, outcome, at(now_ms));
        }
        now_ms += 250;
    }
    attempted
}

fn pending_on_disk(directory: &Path) -> Vec<u8> {
    let mut numbers = Vec::new();
    let report = inspect::walk(directory, |record| {
        numbers.push((record.seq, record.id[0]));
        true
    }).unwrap();

    let acknowledged = report.acknowledged_seq.unwrap_or(0);
    numbers.into_iter().filter(|(seq, _)| *seq > acknowledged).map(|(_, number)| number).collect()
}

#[test]
fn a_reachable_leader_never_causes_a_write() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    for number in 1..=20u8 {
        let now = at(number as u64 * 10_000);
        core.accept(report(number, now), now);
        assert!(!core.maintain(now));

        let outgoing = core.next(now).unwrap();
        assert_eq!(number_of(&outgoing), number);
        assert!(core.next(now).is_none(), "one report in flight at a time");
        core.complete(outgoing.id, Outcome::Delivered, now);
    }

    let snapshot = core.snapshot(at(300_000));
    assert_eq!(snapshot.state, State::Live);
    assert_eq!(snapshot.totals.delivered, 20);
    assert_eq!(snapshot.totals.written_bytes, 0);
    assert_eq!(snapshot.pending_reports, 0);
    assert!(inspect::walk(dir.path(), |_| true).unwrap().segments.is_empty());
}

#[test]
fn a_short_interruption_stays_in_memory_and_a_long_one_goes_to_disk() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());
    let unavailable = Outcome::Unavailable { retry_after_ms: None };

    core.accept(report(1, at(0)), at(0));
    core.accept(report(2, at(0)), at(0));

    fail_until(&mut core, 0, SPILL_AFTER_MS - 1_000, unavailable);
    assert!(pending_on_disk(dir.path()).is_empty());
    assert_eq!(core.snapshot(at(SPILL_AFTER_MS - 1_000)).state, State::Buffering);

    fail_until(&mut core, SPILL_AFTER_MS - 1_000, SPILL_AFTER_MS + 1_000, unavailable);
    assert_eq!(pending_on_disk(dir.path()), vec![1, 2]);

    // With a backlog on disk, new reports go behind it right away.
    let now = at(SPILL_AFTER_MS + 2_000);
    core.accept(report(3, now), now);
    assert!(core.maintain(now));
    assert_eq!(pending_on_disk(dir.path()), vec![1, 2, 3]);

    let snapshot = core.snapshot(now);
    assert_eq!(snapshot.pending_reports, 3);
    assert_eq!(snapshot.memory_bytes, 0);
    assert!(snapshot.disk_bytes > 1_800);
    assert!(snapshot.oldest_age_ms >= (SPILL_AFTER_MS + 2_000) as i64);

    assert_eq!(deliver_all(&mut core, 200_000), vec![1, 2, 3]);

    let snapshot = core.snapshot(at(300_000));
    assert_eq!(snapshot.state, State::Live);
    assert_eq!(snapshot.totals.delivered_late, 3);
    assert_eq!(snapshot.disk_bytes, 0);
}

#[test]
fn order_holds_when_a_report_is_written_to_disk_while_it_is_in_flight() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    core.accept(report(1, at(0)), at(0));
    core.maintain(at(0));
    let in_flight = core.next(at(0)).unwrap();

    // The request hangs. Meanwhile the report gets old enough for the journal and more reports arrive.
    for number in 2..=4u8 {
        let now = at(number as u64 * 20_000);
        core.accept(report(number, now), now);
        core.maintain(now);
    }
    assert_eq!(pending_on_disk(dir.path()), vec![1, 2, 3, 4]);

    core.complete(in_flight.id, Outcome::Delivered, at(90_000));
    assert_eq!(deliver_all(&mut core, 90_001), vec![2, 3, 4]);
}

#[test]
fn a_backlog_survives_a_restart_and_goes_out_before_new_reports() {
    let dir = TempDir::new().unwrap();

    {
        let mut core = core(dir.path());
        for number in 1..=5u8 {
            core.accept(report(number, at(0)), at(0));
        }
        fail_until(&mut core, 0, 40_000, Outcome::Unavailable { retry_after_ms: None });
        core.accept(report(6, at(40_000)), at(40_000));
        core.flush(at(40_000));
    }

    let mut core = core(dir.path());
    core.accept(report(7, at(100_000)), at(100_000));
    assert_eq!(deliver_all(&mut core, 100_000), vec![1, 2, 3, 4, 5, 6, 7]);
}

#[test]
fn stopping_writes_what_is_still_in_memory() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    core.accept(report(1, at(0)), at(0));
    core.accept(report(2, at(0)), at(0));
    core.flush(at(10));

    assert_eq!(pending_on_disk(dir.path()), vec![1, 2]);
}

#[test]
fn a_refused_report_is_discarded_and_the_next_one_goes_out() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    for number in 1..=3u8 {
        core.accept(report(number, at(0)), at(0));
    }

    core.maintain(at(0));
    let first = core.next(at(0)).unwrap();
    core.complete(first.id, Outcome::Rejected { status: 422 }, at(0));

    assert_eq!(deliver_all(&mut core, 1), vec![2, 3]);

    let snapshot = core.snapshot(at(10));
    assert_eq!(snapshot.totals.discarded_rejected, 1);
    assert_eq!(snapshot.rejected_last_hour, 1);
    assert_eq!(snapshot.totals.delivered, 2);
    assert_eq!(core.snapshot(at(3_700_000)).rejected_last_hour, 0);
}

#[test]
fn a_leader_that_is_down_is_retried_with_growing_pauses_and_nothing_is_discarded() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    core.accept(report(1, at(0)), at(0));

    let mut attempts = Vec::new();
    let mut now_ms = 0;
    while now_ms < 3_600_000 {
        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            attempts.push(now_ms);
            core.complete(outgoing.id, Outcome::Unavailable { retry_after_ms: None }, at(now_ms));
        }
        now_ms += 100;
    }

    let pauses: Vec<u64> = attempts.windows(2).map(|pair| pair[1] - pair[0]).collect();
    assert!(pauses[0] <= 1_100, "first retry comes quickly: {:?}", &pauses[..8]);
    assert!(pauses.iter().all(|pause| *pause <= 60_100), "no pause is longer than a minute");
    assert!(pauses[10..].iter().all(|pause| *pause >= 30_000), "later retries are at least half a minute apart");

    assert_eq!(deliver_all(&mut core, 3_700_000), vec![1]);
    assert_eq!(core.snapshot(at(3_700_100)).totals.discarded_rejected, 0);
}

#[test]
fn the_leader_can_ask_for_a_pause() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    core.accept(report(1, at(0)), at(0));
    core.maintain(at(0));
    let outgoing = core.next(at(0)).unwrap();
    core.complete(outgoing.id, Outcome::Unavailable { retry_after_ms: Some(20_000) }, at(0));

    assert!(core.next(at(19_999)).is_none());
    assert!(core.next(at(25_001)).is_some());
}

#[test]
fn taps_with_different_seeds_do_not_retry_at_the_same_moments() {
    let first_retry = |seed: u64| {
        let dir = TempDir::new().unwrap();
        let mut core = QueueCore::new(journal_config(dir.path()), BOOT, seed);
        core.accept(report(1, at(0)), at(0));
        for attempt in 0..8u64 {
            let now = at(attempt * 100_000);
            core.maintain(now);
            let outgoing = core.next(now).unwrap();
            core.complete(outgoing.id, Outcome::Unavailable { retry_after_ms: None }, now);
        }
        (700_000..800_000u64).step_by(100).find(|ms| core.next(at(*ms)).is_some()).unwrap()
    };

    let moments: std::collections::HashSet<u64> = (1..=40).map(|seed| first_retry(seed * 7919)).collect();
    assert!(moments.len() > 25, "40 taps retry at {} different moments", moments.len());
}

#[test]
fn a_report_the_leader_keeps_failing_on_is_only_discarded_if_the_leader_accepts_the_one_after_it() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    core.accept(report(1, at(0)), at(0));
    core.accept(report(2, at(0)), at(0));
    core.accept(report(3, at(0)), at(0));

    // Fewer failures than the limit over a long time, and many failures in a short time, prove nothing.
    let attempted = fail_until(&mut core, 0, POISON_AFTER_MS - 1_000, Outcome::ServerError);
    assert!(attempted.len() as u32 >= POISON_SERVER_ERRORS);
    assert!(attempted.iter().all(|number| *number == 1), "only the oldest report is tried: {:?}", attempted);

    // The leader fails on the next report too: it is the leader, not the report.
    let mut now_ms = POISON_AFTER_MS;
    let probe = loop {
        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            break outgoing;
        }
        now_ms += 250;
    };
    assert_eq!(number_of(&probe), 2);
    core.complete(probe.id, Outcome::ServerError, at(now_ms));

    // One report can fail for a reason of its own, so the one after it is tried as well.
    let probe = loop {
        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            break outgoing;
        }
        now_ms += 250;
    };
    assert_eq!(number_of(&probe), 3);
    core.complete(probe.id, Outcome::ServerError, at(now_ms));
    assert_eq!(core.snapshot(at(now_ms)).totals.discarded_rejected, 0);

    let attempted = fail_until(&mut core, now_ms, now_ms + POISON_AFTER_MS - 1_000, Outcome::ServerError);
    assert!(attempted.iter().all(|number| *number == 1), "{:?}", attempted);

    // Now the leader accepts the next report. The oldest one gets one more attempt and is what it cannot handle.
    let mut now_ms = now_ms + POISON_AFTER_MS - 1_000;
    let probe = loop {
        core.maintain(at(now_ms));
        match core.next(at(now_ms)) {
            Some(outgoing) if number_of(&outgoing) == 1 => core.complete(outgoing.id, Outcome::ServerError, at(now_ms)),
            Some(outgoing) => break outgoing,
            None => {}
        }
        now_ms += 250;
    };
    assert_eq!(number_of(&probe), 2);
    core.complete(probe.id, Outcome::Delivered, at(now_ms));
    assert_eq!(core.snapshot(at(now_ms)).totals.discarded_rejected, 0);

    let last_attempt = core.next(at(now_ms)).unwrap();
    assert_eq!(number_of(&last_attempt), 1);
    core.complete(last_attempt.id, Outcome::ServerError, at(now_ms));

    let snapshot = core.snapshot(at(now_ms + 10));
    assert_eq!(snapshot.totals.discarded_rejected, 1);

    // The report that was sent ahead is not sent a second time.
    assert_eq!(deliver_all(&mut core, now_ms + 120_000), vec![3]);
    assert_eq!(core.snapshot(at(now_ms + 130_000)).totals.delivered, 2);
}

#[test]
fn a_leader_that_recovers_while_a_report_is_tested_costs_nothing() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    for number in 1..=3u8 {
        core.accept(report(number, at(0)), at(0));
    }

    // The leader fails on everything for a while and is well again when the report behind the oldest is tried.
    fail_until(&mut core, 0, POISON_AFTER_MS, Outcome::ServerError);

    let mut now_ms = POISON_AFTER_MS;
    let probe = loop {
        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            break outgoing;
        }
        now_ms += 250;
    };
    assert_eq!(number_of(&probe), 2);
    core.complete(probe.id, Outcome::Delivered, at(now_ms));

    assert_eq!(deliver_all(&mut core, now_ms + 1), vec![1, 3]);

    let snapshot = core.snapshot(at(now_ms + 10));
    assert_eq!(snapshot.totals.discarded_rejected, 0);
    assert_eq!(snapshot.totals.delivered, 3);
}

#[test]
fn a_table_the_leader_fails_on_does_not_hold_up_the_other_tables() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    let broken = |number: u8, now: Now| {
        let mut report = report(number, now);
        report.path = "broken/table".to_string();
        report
    };

    // Two tables report every ten seconds for an hour. The leader fails on every report of one of them.
    let mut delivered = Vec::new();
    let mut number = 0u8;
    for now_ms in (0..3_600_000u64).step_by(250) {
        if now_ms % 10_000 == 0 && number < 250 {
            core.accept(broken(number, at(now_ms)), at(now_ms));
            core.accept(report(number + 1, at(now_ms)), at(now_ms));
            number += 2;
        }

        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            let outcome = if outgoing.path == "broken/table" { Outcome::ServerError } else { Outcome::Delivered };
            if outcome == Outcome::Delivered {
                delivered.push(number_of(&outgoing));
            }
            core.complete(outgoing.id, outcome, at(now_ms));
        }
    }

    let snapshot = core.snapshot(at(3_600_000));
    let healthy: Vec<u8> = (0..250u8).filter(|number| number % 2 == 1).collect();
    delivered.dedup();

    assert_eq!(delivered, healthy, "every report of the healthy table arrives, in order");
    assert!(snapshot.pending_reports <= 2, "nothing piles up: {}", snapshot.pending_reports);
    assert!(snapshot.totals.discarded_rejected >= 120);
}

#[test]
fn a_report_that_is_never_answered_in_time_is_given_up_if_the_one_behind_it_is_taken() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    for number in 1..=3u8 {
        core.accept(report(number, at(0)), at(0));
    }

    let mut delivered = Vec::new();
    for now_ms in (0..POISON_STUCK_MS + 600_000).step_by(250) {
        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            let outcome = if number_of(&outgoing) == 1 { Outcome::Unavailable { retry_after_ms: None } } else { Outcome::Delivered };
            if outcome == Outcome::Delivered {
                delivered.push((number_of(&outgoing), now_ms));
            }
            core.complete(outgoing.id, outcome, at(now_ms));
        }
    }

    // No answer can be the link. The report is given up after the leader took another report three times and
    // still did not answer this one.
    assert_eq!(delivered.iter().map(|(number, _)| *number).collect::<Vec<_>>(), vec![2, 3, 2]);
    assert!(delivered[0].1 >= POISON_STUCK_MS, "not before the report was stuck for long");

    let snapshot = core.snapshot(at(POISON_STUCK_MS + 600_000));
    assert_eq!(snapshot.totals.discarded_rejected, 1);
    assert_eq!(snapshot.totals.delivered, 2, "a report that was sent twice is delivered once");
    assert_eq!(snapshot.pending_reports, 0);
}

#[test]
fn a_leader_that_asks_to_wait_after_the_test_does_not_cost_the_report() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    for number in 1..=3u8 {
        core.accept(report(number, at(0)), at(0));
    }

    fail_until(&mut core, 0, POISON_AFTER_MS, Outcome::ServerError);

    // The leader is back and busy with taps that catch up: it takes the report behind, and defers the oldest.
    let mut delivered = Vec::new();
    let mut deferred = 0;
    for now_ms in (POISON_AFTER_MS..POISON_AFTER_MS + 600_000).step_by(250) {
        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            if number_of(&outgoing) == 1 && deferred < 5 {
                deferred += 1;
                core.complete(outgoing.id, Outcome::Unavailable { retry_after_ms: Some(2_000) }, at(now_ms));
            } else {
                delivered.push(number_of(&outgoing));
                core.complete(outgoing.id, Outcome::Delivered, at(now_ms));
            }
        }
    }

    assert_eq!(delivered, vec![2, 1, 3]);
    assert_eq!(core.snapshot(at(POISON_AFTER_MS + 600_000)).totals.discarded_rejected, 0);
}

#[test]
fn two_tables_that_fail_together_do_not_stop_the_others() {
    let dir = TempDir::new().unwrap();

    // Room for the minutes it takes until both tables are known to fail.
    let mut config = journal_config(dir.path());
    config.max_size_bytes = 1024 * 1024;
    let mut core = QueueCore::new(config, BOOT, 42);

    // Like tcp and udp, the two broken tables follow each other in every cycle.
    let mut delivered = Vec::new();
    for now_ms in (0..3_600_000u64).step_by(250) {
        if now_ms % 10_000 == 0 {
            let number = (now_ms / 10_000) as u8;
            for (index, table) in ["broken/one", "broken/two", "healthy/one", "healthy/two"].iter().enumerate() {
                let mut report = report(number, at(now_ms));
                report.id[1] = index as u8;
                report.path = table.to_string();
                core.accept(report, at(now_ms));
            }
        }

        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            let outcome = if outgoing.path.starts_with("broken/") { Outcome::ServerError } else { Outcome::Delivered };
            if outcome == Outcome::Delivered {
                delivered.push((number_of(&outgoing), outgoing.path.clone()));
            }
            core.complete(outgoing.id, outcome, at(now_ms));
        }
    }

    let snapshot = core.snapshot(at(3_600_000));
    delivered.dedup();

    assert_eq!(snapshot.totals.discarded_overflow, 0);
    assert!(delivered.len() >= 2 * 355, "every report of the healthy tables arrives: {}", delivered.len());
    assert!(snapshot.pending_reports <= 8, "nothing piles up: {}", snapshot.pending_reports);
    assert!(snapshot.totals.discarded_rejected >= 2 * 355, "{}", snapshot.totals.discarded_rejected);
}

#[test]
fn a_worker_that_starts_again_sends_again() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    core.accept(report(1, at(0)), at(0));
    let lost = core.next(at(0)).unwrap();
    assert!(core.next(at(60_000)).is_none(), "one report at a time");

    core.abandon_in_flight(at(60_000));

    let again = (60_000..200_000u64).step_by(250).find_map(|ms| core.next(at(ms))).unwrap();
    assert_eq!(again.id, lost.id);
    assert_eq!(core.snapshot(at(200_000)).totals.failed_attempts, 1);
}

#[test]
fn a_failing_leader_never_costs_the_newest_report() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    core.accept(report(1, at(0)), at(0));
    let attempted = fail_until(&mut core, 0, POISON_AFTER_MS * 4, Outcome::ServerError);

    assert!(attempted.iter().all(|number| *number == 1));
    assert_eq!(deliver_all(&mut core, POISON_AFTER_MS * 4 + 70_000), vec![1]);
}

#[test]
fn a_tap_the_leader_does_not_know_keeps_its_journal_for_a_day() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    for number in 1..=3u8 {
        core.accept(report(number, at(0)), at(0));
    }

    let mut attempts = Vec::new();
    let mut now_ms = 0;
    while now_ms < UNAUTHORIZED_GRACE_MS - 120_000 {
        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            attempts.push(now_ms);
            core.complete(outgoing.id, Outcome::Unauthorized, at(now_ms));
        }
        now_ms += 5_000;
    }

    assert!(attempts.windows(2).all(|pair| pair[1] - pair[0] >= UNAUTHORIZED_RETRY_MS), "at most one try a minute");
    assert_eq!(pending_on_disk(dir.path()), vec![1, 2, 3]);
    assert_ne!(core.snapshot(at(now_ms)).state, State::Suspended);

    // The secret is put right within the day: everything is delivered.
    assert_eq!(deliver_all(&mut core, now_ms + 120_000), vec![1, 2, 3]);
}

#[test]
fn after_a_day_without_authorization_the_journal_is_given_up_until_the_leader_accepts_the_tap_again() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    for number in 1..=3u8 {
        core.accept(report(number, at(0)), at(0));
    }

    let mut now_ms = UNAUTHORIZED_GRACE_MS + 600_000;
    fail_until(&mut core, 0, now_ms, Outcome::Unauthorized);

    let snapshot = core.snapshot(at(now_ms));
    assert_eq!(snapshot.state, State::Suspended);
    assert_eq!(snapshot.totals.discarded_unauthorized, 3);
    assert_eq!(snapshot.pending_reports, 0);
    assert!(pending_on_disk(dir.path()).is_empty());

    // Reports that arrive now are not written, however long it takes.
    let written_before = snapshot.totals.written_bytes;
    for number in 10..=40u8 {
        now_ms += 10_000;
        core.accept(report(number, at(now_ms)), at(now_ms));
        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            core.complete(outgoing.id, Outcome::Unauthorized, at(now_ms));
        }
    }
    let snapshot = core.snapshot(at(now_ms));
    assert_eq!(snapshot.pending_reports, 1);
    assert_eq!(snapshot.totals.written_bytes, written_before);
    assert!(pending_on_disk(dir.path()).is_empty());

    now_ms += 200_000;
    assert_eq!(deliver_all(&mut core, now_ms), vec![40]);
    assert_eq!(core.snapshot(at(now_ms + 10)).state, State::Live);

    // Journaling works again.
    let later = now_ms + 1_000;
    core.accept(report(50, at(later)), at(later));
    fail_until(&mut core, later, later + 40_000, Outcome::Unavailable { retry_after_ms: None });
    assert_eq!(pending_on_disk(dir.path()), vec![50]);
}

#[test]
fn time_in_which_the_leader_could_not_be_reached_does_not_count_as_unauthorized() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    for number in 1..=3u8 {
        core.accept(report(number, at(0)), at(0));
    }

    // One refusal, more than a day without any answer, and two more refusals.
    fail_until(&mut core, 0, 1_000, Outcome::Unauthorized);
    let away_until = UNAUTHORIZED_GRACE_MS + 3_600_000;
    fail_until(&mut core, 1_000, away_until, Outcome::Unavailable { retry_after_ms: None });
    fail_until(&mut core, away_until, away_until + 200_000, Outcome::Unauthorized);

    let snapshot = core.snapshot(at(away_until + 200_000));
    assert_ne!(snapshot.state, State::Suspended);
    assert_eq!(snapshot.totals.discarded_unauthorized, 0);
    assert_eq!(pending_on_disk(dir.path()), vec![1, 2, 3]);
}

#[test]
fn a_deleted_tap_gives_up_its_journal_at_once() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    for number in 1..=4u8 {
        core.accept(report(number, at(0)), at(0));
    }
    fail_until(&mut core, 0, 40_000, Outcome::Unavailable { retry_after_ms: None });
    assert_eq!(pending_on_disk(dir.path()).len(), 4);

    let mut now_ms = 40_000;
    loop {
        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            core.complete(outgoing.id, Outcome::Gone, at(now_ms));
            break;
        }
        now_ms += 500;
    }

    let snapshot = core.snapshot(at(now_ms));
    assert_eq!(snapshot.state, State::Suspended);
    assert_eq!(snapshot.totals.discarded_unauthorized, 4);
    assert!(pending_on_disk(dir.path()).is_empty());
}

#[test]
fn report_times_follow_a_clock_that_was_set_while_the_report_waited() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    // Built ten minutes after boot by a tap that believes it is the year 2000.
    let wrong_wall = 946_684_800_000;
    let mut built = report(1, at(600_000));
    built.generated_at_ms = wrong_wall;
    core.accept(built, Now { boot_clock_ms: 600_000, wall_ms: wrong_wall });

    // Two hours later the clock is right.
    let now = at(600_000 + 7_200_000);
    core.maintain(now);
    let outgoing = core.next(now).unwrap();
    assert_eq!(outgoing.generated_at_ms, now.wall_ms - 7_200_000);
    assert_eq!(outgoing.age_ms, 7_200_000);
}

#[test]
fn reports_of_an_earlier_boot_keep_the_time_they_were_stamped_with() {
    let dir = TempDir::new().unwrap();

    {
        let mut earlier = QueueCore::new(journal_config(dir.path()), [9; 16], 42);
        let mut built = report(1, at(5_000_000));
        built.boot_id = [9; 16];
        earlier.accept(built, at(5_000_000));
        earlier.flush(at(5_000_000));
    }

    let mut core = core(dir.path());
    let now = at(6_000_000);
    core.maintain(now);
    let outgoing = core.next(now).unwrap();
    assert_eq!(outgoing.generated_at_ms, WALL_START + 5_000_000);
    assert_eq!(outgoing.age_ms, 1_000_000);
}

#[test]
fn a_report_of_this_boot_is_dated_by_its_age_whatever_the_wall_clock_says() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    // The clock of the tap is forty days behind. The report is three seconds old all the same.
    let forty_days_ms = 40 * 86_400_000;
    let built = Now { boot_clock_ms: 10_000, wall_ms: WALL_START - forty_days_ms };
    core.accept(report(1, built), built);

    let now = Now { boot_clock_ms: 13_000, wall_ms: WALL_START - forty_days_ms + 3_000 };
    core.maintain(now);
    assert_eq!(core.next(now).unwrap().age_ms, 3_000);
}

#[test]
fn a_journal_that_cannot_be_opened_delays_delivery_briefly_and_keeps_what_it_holds() {
    let dir = TempDir::new().unwrap();

    {
        let mut earlier = core(dir.path());
        earlier.accept(report(1, at(0)), at(0));
        earlier.accept(report(2, at(0)), at(0));
        earlier.flush(at(0));
    }

    // Stands in for a disk that fails: the journal cannot be opened while someone else holds it.
    let blocker = Journal::open(journal_config(dir.path())).unwrap();

    let mut core = core(dir.path());
    core.accept(report(3, at(0)), at(0));
    core.maintain(at(0));
    assert!(core.next(at(0)).is_none(), "waits for the journal, which may hold older reports");
    assert!(!core.snapshot(at(0)).disk_usable);

    core.maintain(at(JOURNAL_HOLD_MS - 1_000));
    assert!(core.next(at(JOURNAL_HOLD_MS - 1_000)).is_none());

    assert_eq!(deliver_all(&mut core, JOURNAL_HOLD_MS + 1), vec![3]);
    assert!(core.snapshot(at(JOURNAL_HOLD_MS + 10)).totals.io_errors > 0);

    // The journal comes back. What it holds is older than what the leader already has, and is delivered all the same.
    drop(blocker);
    let later = JOURNAL_HOLD_MS + 60_000;
    core.accept(report(4, at(later)), at(later));
    assert_eq!(deliver_all(&mut core, later), vec![1, 2, 4]);

    let snapshot = core.snapshot(at(later + 10));
    assert!(snapshot.disk_usable);
    assert_eq!(snapshot.totals.discarded_damaged, 0);
    assert!(pending_on_disk(dir.path()).is_empty());
}

#[test]
fn a_journal_that_comes_back_in_time_keeps_its_backlog() {
    let dir = TempDir::new().unwrap();

    {
        let mut earlier = core(dir.path());
        earlier.accept(report(1, at(0)), at(0));
        earlier.flush(at(0));
    }

    let blocker = Journal::open(journal_config(dir.path())).unwrap();

    let mut core = core(dir.path());
    core.accept(report(2, at(0)), at(0));
    core.maintain(at(0));
    assert!(core.next(at(0)).is_none());

    drop(blocker);
    assert_eq!(deliver_all(&mut core, 30_000), vec![1, 2]);
    assert_eq!(core.snapshot(at(40_000)).totals.discarded_damaged, 0);
}

#[test]
fn memory_is_bounded_when_nothing_can_be_written() {
    let dir = TempDir::new().unwrap();
    let _blocker = Journal::open(journal_config(dir.path())).unwrap();
    let mut core = core(dir.path());

    let large = |number: u8, now: Now| QueuedReport { gzip_body: Arc::new(vec![number; 1024 * 1024]), ..report(number, now) };

    for number in 1..=50u8 {
        let now = at(number as u64 * 1_000);
        core.accept(large(number, now), now);
        core.maintain(now);
    }

    let snapshot = core.snapshot(at(60_000));
    assert!(snapshot.memory_bytes <= MEMORY_MAX_BYTES);
    assert_eq!(snapshot.pending_reports + snapshot.totals.discarded_overflow, 50);
    assert_eq!(snapshot.overflow_last_hour, snapshot.totals.discarded_overflow);

    let delivered = deliver_all(&mut core, JOURNAL_HOLD_MS + 60_000);
    assert_eq!(*delivered.last().unwrap(), 50, "the newest reports are the ones that are kept");
    assert!(delivered.windows(2).all(|pair| pair[0] < pair[1]));
}

#[test]
fn a_full_journal_drops_its_oldest_reports_and_counts_them() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    for number in 1..=200u8 {
        let now = at(number as u64 * 10_000);
        core.accept(report(number, now), now);
        core.maintain(now);
        if let Some(outgoing) = core.next(now) {
            core.complete(outgoing.id, Outcome::Unavailable { retry_after_ms: None }, now);
        }
    }

    let snapshot = core.snapshot(at(2_010_000));
    assert!(snapshot.disk_bytes <= snapshot.disk_max_bytes);
    assert!(snapshot.totals.discarded_overflow > 50);
    assert_eq!(snapshot.pending_reports + snapshot.totals.discarded_overflow, 200);

    let delivered = deliver_all(&mut core, 2_100_000);
    assert_eq!(delivered.len() as u64, snapshot.pending_reports);
    assert_eq!(*delivered.last().unwrap(), 200);
    assert!(delivered.windows(2).all(|pair| pair[1] == pair[0] + 1), "what is left is in order without gaps");
}

#[test]
fn a_clear_request_drops_everything_that_waits() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    for number in 1..=4u8 {
        core.accept(report(number, at(0)), at(0));
    }
    fail_until(&mut core, 0, 40_000, Outcome::Unavailable { retry_after_ms: None });
    core.accept(report(5, at(40_000)), at(40_000));

    assert!(matches!(inspect::clear(dir.path()).unwrap(), inspect::ClearOutcome::Requested));
    core.maintain(at(42_000));

    assert!(!inspect::clear_requested(dir.path()));
    let snapshot = core.snapshot(at(42_000));
    assert_eq!(snapshot.pending_reports, 0);
    assert_eq!(snapshot.totals.discarded_cleared, 5);

    core.accept(report(6, at(50_000)), at(50_000));
    assert_eq!(deliver_all(&mut core, 120_000), vec![6]);
}

#[test]
fn an_outcome_for_a_report_that_is_not_in_flight_changes_nothing() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    core.accept(report(1, at(0)), at(0));
    core.complete([1; 16], Outcome::Delivered, at(0));
    core.complete([9; 16], Outcome::Rejected { status: 422 }, at(0));

    assert_eq!(deliver_all(&mut core, 1), vec![1]);
}

#[test]
fn status_codes_are_sorted_into_what_to_do_with_the_report() {
    for status in [200, 201, 204, 403] {
        assert_eq!(classify(status, None), Outcome::Delivered, "{}", status);
    }
    for status in [400, 404, 405, 413, 415, 422] {
        assert_eq!(classify(status, None), Outcome::Rejected { status }, "{}", status);
    }
    assert_eq!(classify(401, None), Outcome::Unauthorized);
    assert_eq!(classify(410, None), Outcome::Gone);
    assert_eq!(classify(500, None), Outcome::ServerError);
    for status in [301, 408, 429, 501, 502, 503, 504, 599] {
        assert_eq!(classify(status, Some(7_000)), Outcome::Unavailable { retry_after_ms: Some(7_000) }, "{}", status);
    }
}

fn serve_once(response: &'static str) -> (String, std::thread::JoinHandle<(String, Vec<u8>)>) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let address = format!("http://{}/", listener.local_addr().unwrap());

    let handle = std::thread::spawn(move || {
        let (mut stream, _) = listener.accept().unwrap();
        let mut received = Vec::new();
        let mut buffer = [0u8; 4096];

        let (head, body) = loop {
            let read = stream.read(&mut buffer).unwrap();
            received.extend_from_slice(&buffer[..read]);

            if let Some(end) = received.windows(4).position(|window| window == b"\r\n\r\n") {
                let head = String::from_utf8_lossy(&received[..end]).to_string();
                let length: usize = head.lines()
                    .find_map(|line| line.to_ascii_lowercase().strip_prefix("content-length:").map(|v| v.trim().parse().unwrap()))
                    .unwrap();
                while received.len() < end + 4 + length {
                    let read = stream.read(&mut buffer).unwrap();
                    received.extend_from_slice(&buffer[..read]);
                }
                break (head, received[end + 4..].to_vec());
            }
        };

        stream.write_all(response.as_bytes()).unwrap();
        (head, body)
    });

    (address, handle)
}

fn http_transport(address: &str) -> crate::link::report_queue::transport::HttpTransport {
    let example = std::fs::read_to_string(concat!(env!("CARGO_MANIFEST_DIR"), "/nzyme-tap.conf.example")).unwrap();
    let mut configuration: crate::configuration::Configuration = toml::from_str(&example).unwrap();
    configuration.general.leader_uri = address.to_string();
    configuration.general.leader_secret = "s".repeat(64);

    crate::link::report_queue::transport::HttpTransport::new(&configuration).unwrap()
}

#[test]
fn a_report_reaches_the_leader_compressed_with_its_id_and_time() {
    let (address, server) = serve_once("HTTP/1.1 201 Created\r\nX-Nzyme-Node: true\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");

    let json = r#"{"sessions":[1,2,3]}"#;
    let mut encoder = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::fast());
    encoder.write_all(json.as_bytes()).unwrap();

    let outgoing = Outgoing {
        id: [0xab; 16],
        path: "tcp/sessions".to_string(),
        generated_at_ms: 1_800_000_123_456,
        age_ms: 5,
        gzip_body: Arc::new(encoder.finish().unwrap()),
    };

    let result = http_transport(&address).send(&outgoing);
    assert_eq!(result.outcome, Outcome::Delivered);
    assert_eq!(result.status, Some(201));

    let (head, body) = server.join().unwrap();
    let head = head.to_ascii_lowercase();
    assert!(head.starts_with("post /api/taps/tables/tcp/sessions "), "{}", head);
    assert!(head.contains("x-nzyme-report-id: abababab-abab-abab-abab-abababababab"), "{}", head);
    assert!(head.contains("x-nzyme-report-generated-at: 1800000123456"), "{}", head);
    assert!(head.contains("x-nzyme-report-age: 5"), "{}", head);
    assert!(head.contains("content-encoding: gzip"), "{}", head);
    assert!(head.contains("content-type: application/json"), "{}", head);
    assert!(head.contains(&format!("authorization: bearer {}", "s".repeat(64))), "{}", head);

    let mut decoded = String::new();
    GzDecoder::new(&body[..]).read_to_string(&mut decoded).unwrap();
    assert_eq!(decoded, json);
}

#[test]
fn the_pause_a_leader_asks_for_is_read_from_its_answer() {
    let (address, server) = serve_once(
        "HTTP/1.1 503 Service Unavailable\r\nX-Nzyme-Node: true\r\nRetry-After: 17\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
    );

    let outgoing = Outgoing {
        id: [1; 16], path: "dns/summary".to_string(), generated_at_ms: 1, age_ms: 0, gzip_body: Arc::new(vec![1, 2, 3])
    };

    let result = http_transport(&address).send(&outgoing);
    assert_eq!(result.outcome, Outcome::Unavailable { retry_after_ms: Some(17_000) });
    server.join().unwrap();
}

#[test]
fn an_answer_that_is_not_from_a_node_decides_nothing() {
    // What a captive portal, a login proxy or a load balancer without a node behind it answers.
    for response in [
        "HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
        "HTTP/1.1 410 Gone\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
        "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
        "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:9/login\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
    ] {
        let (address, server) = serve_once(response);

        let outgoing = Outgoing {
            id: [1; 16], path: "dns/summary".to_string(), generated_at_ms: 1, age_ms: 0, gzip_body: Arc::new(vec![1, 2, 3])
        };

        let result = http_transport(&address).send(&outgoing);
        assert_eq!(result.outcome, Outcome::Unavailable { retry_after_ms: None }, "{}", response);
        assert!(result.error.unwrap().contains("something else than a Nzyme node"));
        server.join().unwrap();
    }
}

#[test]
fn a_leader_that_is_not_there_counts_as_unavailable() {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let address = format!("http://{}/", listener.local_addr().unwrap());
    drop(listener);

    let outgoing = Outgoing {
        id: [1; 16], path: "dns/summary".to_string(), generated_at_ms: 1, age_ms: 0, gzip_body: Arc::new(vec![1, 2, 3])
    };

    let result = http_transport(&address).send(&outgoing);
    assert_eq!(result.outcome, Outcome::Unavailable { retry_after_ms: None });
    assert!(result.error.is_some());
}

#[test]
fn a_leader_that_asks_to_wait_is_not_a_failing_leader_until_it_only_does_that() {
    let dir = TempDir::new().unwrap();
    let mut core = core(dir.path());

    for number in 1..=3u8 {
        core.accept(report(number, at(0)), at(0));
    }

    // Turned away for a while, as when many taps deliver a backlog at once.
    let mut now_ms = 0;
    while now_ms < DEFERRED_IS_FAILING_MS - 2_000 {
        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            core.complete(outgoing.id, Outcome::Unavailable { retry_after_ms: Some(2_000) }, at(now_ms));
        }
        now_ms += 500;
    }

    let snapshot = core.snapshot(at(now_ms));
    assert_eq!(snapshot.state, State::Live);
    assert!(snapshot.totals.deferred >= 5);
    assert_eq!(snapshot.totals.failed_attempts, 0);

    // Nothing but that for half a minute: reports are not getting through.
    while now_ms < DEFERRED_IS_FAILING_MS + 5_000 {
        core.maintain(at(now_ms));
        if let Some(outgoing) = core.next(at(now_ms)) {
            core.complete(outgoing.id, Outcome::Unavailable { retry_after_ms: Some(2_000) }, at(now_ms));
        }
        now_ms += 500;
    }
    assert_eq!(core.snapshot(at(now_ms)).state, State::Buffering);

    // One delivery and it counts as delivering again.
    now_ms += 5_000;
    core.maintain(at(now_ms));
    let outgoing = core.next(at(now_ms)).unwrap();
    core.complete(outgoing.id, Outcome::Delivered, at(now_ms));
    assert_ne!(core.snapshot(at(now_ms)).state, State::Buffering);
}
