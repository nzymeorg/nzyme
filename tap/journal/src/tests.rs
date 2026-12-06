use std::fs::{self, OpenOptions};
use std::io::Write;
use std::os::unix::fs::FileExt;
use std::path::Path;
use std::time::Duration;

use tempfile::TempDir;

use crate::format::{Compression, Record, SEGMENT_HEADER_LEN};
use crate::inspect::{self, ClearOutcome};
use crate::journal::{
    list_segment_files, read_cursor, write_cursor_file, AppendError, Journal, JournalConfig, NewRecord,
    CLEAR_REQUEST_FILE, CURSOR_FILE, LOCK_FILE
};

const SEGMENT_SIZE: u64 = 4096;

fn config(directory: &Path) -> JournalConfig {
    JournalConfig {
        directory: directory.to_path_buf(),
        max_size_bytes: SEGMENT_SIZE * 8,
        segment_size_bytes: SEGMENT_SIZE,
        min_free_space_bytes: 0,
        sync_interval: Duration::from_secs(3600),
        cursor_interval_records: 1_000_000,
        segment_max_records: 1_000_000,
    }
}

fn payload_of(number: u64, length: usize) -> Vec<u8> {
    (0..length).map(|i| (number as usize * 31 + i * 7) as u8).collect()
}

fn append(journal: &mut Journal, number: u64, length: usize) -> Result<u64, AppendError> {
    let payload = payload_of(number, length);
    journal.append(NewRecord {
        id: (number as u128).to_le_bytes(),
        generated_at_ms: 1_700_000_000_000 + number as i64,
        boot_id: [7; 16],
        boot_clock_ms: number,
        compression: Compression::None,
        tap_version: "2.0.0-test",
        path: "tcp/sessions",
        payload: &payload,
    })
}

fn drain(journal: &mut Journal) -> Vec<u64> {
    let mut numbers = Vec::new();
    while let Some(record) = journal.peek().unwrap() {
        let seq = record.seq;
        let number = u128::from_le_bytes(record.id) as u64;
        assert_eq!(record.payload, payload_of(number, record.payload.len()), "payload of record {} is intact", number);
        numbers.push(number);
        journal.acknowledge(seq).unwrap();
    }
    numbers
}

fn segment_count(directory: &Path) -> usize {
    list_segment_files(directory).unwrap().len()
}

#[test]
fn records_come_back_in_order_with_all_fields() {
    let dir = TempDir::new().unwrap();
    let mut journal = Journal::open(config(dir.path())).unwrap();

    for number in 1..=50 {
        append(&mut journal, number, 300).unwrap();
    }

    assert_eq!(journal.pending_records(), 50);
    assert!(segment_count(dir.path()) > 1, "records are spread over several segments");

    let head = journal.peek().unwrap().unwrap().clone();
    assert_eq!(head.seq, 1);
    assert_eq!(head.generated_at_ms, 1_700_000_000_001);
    assert_eq!(head.boot_id, [7; 16]);
    assert_eq!(head.boot_clock_ms, 1);
    assert_eq!(head.tap_version, "2.0.0-test");
    assert_eq!(head.path, "tcp/sessions");

    assert_eq!(drain(&mut journal), (1..=50).collect::<Vec<u64>>());
    assert!(journal.is_empty());
    assert_eq!(segment_count(dir.path()), 0, "a drained journal leaves no segments behind");
}

#[test]
fn peek_does_not_move_on_and_second_record_can_be_read() {
    let dir = TempDir::new().unwrap();
    let mut journal = Journal::open(config(dir.path())).unwrap();

    append(&mut journal, 1, 100).unwrap();
    assert!(journal.peek_behind(1).unwrap().is_empty());

    for number in 2..=40 {
        append(&mut journal, number, 300).unwrap();
    }

    for expected in 1..=39u64 {
        assert_eq!(journal.peek().unwrap().unwrap().seq, expected);
        assert_eq!(journal.peek().unwrap().unwrap().seq, expected);
        assert_eq!(journal.peek_behind(1).unwrap()[0].seq, expected + 1, "second record across segment borders");
        journal.acknowledge(expected).unwrap();
    }
}

#[test]
fn acknowledging_something_else_than_the_oldest_record_does_nothing() {
    let dir = TempDir::new().unwrap();
    let mut journal = Journal::open(config(dir.path())).unwrap();

    append(&mut journal, 1, 100).unwrap();
    append(&mut journal, 2, 100).unwrap();

    journal.acknowledge(2).unwrap();
    journal.acknowledge(99).unwrap();
    assert_eq!(journal.peek().unwrap().unwrap().seq, 1);
    assert_eq!(journal.pending_records(), 2);
}

#[test]
fn reopening_continues_behind_the_cursor() {
    let dir = TempDir::new().unwrap();

    {
        let mut journal = Journal::open(config(dir.path())).unwrap();
        for number in 1..=30 {
            append(&mut journal, number, 300).unwrap();
        }
        for seq in 1..=12 {
            assert_eq!(journal.peek().unwrap().unwrap().seq, seq);
            journal.acknowledge(seq).unwrap();
        }
        journal.sync_now().unwrap();
    }

    assert_eq!(read_cursor(dir.path()), Some(12));

    let mut journal = Journal::open(config(dir.path())).unwrap();
    assert_eq!(journal.pending_records(), 18);
    append(&mut journal, 31, 300).unwrap();
    assert_eq!(drain(&mut journal), (13..=31).collect::<Vec<u64>>());
}

#[test]
fn a_lost_cursor_sends_again_from_the_oldest_segment() {
    let dir = TempDir::new().unwrap();

    {
        let mut journal = Journal::open(config(dir.path())).unwrap();
        for number in 1..=30 {
            append(&mut journal, number, 300).unwrap();
        }
        for seq in 1..=20 {
            journal.peek().unwrap();
            journal.acknowledge(seq).unwrap();
        }
        journal.sync_now().unwrap();
    }

    let oldest_remaining = list_segment_files(dir.path()).unwrap()[0].0;
    assert!(oldest_remaining > 1, "segments that were read completely are gone");

    // A number without its checksum, or with one that does not fit, is not trusted either.
    for broken in [None, Some("not a number"), Some(""), Some("25\n"), Some("25 00000000\n")] {
        match broken {
            None => fs::remove_file(dir.path().join(CURSOR_FILE)).unwrap(),
            Some(content) => fs::write(dir.path().join(CURSOR_FILE), content).unwrap(),
        }

        let mut journal = Journal::open(config(dir.path())).unwrap();
        assert_eq!(journal.peek().unwrap().unwrap().seq, oldest_remaining);
        assert_eq!(journal.stats().next_seq, 31);
    }
}

#[test]
fn a_cursor_ahead_of_the_data_does_not_hide_new_records() {
    let dir = TempDir::new().unwrap();

    {
        let mut journal = Journal::open(config(dir.path())).unwrap();
        for number in 1..=5 {
            append(&mut journal, number, 100).unwrap();
        }
    }

    // As if records 6 to 9 were delivered and acknowledged, but never reached the disk before a power cut.
    write_cursor_file(dir.path(), 9).unwrap();

    let mut journal = Journal::open(config(dir.path())).unwrap();
    assert!(journal.is_empty());
    assert!(journal.peek().unwrap().is_none());

    assert_eq!(append(&mut journal, 100, 100).unwrap(), 10);
    assert_eq!(drain(&mut journal), vec![100]);
}

#[test]
fn a_full_journal_drops_its_oldest_records() {
    let dir = TempDir::new().unwrap();
    let mut journal = Journal::open(config(dir.path())).unwrap();

    for number in 1..=400 {
        append(&mut journal, number, 300).unwrap();
        assert!(journal.size_bytes() <= SEGMENT_SIZE * 8, "journal stays below its limit");
    }

    let dropped = journal.counters().overflow_records;
    assert!(dropped > 0);
    assert_eq!(journal.pending_records(), 400 - dropped);

    let delivered = drain(&mut journal);
    assert_eq!(delivered, (dropped + 1..=400).collect::<Vec<u64>>(), "the newest records survive, in order");
}

#[test]
fn dropping_the_segment_under_the_reader_moves_it_on() {
    let dir = TempDir::new().unwrap();
    let mut journal = Journal::open(config(dir.path())).unwrap();

    for number in 1..=20 {
        append(&mut journal, number, 300).unwrap();
    }

    assert_eq!(journal.peek().unwrap().unwrap().seq, 1);
    journal.acknowledge(1).unwrap();
    assert_eq!(journal.peek().unwrap().unwrap().seq, 2);

    for number in 21..=400 {
        append(&mut journal, number, 300).unwrap();
    }

    let head = journal.peek().unwrap().unwrap().seq;
    assert!(head > 2);
    // Record 2 was in flight when its segment went away.
    journal.acknowledge(2).unwrap();
    assert_eq!(journal.peek().unwrap().unwrap().seq, head);
    assert_eq!(journal.counters().overflow_records, head - 2);
}

#[test]
fn a_record_larger_than_the_journal_is_refused_and_one_larger_than_a_segment_is_kept() {
    let dir = TempDir::new().unwrap();
    let mut journal = Journal::open(config(dir.path())).unwrap();

    assert!(matches!(append(&mut journal, 1, (SEGMENT_SIZE * 8) as usize), Err(AppendError::TooLarge)));
    assert!(journal.is_empty());

    append(&mut journal, 2, (SEGMENT_SIZE * 2) as usize).unwrap();
    append(&mut journal, 3, 100).unwrap();
    assert_eq!(drain(&mut journal), vec![2, 3]);
}

#[test]
fn a_full_file_system_refuses_new_records() {
    let dir = TempDir::new().unwrap();
    let mut settings = config(dir.path());
    settings.min_free_space_bytes = u64::MAX / 2;
    let mut journal = Journal::open(settings).unwrap();

    assert!(matches!(append(&mut journal, 1, 100), Err(AppendError::NoSpace)));
    assert!(matches!(append(&mut journal, 2, 100), Err(AppendError::NoSpace)));
    assert!(journal.is_empty());
}

#[test]
fn a_tail_cut_at_any_byte_keeps_every_complete_record() {
    let dir = TempDir::new().unwrap();
    let mut settings = config(dir.path());
    settings.segment_size_bytes = 1024 * 1024;
    settings.max_size_bytes = 8 * 1024 * 1024;

    let mut ends = Vec::new();
    {
        let mut journal = Journal::open(settings.clone()).unwrap();
        for number in 1..=6 {
            append(&mut journal, number, 40).unwrap();
            ends.push(journal.size_bytes());
        }
    }

    let (_, segment) = list_segment_files(dir.path()).unwrap().remove(0);
    let original = fs::read(&segment).unwrap();

    for cut in 0..original.len() {
        fs::write(&segment, &original[..cut]).unwrap();

        let mut journal = Journal::open(settings.clone()).unwrap();
        let complete = ends.iter().filter(|end| **end <= cut as u64).count() as u64;

        if (cut as u64) < SEGMENT_HEADER_LEN {
            assert_eq!(segment_count(dir.path()), 0, "a segment without a header is removed (cut at {})", cut);
            fs::remove_file(dir.path().join(CURSOR_FILE)).ok();
            continue;
        }

        assert_eq!(journal.pending_records(), complete, "cut at {}", cut);
        append(&mut journal, 100, 40).unwrap();

        let mut expected: Vec<u64> = (1..=complete).collect();
        expected.push(100);
        assert_eq!(drain(&mut journal), expected, "cut at {}", cut);

        drop(journal);
        fs::remove_file(dir.path().join(CURSOR_FILE)).ok();
        for (_, path) in list_segment_files(dir.path()).unwrap() {
            fs::remove_file(path).unwrap();
        }
    }
}

#[test]
fn a_damaged_byte_costs_one_record() {
    let dir = TempDir::new().unwrap();
    let mut settings = config(dir.path());
    settings.segment_size_bytes = 1024 * 1024;
    settings.max_size_bytes = 8 * 1024 * 1024;

    let mut ends = vec![SEGMENT_HEADER_LEN];
    {
        let mut journal = Journal::open(settings.clone()).unwrap();
        for number in 1..=8 {
            append(&mut journal, number, 60).unwrap();
            ends.push(journal.size_bytes());
        }
    }

    let (_, segment) = list_segment_files(dir.path()).unwrap().remove(0);
    let original = fs::read(&segment).unwrap();

    for position in (SEGMENT_HEADER_LEN as usize)..original.len() {
        let mut damaged = original.clone();
        damaged[position] ^= 0x5a;
        fs::write(&segment, &damaged).unwrap();
        fs::remove_file(dir.path().join(CURSOR_FILE)).ok();

        let hit = ends.windows(2).position(|w| (w[0]..w[1]).contains(&(position as u64))).unwrap() as u64 + 1;

        let mut journal = Journal::open(settings.clone()).unwrap();
        let expected: Vec<u64> = (1..=8).filter(|number| *number != hit).collect();
        assert_eq!(drain(&mut journal), expected, "byte {} belongs to record {}", position, hit);
        assert_eq!(journal.counters().damaged_records + (hit == 8) as u64, 1, "byte {}", position);

        drop(journal);
        for (_, path) in list_segment_files(dir.path()).unwrap() {
            fs::remove_file(path).unwrap();
        }
        fs::write(&segment, &original).unwrap();
    }
}

#[test]
fn random_garbage_never_breaks_opening_or_reading() {
    let dir = TempDir::new().unwrap();

    {
        let mut journal = Journal::open(config(dir.path())).unwrap();
        for number in 1..=60 {
            append(&mut journal, number, 300).unwrap();
        }
    }

    let segments = list_segment_files(dir.path()).unwrap();
    let originals: Vec<Vec<u8>> = segments.iter().map(|(_, path)| fs::read(path).unwrap()).collect();

    let mut state: u64 = 0x9e3779b97f4a7c15;
    let mut next = move || {
        state ^= state << 13;
        state ^= state >> 7;
        state ^= state << 17;
        state
    };

    for _ in 0..300 {
        for ((_, path), original) in segments.iter().zip(&originals) {
            let mut bytes = original.clone();
            for _ in 0..(next() % 6) {
                let position = (next() as usize) % bytes.len();
                let length = ((next() as usize) % 64).min(bytes.len() - position);
                for byte in &mut bytes[position..position + length] {
                    *byte = next() as u8;
                }
            }
            if next() % 4 == 0 {
                let keep = (next() as usize) % (bytes.len() + 1);
                bytes.truncate(keep);
            }
            fs::write(path, bytes).unwrap();
        }
        fs::remove_file(dir.path().join(CURSOR_FILE)).ok();

        let mut journal = Journal::open(config(dir.path())).unwrap();
        let delivered = drain(&mut journal);
        assert!(delivered.windows(2).all(|pair| pair[0] < pair[1]), "order is kept: {:?}", delivered);
        append(&mut journal, 1000, 300).unwrap();
        assert_eq!(drain(&mut journal), vec![1000]);

        drop(journal);
        for (_, path) in list_segment_files(dir.path()).unwrap() {
            fs::remove_file(path).unwrap();
        }
        fs::remove_file(dir.path().join(CURSOR_FILE)).ok();
    }
}

#[test]
fn a_damaged_segment_header_costs_no_record() {
    let dir = TempDir::new().unwrap();

    {
        let mut journal = Journal::open(config(dir.path())).unwrap();
        for number in 1..=30 {
            append(&mut journal, number, 300).unwrap();
        }
    }

    let segments = list_segment_files(dir.path()).unwrap();
    assert!(segments.len() > 2);
    for (_, path) in [&segments[1], segments.last().unwrap()] {
        let file = OpenOptions::new().write(true).open(path).unwrap();
        file.write_all_at(&99u16.to_le_bytes(), 4).unwrap();
    }

    let mut journal = Journal::open(config(dir.path())).unwrap();
    assert_eq!(segment_count(dir.path()), segments.len());

    append(&mut journal, 31, 300).unwrap();
    assert_eq!(drain(&mut journal), (1..=31).collect::<Vec<_>>());
    assert_eq!(journal.counters().damaged_records, 0);
}

#[test]
fn a_segment_that_cannot_be_read_is_not_removed() {
    use std::os::unix::fs::PermissionsExt;

    let dir = TempDir::new().unwrap();

    {
        let mut journal = Journal::open(config(dir.path())).unwrap();
        for number in 1..=30 {
            append(&mut journal, number, 300).unwrap();
        }
    }

    let segments = list_segment_files(dir.path()).unwrap();
    for (_, path) in &segments {
        fs::set_permissions(path, fs::Permissions::from_mode(0o000)).unwrap();
    }

    assert!(Journal::open(config(dir.path())).is_err());
    assert_eq!(segment_count(dir.path()), segments.len());

    for (_, path) in &segments {
        fs::set_permissions(path, fs::Permissions::from_mode(0o640)).unwrap();
    }

    let mut journal = Journal::open(config(dir.path())).unwrap();
    assert_eq!(drain(&mut journal), (1..=30).collect::<Vec<_>>());
}

#[test]
fn intact_bytes_that_cannot_be_at_their_place_are_not_records() {
    let record_with = |seq: u64, number: u64| Record {
        seq,
        id: (number as u128).to_le_bytes(),
        generated_at_ms: 0,
        boot_id: [7; 16],
        boot_clock_ms: 0,
        compression: Compression::None,
        tap_version: "2.0.0-test".to_string(),
        path: "tcp/sessions".to_string(),
        payload: payload_of(number, 100),
    }.encode().unwrap();

    // Behind the newest record: an older one, as stale blocks leave it, and one that is far ahead.
    for (seq, number) in [(2, 2), (4, 4), (5, 5), (900_000, 77), (u64::MAX - 1, 78)] {
        let dir = TempDir::new().unwrap();

        {
            let mut journal = Journal::open(config(dir.path())).unwrap();
            for number in 1..=5 {
                append(&mut journal, number, 100).unwrap();
            }
        }

        let (_, path) = list_segment_files(dir.path()).unwrap().pop().unwrap();
        OpenOptions::new().append(true).open(&path).unwrap().write_all(&record_with(seq, number)).unwrap();

        let mut journal = Journal::open(config(dir.path())).unwrap();
        assert_eq!(journal.stats().next_seq, 6, "after a record with number {}", seq);
        assert_eq!(append(&mut journal, 6, 100).unwrap(), 6);
        assert_eq!(drain(&mut journal), vec![1, 2, 3, 4, 5, 6], "after a record with number {}", seq);
    }

    // In the middle, where reading goes on behind it.
    let dir = TempDir::new().unwrap();
    {
        let mut journal = Journal::open(config(dir.path())).unwrap();
        for number in 1..=3 {
            append(&mut journal, number, 100).unwrap();
        }
    }
    let (_, path) = list_segment_files(dir.path()).unwrap().pop().unwrap();
    OpenOptions::new().append(true).open(&path).unwrap().write_all(&record_with(40_000, 77)).unwrap();
    OpenOptions::new().append(true).open(&path).unwrap().write_all(&record_with(4, 4)).unwrap();

    // The record behind the foreign one is one place further back than a fourth record could be, so it is found.
    let mut journal = Journal::open(config(dir.path())).unwrap();
    assert_eq!(drain(&mut journal), vec![1, 2, 3, 4]);
}

#[test]
fn a_directory_with_the_name_of_a_segment_is_ignored() {
    let dir = TempDir::new().unwrap();
    fs::create_dir(dir.path().join(format!("{:020}.nzj", 5))).unwrap();

    let mut journal = Journal::open(config(dir.path())).unwrap();
    append(&mut journal, 1, 100).unwrap();
    assert_eq!(drain(&mut journal), vec![1]);
}

#[test]
fn a_position_that_cannot_be_written_does_not_stop_delivery() {
    use std::os::unix::fs::PermissionsExt;

    let dir = TempDir::new().unwrap();
    let mut cfg = config(dir.path());
    cfg.cursor_interval_records = 3;

    let mut journal = Journal::open(cfg.clone()).unwrap();
    for number in 1..=30 {
        append(&mut journal, number, 300).unwrap();
    }
    journal.sync_now().unwrap();

    // Nothing can be created or removed in the directory any more, as on a file system that is full or read-only.
    fs::set_permissions(dir.path(), fs::Permissions::from_mode(0o500)).unwrap();

    assert_eq!(drain(&mut journal), (1..=30).collect::<Vec<_>>());
    assert!(journal.is_empty());
    assert!(journal.counters().failed_writes > 0);

    fs::set_permissions(dir.path(), fs::Permissions::from_mode(0o750)).unwrap();
    journal.sync_now().unwrap();
    drop(journal);

    let mut journal = Journal::open(cfg).unwrap();
    assert!(journal.peek().unwrap().is_none(), "the position was written once that was possible again");
    assert_eq!(segment_count(dir.path()), 0);
}

#[test]
fn reports_are_not_given_up_for_free_space_that_removing_them_would_not_make() {
    let dir = TempDir::new().unwrap();
    let mut cfg = config(dir.path());

    {
        let mut journal = Journal::open(cfg.clone()).unwrap();
        for number in 1..=30 {
            append(&mut journal, number, 300).unwrap();
        }
    }

    let segments = segment_count(dir.path());
    assert!(segments > 2);

    // More than the file system has, and more than the journal could give back.
    cfg.min_free_space_bytes = u64::MAX / 4;
    let mut journal = Journal::open(cfg).unwrap();

    assert!(matches!(append(&mut journal, 31, 300), Err(AppendError::NoSpace)));
    assert_eq!(segment_count(dir.path()), segments);
    assert_eq!(journal.counters().overflow_records, 0);
    assert_eq!(drain(&mut journal), (1..=30).collect::<Vec<_>>());
}

#[test]
fn files_that_are_not_segments_are_left_alone() {
    let dir = TempDir::new().unwrap();
    fs::write(dir.path().join("notes.txt"), "keep").unwrap();
    fs::write(dir.path().join("12.nzj"), "keep").unwrap();

    let mut journal = Journal::open(config(dir.path())).unwrap();
    append(&mut journal, 1, 100).unwrap();
    assert_eq!(drain(&mut journal), vec![1]);

    assert_eq!(fs::read_to_string(dir.path().join("notes.txt")).unwrap(), "keep");
    assert_eq!(fs::read_to_string(dir.path().join("12.nzj")).unwrap(), "keep");
}

#[test]
fn a_new_directory_is_closed_to_others_and_an_existing_one_keeps_its_mode() {
    use std::os::unix::fs::PermissionsExt;

    let dir = TempDir::new().unwrap();
    let created = dir.path().join("made/here");

    let mut journal = Journal::open(config(&created)).unwrap();
    append(&mut journal, 1, 100).unwrap();

    assert_eq!(fs::metadata(&created).unwrap().permissions().mode() & 0o777, 0o750);
    let (_, segment) = list_segment_files(&created).unwrap().remove(0);
    assert_eq!(fs::metadata(segment).unwrap().permissions().mode() & 0o027, 0);

    let existing = TempDir::new().unwrap();
    fs::set_permissions(existing.path(), fs::Permissions::from_mode(0o1777)).unwrap();
    Journal::open(config(existing.path())).unwrap();
    assert_eq!(fs::metadata(existing.path()).unwrap().permissions().mode() & 0o7777, 0o1777);
}

#[test]
fn looking_at_a_journal_creates_nothing_in_it() {
    let dir = TempDir::new().unwrap();

    assert!(!inspect::is_locked(dir.path()).unwrap());
    inspect::walk(dir.path(), |_| true).unwrap();
    assert_eq!(fs::read_dir(dir.path()).unwrap().count(), 0);

    let journal = Journal::open(config(dir.path())).unwrap();
    assert!(inspect::is_locked(dir.path()).unwrap());
    drop(journal);
    assert!(!inspect::is_locked(dir.path()).unwrap());
}

#[test]
fn clearing_from_outside_does_not_write_through_links() {
    let dir = TempDir::new().unwrap();
    let victim = TempDir::new().unwrap();
    let target = victim.path().join("victim");
    fs::write(&target, "keep").unwrap();

    {
        let mut journal = Journal::open(config(dir.path())).unwrap();
        for number in 1..=5 {
            append(&mut journal, number, 100).unwrap();
        }
    }

    std::os::unix::fs::symlink(&target, dir.path().join("cursor.tmp")).unwrap();
    assert!(inspect::clear(dir.path()).is_err());
    assert_eq!(fs::read_to_string(&target).unwrap(), "keep");
    fs::remove_file(dir.path().join("cursor.tmp")).unwrap();

    // A link in place of the cursor is replaced, not followed.
    let _ = fs::remove_file(dir.path().join(CURSOR_FILE));
    std::os::unix::fs::symlink(&target, dir.path().join(CURSOR_FILE)).unwrap();
    {
        let mut journal = Journal::open(config(dir.path())).unwrap();
        append(&mut journal, 6, 100).unwrap();
    }
    assert!(matches!(inspect::clear(dir.path()).unwrap(), ClearOutcome::Cleared { .. }));
    assert_eq!(fs::read_to_string(&target).unwrap(), "keep");

    let journal = Journal::open(config(dir.path())).unwrap();
    assert!(journal.is_empty());
    assert!(journal.stats().next_seq > 1, "numbers do not start over after a clear from outside");

    std::os::unix::fs::symlink(&target, dir.path().join(CLEAR_REQUEST_FILE)).unwrap();
    assert!(inspect::clear(dir.path()).is_err());
    assert_eq!(fs::read_to_string(&target).unwrap(), "keep");
}

#[test]
fn only_one_process_owns_a_journal() {
    let dir = TempDir::new().unwrap();
    let journal = Journal::open(config(dir.path())).unwrap();

    assert!(Journal::open(config(dir.path())).is_err());
    assert!(inspect::is_locked(dir.path()).unwrap());

    drop(journal);
    assert!(!inspect::is_locked(dir.path()).unwrap());
    assert!(Journal::open(config(dir.path())).is_ok());
}

#[test]
fn clearing_removes_everything_and_keeps_counting() {
    let dir = TempDir::new().unwrap();
    let mut journal = Journal::open(config(dir.path())).unwrap();

    for number in 1..=30 {
        append(&mut journal, number, 300).unwrap();
    }

    assert_eq!(journal.clear().unwrap(), 30);
    assert!(journal.is_empty());
    assert_eq!(segment_count(dir.path()), 0);

    assert_eq!(append(&mut journal, 31, 100).unwrap(), 31);
    assert_eq!(drain(&mut journal), vec![31]);
}

#[test]
fn inspection_reads_a_journal_that_a_tap_holds() {
    let dir = TempDir::new().unwrap();
    let mut journal = Journal::open(config(dir.path())).unwrap();

    for number in 1..=30 {
        append(&mut journal, number, 300).unwrap();
    }
    for seq in 1..=4 {
        journal.peek().unwrap();
        journal.acknowledge(seq).unwrap();
    }
    journal.sync_now().unwrap();

    let mut seen = Vec::new();
    let report = inspect::walk(dir.path(), |record| {
        seen.push(record.seq);
        true
    }).unwrap();

    assert_eq!(seen, (1..=30).collect::<Vec<u64>>());
    assert_eq!(report.acknowledged_seq, Some(4));
    assert_eq!(report.segments.iter().map(|s| s.records).sum::<u64>(), 30);
    assert!(report.segments.iter().all(|s| s.readable && s.damaged_bytes == 0));

    let mut first_three = Vec::new();
    inspect::walk(dir.path(), |record| {
        first_three.push(record.seq);
        first_three.len() < 3
    }).unwrap();
    assert_eq!(first_three, vec![1, 2, 3]);
}

#[test]
fn clearing_from_outside_asks_a_running_tap_and_acts_itself_without_one() {
    let dir = TempDir::new().unwrap();
    let mut journal = Journal::open(config(dir.path())).unwrap();

    for number in 1..=30 {
        append(&mut journal, number, 300).unwrap();
    }

    assert!(matches!(inspect::clear(dir.path()).unwrap(), ClearOutcome::Requested));
    assert!(inspect::clear_requested(dir.path()));
    assert_eq!(journal.pending_records(), 30, "nothing is removed behind the back of the tap");

    inspect::remove_clear_request(dir.path()).unwrap();
    inspect::remove_clear_request(dir.path()).unwrap();
    assert!(!inspect::clear_requested(dir.path()));

    drop(journal);

    assert!(matches!(inspect::clear(dir.path()).unwrap(), ClearOutcome::Cleared { segments } if segments > 1));
    assert_eq!(segment_count(dir.path()), 0);

    let mut journal = Journal::open(config(dir.path())).unwrap();
    assert!(journal.is_empty());
    assert!(append(&mut journal, 31, 100).unwrap() > 20, "sequence numbers do not start over after a clear");
}

#[test]
fn a_failed_write_does_not_cost_the_records_before_or_after_it() {
    let dir = TempDir::new().unwrap();
    let mut settings = config(dir.path());
    settings.segment_size_bytes = 1024 * 1024;
    settings.max_size_bytes = 8 * 1024 * 1024;
    let mut journal = Journal::open(settings).unwrap();

    append(&mut journal, 1, 100).unwrap();
    append(&mut journal, 2, 100).unwrap();

    // What a write that failed halfway leaves behind.
    let (_, segment) = list_segment_files(dir.path()).unwrap().remove(0);
    OpenOptions::new().append(true).open(&segment).unwrap().write_all(b"NZJR half a record").unwrap();

    append(&mut journal, 3, 100).unwrap();
    drop(journal);

    let mut journal = Journal::open(config(dir.path())).unwrap();
    assert_eq!(drain(&mut journal), vec![1, 2, 3]);
}

#[test]
fn a_tap_that_loses_its_position_sends_no_more_again_than_a_segment_may_hold() {
    let dir = TempDir::new().unwrap();
    let mut cfg = config(dir.path());
    cfg.segment_max_records = 5;

    {
        let mut journal = Journal::open(cfg.clone()).unwrap();
        for number in 1..=23 {
            append(&mut journal, number, 10).unwrap();
        }
        assert_eq!(segment_count(dir.path()), 5);

        for _ in 0..13 {
            let seq = journal.peek().unwrap().unwrap().seq;
            journal.acknowledge(seq).unwrap();
        }
        journal.sync_now().unwrap();
    }

    fs::remove_file(dir.path().join(CURSOR_FILE)).unwrap();

    let mut journal = Journal::open(cfg).unwrap();
    assert_eq!(drain(&mut journal), (11..=23).collect::<Vec<_>>());
}

#[test]
fn only_files_with_the_name_of_a_segment_are_segments() {
    let dir = TempDir::new().unwrap();
    let header = crate::format::segment_header();

    fs::write(dir.path().join("18446744073709551615.nzj"), header).unwrap();
    fs::write(dir.path().join("+0000000000000000100.nzj"), header).unwrap();

    let mut journal = Journal::open(config(dir.path())).unwrap();
    assert_eq!(journal.pending_records(), 0);
    assert_eq!(journal.counters().damaged_records, 0);

    for number in 1..=3 {
        append(&mut journal, number, 100).unwrap();
    }
    assert_eq!(drain(&mut journal), vec![1, 2, 3]);
}

#[test]
fn a_position_or_lock_that_is_not_a_file_is_not_read() {
    use std::os::unix::fs::symlink;

    let dir = TempDir::new().unwrap();
    {
        let mut journal = Journal::open(config(dir.path())).unwrap();
        append(&mut journal, 1, 100).unwrap();
    }

    fs::remove_file(dir.path().join(CURSOR_FILE)).ok();
    symlink("/dev/zero", dir.path().join(CURSOR_FILE)).unwrap();
    assert_eq!(read_cursor(dir.path()), None);

    fs::remove_file(dir.path().join(CURSOR_FILE)).unwrap();
    nix::unistd::mkfifo(&dir.path().join(CURSOR_FILE), nix::sys::stat::Mode::from_bits_truncate(0o640)).unwrap();
    assert_eq!(read_cursor(dir.path()), None);

    fs::remove_file(dir.path().join(LOCK_FILE)).unwrap();
    nix::unistd::mkfifo(&dir.path().join(LOCK_FILE), nix::sys::stat::Mode::from_bits_truncate(0o640)).unwrap();
    assert!(Journal::open(config(dir.path())).is_err());
    assert!(crate::inspect::is_locked(dir.path()).is_err());
}

#[test]
fn records_given_up_for_free_space_are_counted_as_such() {
    let dir = TempDir::new().unwrap();
    let mut cfg = config(dir.path());

    {
        let mut journal = Journal::open(cfg.clone()).unwrap();
        for number in 1..=30 {
            append(&mut journal, number, 300).unwrap();
        }
        assert_eq!(journal.counters().low_space_records, 0);
    }

    // A little more than the file system has: giving up the oldest segment makes the room.
    let stat = nix::sys::statvfs::statvfs(dir.path()).unwrap();
    let free = stat.blocks_available() as u64 * stat.fragment_size() as u64;
    cfg.min_free_space_bytes = free + 1;

    let mut journal = Journal::open(cfg).unwrap();
    append(&mut journal, 31, 300).unwrap();

    let counters = journal.counters();
    assert!(counters.low_space_records > 0);
    assert_eq!(counters.low_space_records, counters.overflow_records);
}
