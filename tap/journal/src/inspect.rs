use std::fs::{self, File, OpenOptions};
use std::io;
use std::os::unix::fs::OpenOptionsExt;
use std::path::Path;

use crate::format::{self, Record, SEGMENT_HEADER_LEN};
use crate::journal::{
    list_segment_files, lock_existing, open_regular, own_like_directory, read_cursor, write_cursor_file, ExistingLock,
    CLEAR_REQUEST_FILE, FILE_MODE
};

#[derive(Clone, Debug)]
pub struct SegmentReport {
    pub first_seq: u64,
    pub size_bytes: u64,
    pub records: u64,
    pub damaged_bytes: u64,
    pub readable: bool,
}

#[derive(Clone, Debug)]
pub struct WalkReport {
    pub segments: Vec<SegmentReport>,
    pub acknowledged_seq: Option<u64>,
}

/// Reads every intact record of a journal in order, without taking its lock and without changing it. A tap that is
/// writing at the same time only makes the last record look damaged.
pub fn walk(directory: &Path, mut visit: impl FnMut(&Record) -> bool) -> io::Result<WalkReport> {
    let mut segments = Vec::new();
    let mut stopped = false;

    for (first_seq, path) in list_segment_files(directory)? {
        // A running tap removes segments it has sent.
        let (size, file) = match fs::metadata(&path).and_then(|metadata| Ok((metadata.len(), File::open(&path)?))) {
            Ok(opened) => opened,
            Err(e) if e.kind() == io::ErrorKind::NotFound => continue,
            Err(e) => return Err(e),
        };

        let mut report = SegmentReport {
            first_seq, size_bytes: size, records: 0, damaged_bytes: 0,
            readable: format::has_valid_segment_header(&file)
        };

        let mut offset = SEGMENT_HEADER_LEN;
        let mut previous = None;
        while !stopped {
            let Some(found) = format::next_record(&file, first_seq, offset, size, previous)? else {
                report.damaged_bytes += size.saturating_sub(offset);
                break;
            };

            report.damaged_bytes += found.offset - offset;
            report.records += 1;
            offset = found.next_offset;
            previous = Some(found.record.seq);
            stopped = !visit(&found.record);
        }

        if !report.readable {
            report.damaged_bytes += SEGMENT_HEADER_LEN.min(size);
        }

        segments.push(report);
    }

    Ok(WalkReport { segments, acknowledged_seq: read_cursor(directory) })
}

pub enum ClearOutcome {
    Cleared { segments: usize },
    Requested,
}

pub fn clear(directory: &Path) -> io::Result<ClearOutcome> {
    let _lock = match lock_existing(directory)? {
        ExistingLock::Held => {
            let request = open_regular(
                OpenOptions::new().write(true).create(true).truncate(true).mode(FILE_MODE),
                &directory.join(CLEAR_REQUEST_FILE)
            )?;
            own_like_directory(&request, directory);
            return Ok(ClearOutcome::Requested);
        }
        ExistingLock::Taken(lock) => Some(lock),
        ExistingLock::Missing => None,
    };

    // The tap continues behind the cursor, which keeps sequence numbers from repeating.
    let mut highest = read_cursor(directory);
    walk(directory, |record| {
        highest = Some(highest.map_or(record.seq, |highest| highest.max(record.seq)));
        true
    })?;

    let segments = list_segment_files(directory)?;
    for (_, path) in &segments {
        fs::remove_file(path)?;
    }

    if let Some(highest) = highest {
        write_cursor_file(directory, highest)?;
    }

    remove_clear_request(directory)?;

    Ok(ClearOutcome::Cleared { segments: segments.len() })
}

/// Whether a tap holds the journal. Changes nothing in the directory.
pub fn is_locked(directory: &Path) -> io::Result<bool> {
    Ok(matches!(lock_existing(directory)?, ExistingLock::Held))
}

pub fn clear_requested(directory: &Path) -> bool {
    directory.join(CLEAR_REQUEST_FILE).exists()
}

pub fn remove_clear_request(directory: &Path) -> io::Result<()> {
    match fs::remove_file(directory.join(CLEAR_REQUEST_FILE)) {
        Err(e) if e.kind() != io::ErrorKind::NotFound => Err(e),
        _ => Ok(()),
    }
}
