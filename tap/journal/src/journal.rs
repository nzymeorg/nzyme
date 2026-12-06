use std::collections::VecDeque;
use std::fs::{self, DirBuilder, File, OpenOptions, TryLockError};
use std::io::{self, Read, Write};
use std::os::unix::fs::{DirBuilderExt, MetadataExt, OpenOptionsExt, PermissionsExt};
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};

use nix::fcntl::OFlag;
use nix::sys::statvfs::statvfs;

use crate::format::{self, Compression, Record, SEGMENT_EXTENSION, SEGMENT_HEADER_LEN};

pub const LOCK_FILE: &str = "LOCK";
pub const CURSOR_FILE: &str = "cursor";
pub const CLEAR_REQUEST_FILE: &str = "clear.request";

pub const DEFAULT_SEGMENT_SIZE: u64 = 8 * 1024 * 1024;
pub const MIN_SEGMENTS: u64 = 4;
pub const DEFAULT_MIN_FREE_SPACE: u64 = 256 * 1024 * 1024;

const DIRECTORY_MODE: u32 = 0o750;
pub const FILE_MODE: u32 = 0o640;

// A cursor beyond this was not written by a tap.
const MAX_SEQ: u64 = u64::MAX / 2;
const MAX_CURSOR_FILE_LEN: u64 = 64;

#[derive(Clone, Debug)]
pub struct JournalConfig {
    pub directory: PathBuf,
    pub max_size_bytes: u64,
    pub segment_size_bytes: u64,
    pub min_free_space_bytes: u64,
    pub sync_interval: Duration,
    pub cursor_interval_records: u64,
    /// A tap that loses its cursor sends the delivered records of its oldest segment again. The leader only
    /// recognizes a limited number of them.
    pub segment_max_records: u64,
}

impl JournalConfig {
    pub fn new(directory: PathBuf, max_size_bytes: u64) -> Self {
        Self {
            directory,
            max_size_bytes,
            segment_size_bytes: DEFAULT_SEGMENT_SIZE,
            min_free_space_bytes: DEFAULT_MIN_FREE_SPACE,
            sync_interval: Duration::from_secs(30),
            cursor_interval_records: 500,
            segment_max_records: 1000,
        }
    }
}

pub struct NewRecord<'a> {
    pub id: [u8; 16],
    pub generated_at_ms: i64,
    pub boot_id: [u8; 16],
    pub boot_clock_ms: u64,
    pub compression: Compression,
    pub tap_version: &'a str,
    pub path: &'a str,
    pub payload: &'a [u8],
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Counters {
    pub damaged_records: u64,
    pub damaged_bytes: u64,
    /// Unsent records removed with the oldest segment to make room.
    pub overflow_records: u64,
    /// Those of them that were removed to leave the file system its free space, not for the size of the journal.
    pub low_space_records: u64,
    pub written_bytes: u64,
    /// Times the position could not be written or a file that was sent could not be removed. Delivery goes on from
    /// the position in memory.
    pub failed_writes: u64,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Stats {
    pub size_bytes: u64,
    pub max_size_bytes: u64,
    pub pending_records: u64,
    pub segments: usize,
    pub acknowledged_seq: u64,
    pub next_seq: u64,
}

#[derive(Debug)]
pub enum AppendError {
    /// The record alone is larger than half of what the journal may get.
    TooLarge,
    /// The file system is too full, and removing what the journal holds would not make room.
    NoSpace,
    Io(io::Error),
}

impl std::fmt::Display for AppendError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            AppendError::TooLarge => write!(f, "record is larger than the journal"),
            AppendError::NoSpace => write!(f, "file system is too full"),
            AppendError::Io(e) => write!(f, "{}", e),
        }
    }
}

impl From<io::Error> for AppendError {
    fn from(e: io::Error) -> Self {
        AppendError::Io(e)
    }
}

#[derive(Clone, Copy, Debug)]
struct Segment {
    first_seq: u64,
    size: u64,
}

pub struct Journal {
    config: JournalConfig,
    _lock: File,
    segments: VecDeque<Segment>,
    writer: Option<File>,
    active_is_broken: bool,
    reader: Option<(u64, File)>,
    next_seq: u64,
    acknowledged_seq: u64,
    read_offset: u64,
    last_read_seq: Option<u64>,
    head: Option<(Record, u64)>,
    unsynced_since: Option<Instant>,
    directory_changed: bool,
    cursor_dirty_since: Option<Instant>,
    acknowledged_since_cursor: u64,
    counters: Counters,
}

impl Journal {
    /// Opens the journal and repairs whatever a crash or a failing disk left behind. Only fails if the directory
    /// cannot be used at all or another process holds the journal.
    pub fn open(config: JournalConfig) -> io::Result<Journal> {
        if config.max_size_bytes < config.segment_size_bytes * MIN_SEGMENTS {
            return Err(io::Error::new(io::ErrorKind::InvalidInput, "Journal is too small for its segment size."));
        }

        // Reports hold what the tap saw on the network. A directory that is made here is closed to other users. One
        // that exists is left as it is: it may not be the journal's alone.
        if !config.directory.is_dir() {
            DirBuilder::new().recursive(true).mode(DIRECTORY_MODE).create(&config.directory)?;
            fs::set_permissions(&config.directory, fs::Permissions::from_mode(DIRECTORY_MODE))?;
        }

        let lock = lock_directory(&config.directory)?.ok_or_else(|| io::Error::new(
            io::ErrorKind::WouldBlock, "Journal is in use by another process."
        ))?;

        // Nothing is removed here for being unreadable or damaged: what is intact in it is found when it is read.
        let mut segments: VecDeque<Segment> = VecDeque::new();
        for (first_seq, path) in list_segment_files(&config.directory)? {
            let size = fs::metadata(&path).map_err(|e| with_path(e, &path))?.len();
            segments.push_back(Segment { first_seq, size });
        }

        let counters = Counters::default();
        let cursor = read_cursor(&config.directory);

        let mut journal = Journal {
            config,
            _lock: lock,
            segments,
            writer: None,
            active_is_broken: false,
            reader: None,
            next_seq: 1,
            acknowledged_seq: 0,
            read_offset: SEGMENT_HEADER_LEN,
            last_read_seq: None,
            head: None,
            unsynced_since: None,
            directory_changed: false,
            cursor_dirty_since: None,
            acknowledged_since_cursor: 0,
            counters,
        };

        journal.recover(cursor)?;

        Ok(journal)
    }

    fn recover(&mut self, cursor: Option<u64>) -> io::Result<()> {
        let Some(active) = self.segments.back().copied() else {
            self.acknowledged_seq = cursor.unwrap_or(0);
            self.next_seq = self.acknowledged_seq + 1;
            return Ok(());
        };

        let last_seq = self.repair_tail(active)?;

        let active_path = segment_path(&self.config.directory, active.first_seq);
        let header_is_valid = format::has_valid_segment_header(&File::open(&active_path).map_err(|e| with_path(e, &active_path))?);
        if !header_is_valid {
            if last_seq.is_none() {
                // Holds no record. A crash between creating the file and writing to it leaves this behind.
                self.counters.damaged_bytes += self.segments.back().map(|segment| segment.size).unwrap_or(0);
                self.segments.pop_back();
                fs::remove_file(&active_path)?;
                self.directory_changed = true;
            } else {
                self.active_is_broken = true;
            }
        }

        let Some(first) = self.segments.front().copied() else {
            self.acknowledged_seq = cursor.unwrap_or(active.first_seq.saturating_sub(1));
            self.next_seq = self.acknowledged_seq + 1;
            return Ok(());
        };

        let last_seq = last_seq.unwrap_or(active.first_seq.saturating_sub(1));

        let oldest_possible = first.first_seq.saturating_sub(1);
        self.acknowledged_seq = cursor.unwrap_or(oldest_possible).max(oldest_possible);

        // The cursor can be ahead of the data when the last records never reached the disk.
        self.next_seq = last_seq.max(self.acknowledged_seq) + 1;

        while self.segments.len() > 1 && self.segments[1].first_seq <= self.acknowledged_seq + 1 {
            self.remove_oldest_segment()?;
        }

        if self.acknowledged_seq + 1 >= self.next_seq {
            while !self.segments.is_empty() {
                self.remove_oldest_segment()?;
            }
        }

        Ok(())
    }

    /// Cuts off what a crash left unfinished at the end of the newest segment. Returns the last sequence number in it.
    fn repair_tail(&mut self, active: Segment) -> io::Result<Option<u64>> {
        let path = segment_path(&self.config.directory, active.first_seq);
        let file = OpenOptions::new().read(true).write(true).open(&path).map_err(|e| with_path(e, &path))?;

        let mut offset = SEGMENT_HEADER_LEN;
        let mut last_seq = None;

        while let Some(found) = format::next_record(&file, active.first_seq, offset, active.size, last_seq)? {
            last_seq = Some(found.record.seq);
            offset = found.next_offset;
        }

        if offset < active.size {
            self.counters.damaged_bytes += active.size - offset;
            file.set_len(offset)?;
            file.sync_data()?;
            if let Some(segment) = self.segments.back_mut() {
                segment.size = offset;
            }
        }

        Ok(last_seq)
    }

    pub fn append(&mut self, new: NewRecord) -> Result<u64, AppendError> {
        let record = Record {
            seq: self.next_seq,
            id: new.id,
            generated_at_ms: new.generated_at_ms,
            boot_id: new.boot_id,
            boot_clock_ms: new.boot_clock_ms,
            compression: new.compression,
            tap_version: new.tap_version.to_string(),
            path: new.path.to_string(),
            payload: new.payload.to_vec(),
        };

        let length = record.encoded_len();
        if length + SEGMENT_HEADER_LEN > self.config.max_size_bytes / 2 {
            return Err(AppendError::TooLarge);
        }

        let bytes = record.encode()?;

        let active_is_full = self.segments.back()
            .map(|active| active.size > SEGMENT_HEADER_LEN && (
                active.size + length > self.config.segment_size_bytes
                    || self.next_seq.saturating_sub(active.first_seq) >= self.config.segment_max_records
            ))
            .unwrap_or(true);

        let rolls = active_is_full || self.active_is_broken;

        self.make_room(length + if rolls { SEGMENT_HEADER_LEN } else { 0 })?;

        if rolls {
            self.roll()?;
        }

        if self.writer.is_none() {
            let active = self.segments.back().expect("rolled above");
            self.writer = Some(OpenOptions::new().append(true)
                .open(segment_path(&self.config.directory, active.first_seq))?);
        }

        if let Err(e) = self.writer.as_mut().expect("opened above").write_all(&bytes) {
            self.abandon_active_segment();
            return Err(AppendError::Io(e));
        }

        self.segments.back_mut().expect("rolled above").size += length;
        self.counters.written_bytes += length;
        self.unsynced_since.get_or_insert_with(Instant::now);
        self.next_seq += 1;

        Ok(record.seq)
    }

    /// A failed write can leave part of a record behind. The segment keeps what it has and takes nothing new.
    fn abandon_active_segment(&mut self) {
        self.writer = None;
        self.active_is_broken = true;

        if let Some(active) = self.segments.back_mut() {
            let path = segment_path(&self.config.directory, active.first_seq);
            if let Ok(metadata) = fs::metadata(path) {
                active.size = metadata.len();
            }
        }
    }

    fn roll(&mut self) -> io::Result<()> {
        if let Some(writer) = self.writer.take() {
            // The data of a segment that failed before is as safe as it will get.
            if let Err(e) = writer.sync_data() && !self.active_is_broken {
                return Err(e);
            }
        }

        let path = segment_path(&self.config.directory, self.next_seq);
        let mut file = OpenOptions::new().append(true).create_new(true).mode(FILE_MODE).open(&path)?;
        own_like_directory(&file, &self.config.directory);
        file.write_all(&format::segment_header())?;

        self.segments.push_back(Segment { first_seq: self.next_seq, size: SEGMENT_HEADER_LEN });
        self.writer = Some(file);
        self.active_is_broken = false;
        self.counters.written_bytes += SEGMENT_HEADER_LEN;
        self.directory_changed = true;

        Ok(())
    }

    fn make_room(&mut self, length: u64) -> Result<(), AppendError> {
        while self.size_bytes() + length > self.config.max_size_bytes && self.segments.len() > 1 {
            self.drop_oldest_segment(false)?;
        }

        let needed = self.config.min_free_space_bytes + length;
        let free = self.free_space()?;

        if free < needed {
            // Something else may have filled the file system. Reports are only given up if that makes the room.
            let mut gained = 0;
            let mut removable = 0;
            for segment in self.segments.iter().take(self.segments.len().saturating_sub(1)) {
                if free + gained >= needed {
                    break;
                }
                gained += segment.size;
                removable += 1;
            }

            if free + gained < needed {
                return Err(AppendError::NoSpace);
            }

            for _ in 0..removable {
                self.drop_oldest_segment(true)?;
            }
        }

        Ok(())
    }

    pub fn has_free_space(&self) -> io::Result<bool> {
        Ok(self.free_space()? >= self.config.min_free_space_bytes)
    }

    fn free_space(&self) -> io::Result<u64> {
        let stat = statvfs(&self.config.directory).map_err(io::Error::from)?;
        Ok(stat.blocks_available() as u64 * stat.fragment_size() as u64)
    }

    fn drop_oldest_segment(&mut self, for_free_space: bool) -> io::Result<()> {
        let next_first = self.segments[1].first_seq;
        let unsent = next_first.saturating_sub(1).saturating_sub(self.acknowledged_seq);

        self.remove_oldest_segment()?;

        if unsent > 0 {
            self.counters.overflow_records += unsent;
            if for_free_space {
                self.counters.low_space_records += unsent;
            }
            self.acknowledged_seq = next_first - 1;
            self.mark_cursor_dirty();
        }

        Ok(())
    }

    fn remove_oldest_segment(&mut self) -> io::Result<()> {
        let Some(oldest) = self.segments.pop_front() else {
            return Ok(());
        };

        if self.segments.is_empty() {
            self.writer = None;
        }

        self.reader = None;
        self.head = None;
        self.read_offset = SEGMENT_HEADER_LEN;
        self.last_read_seq = None;
        self.directory_changed = true;

        fs::remove_file(segment_path(&self.config.directory, oldest.first_seq))
    }

    // For a segment that was sent or read to its end. If its file cannot be removed now, the next start removes it.
    fn discard_oldest_segment(&mut self) {
        if self.remove_oldest_segment().is_err() {
            self.counters.failed_writes += 1;
        }
    }

    pub fn peek(&mut self) -> io::Result<Option<&Record>> {
        if self.head.is_none() {
            self.head = self.read_head()?;
        }

        Ok(self.head.as_ref().map(|(record, _)| record))
    }

    fn read_head(&mut self) -> io::Result<Option<(Record, u64)>> {
        loop {
            let Some(segment) = self.segments.front().copied() else {
                return Ok(None);
            };

            let is_active = self.segments.len() == 1;

            if self.read_offset >= segment.size {
                if is_active {
                    // Records that were written and cannot be read back are gone for good.
                    if self.acknowledged_seq + 1 < self.next_seq {
                        self.counters.damaged_records += self.next_seq - 1 - self.acknowledged_seq;
                        self.acknowledged_seq = self.next_seq - 1;
                        self.mark_cursor_dirty();
                    }
                    return Ok(None);
                }

                self.discard_oldest_segment();
                continue;
            }

            if self.reader.as_ref().map(|(first_seq, _)| *first_seq) != Some(segment.first_seq) {
                let path = segment_path(&self.config.directory, segment.first_seq);
                let file = File::open(&path).map_err(|e| with_path(e, &path))?;
                self.reader = Some((segment.first_seq, file));
            }
            let file = &self.reader.as_ref().expect("opened above").1;

            let Some(found) = format::next_record(file, segment.first_seq, self.read_offset, segment.size, self.last_read_seq)? else {
                self.counters.damaged_bytes += segment.size - self.read_offset;
                self.read_offset = segment.size;
                continue;
            };

            self.counters.damaged_bytes += found.offset - self.read_offset;

            if found.record.seq <= self.acknowledged_seq {
                self.read_offset = found.next_offset;
                self.last_read_seq = Some(found.record.seq);
                continue;
            }

            if found.record.seq > self.acknowledged_seq + 1 {
                self.counters.damaged_records += found.record.seq - self.acknowledged_seq - 1;
                self.acknowledged_seq = found.record.seq - 1;
                self.mark_cursor_dirty();
            }

            self.read_offset = found.offset;

            return Ok(Some((found.record, found.next_offset)));
        }
    }

    pub fn peek_behind(&mut self, count: usize) -> io::Result<Vec<Record>> {
        let mut records = Vec::new();
        if self.peek()?.is_none() {
            return Ok(records);
        }

        let (head_seq, head_end) = self.head.as_ref().map(|(record, end)| (record.seq, *end)).expect("peeked above");

        for (index, segment) in self.segments.iter().enumerate() {
            let (mut offset, mut previous) = if index == 0 { (head_end, Some(head_seq)) } else { (SEGMENT_HEADER_LEN, None) };

            let path = segment_path(&self.config.directory, segment.first_seq);
            let file = File::open(&path).map_err(|e| with_path(e, &path))?;

            while records.len() < count {
                let Some(found) = format::next_record(&file, segment.first_seq, offset, segment.size, previous)? else {
                    break;
                };

                offset = found.next_offset;
                previous = Some(found.record.seq);
                records.push(found.record);
            }

            if records.len() >= count {
                break;
            }
        }

        Ok(records)
    }

    /// Marks the oldest record as done. Does nothing if `seq` is not the oldest record any more.
    pub fn acknowledge(&mut self, seq: u64) -> io::Result<()> {
        let is_head = self.peek()?.map(|record| record.seq) == Some(seq);
        if !is_head {
            return Ok(());
        }

        let (_, next_offset) = self.head.take().expect("peeked above");
        self.acknowledged_seq = seq;
        self.read_offset = next_offset;
        self.last_read_seq = Some(seq);
        self.acknowledged_since_cursor += 1;
        self.mark_cursor_dirty();

        /*
         * Nothing below fails the acknowledgement. On a file system that is full or read-only the position cannot be
         * written, and a journal that gave up on that would start again from the position on disk and send the same
         * reports over and over.
         */
        if self.acknowledged_seq + 1 == self.next_seq {
            // Nothing is left to send: the files can go, and with them the need to keep a cursor current.
            while !self.segments.is_empty() {
                self.discard_oldest_segment();
            }
            self.try_write_cursor();
        } else if self.acknowledged_since_cursor >= self.config.cursor_interval_records {
            self.try_write_cursor();
        }

        Ok(())
    }

    pub fn sync(&mut self) -> io::Result<()> {
        self.sync_due(self.config.sync_interval)
    }

    pub fn sync_now(&mut self) -> io::Result<()> {
        self.sync_due(Duration::ZERO)
    }

    fn sync_due(&mut self, interval: Duration) -> io::Result<()> {
        if self.unsynced_since.is_some_and(|since| since.elapsed() >= interval) {
            if let Some(writer) = &self.writer {
                writer.sync_data()?;
            }
            self.unsynced_since = None;

            if self.directory_changed {
                File::open(&self.config.directory)?.sync_all()?;
                self.directory_changed = false;
            }
        }

        if self.cursor_dirty_since.is_some_and(|since| since.elapsed() >= interval) {
            self.try_write_cursor();
        }

        Ok(())
    }

    fn mark_cursor_dirty(&mut self) {
        self.cursor_dirty_since.get_or_insert_with(Instant::now);
    }

    fn write_cursor(&mut self) -> io::Result<()> {
        write_cursor_file(&self.config.directory, self.acknowledged_seq)?;

        self.cursor_dirty_since = None;
        self.acknowledged_since_cursor = 0;

        Ok(())
    }

    // Tried again when the next write is due.
    fn try_write_cursor(&mut self) {
        if self.write_cursor().is_err() {
            self.counters.failed_writes += 1;
            self.cursor_dirty_since = Some(Instant::now());
            self.acknowledged_since_cursor = 0;
        }
    }

    pub fn clear(&mut self) -> io::Result<u64> {
        let pending = self.pending_records();

        while !self.segments.is_empty() {
            self.remove_oldest_segment()?;
        }

        self.acknowledged_seq = self.next_seq - 1;
        self.unsynced_since = None;
        self.write_cursor()?;

        Ok(pending)
    }

    pub fn is_empty(&self) -> bool {
        self.pending_records() == 0
    }

    pub fn pending_records(&self) -> u64 {
        (self.next_seq - 1).saturating_sub(self.acknowledged_seq)
    }

    pub fn size_bytes(&self) -> u64 {
        self.segments.iter().map(|segment| segment.size).sum()
    }

    pub fn counters(&self) -> Counters {
        self.counters
    }

    pub fn stats(&self) -> Stats {
        Stats {
            size_bytes: self.size_bytes(),
            max_size_bytes: self.config.max_size_bytes,
            pending_records: self.pending_records(),
            segments: self.segments.len(),
            acknowledged_seq: self.acknowledged_seq,
            next_seq: self.next_seq,
        }
    }

    pub fn directory(&self) -> &Path {
        &self.config.directory
    }
}

pub fn segment_path(directory: &Path, first_seq: u64) -> PathBuf {
    directory.join(format!("{:020}.{}", first_seq, SEGMENT_EXTENSION))
}

pub fn list_segment_files(directory: &Path) -> io::Result<Vec<(u64, PathBuf)>> {
    let mut segments = Vec::new();

    for entry in fs::read_dir(directory)? {
        let entry = entry?;
        let path = entry.path();

        // Regular files only: no directory with such a name, and no link to a file somewhere else.
        if path.extension().and_then(|e| e.to_str()) != Some(SEGMENT_EXTENSION) || !entry.file_type()?.is_file() {
            continue;
        }

        let first_seq = path.file_stem()
            .and_then(|stem| stem.to_str())
            .filter(|stem| stem.len() == 20 && stem.bytes().all(|b| b.is_ascii_digit()))
            .and_then(|stem| stem.parse::<u64>().ok())
            .filter(|seq| *seq < MAX_SEQ);

        if let Some(first_seq) = first_seq {
            segments.push((first_seq, path));
        }
    }

    segments.sort();

    Ok(segments)
}

/// The cursor carries a checksum: a wrong number in it would pass for "all of this was delivered".
pub fn read_cursor(directory: &Path) -> Option<u64> {
    let file = open_regular(OpenOptions::new().read(true), &directory.join(CURSOR_FILE)).ok()?;

    let mut text = String::new();
    file.take(MAX_CURSOR_FILE_LEN + 1).read_to_string(&mut text).ok()?;
    if text.len() as u64 > MAX_CURSOR_FILE_LEN {
        return None;
    }

    let mut parts = text.split_whitespace();
    let seq = parts.next()?;
    let checksum = u32::from_str_radix(parts.next()?, 16).ok()?;

    if parts.next().is_some() || crc32fast::hash(seq.as_bytes()) != checksum {
        return None;
    }

    seq.parse().ok().filter(|seq| *seq < MAX_SEQ)
}

pub fn write_cursor_file(directory: &Path, seq: u64) -> io::Result<()> {
    let temporary = directory.join(format!("{}.tmp", CURSOR_FILE));
    let number = seq.to_string();

    let mut file = open_regular(OpenOptions::new().write(true).create(true).truncate(true).mode(FILE_MODE), &temporary)?;
    own_like_directory(&file, directory);
    file.write_all(format!("{} {:08x}\n", number, crc32fast::hash(number.as_bytes())).as_bytes())?;
    file.sync_data()?;
    fs::rename(&temporary, directory.join(CURSOR_FILE))?;
    File::open(directory)?.sync_all()
}

/// Takes the lock that a running tap holds on its journal. `None` means another process has it.
pub fn lock_directory(directory: &Path) -> io::Result<Option<File>> {
    let file = open_regular(
        OpenOptions::new().write(true).create(true).truncate(false).mode(FILE_MODE), &directory.join(LOCK_FILE)
    )?;
    own_like_directory(&file, directory);

    match file.try_lock() {
        Ok(()) => Ok(Some(file)),
        Err(TryLockError::WouldBlock) => Ok(None),
        Err(TryLockError::Error(e)) => Err(e),
    }
}

pub enum ExistingLock {
    /// No process holds the journal. It stays locked for as long as the file is kept.
    Taken(File),
    Held,
    /// No tap ever used this directory.
    Missing,
}

/// The same lock, for a process that must not create anything in the directory. Reading the file is enough for it.
pub fn lock_existing(directory: &Path) -> io::Result<ExistingLock> {
    let file = match open_regular(OpenOptions::new().read(true), &directory.join(LOCK_FILE)) {
        Ok(file) => file,
        Err(e) if e.kind() == io::ErrorKind::NotFound => return Ok(ExistingLock::Missing),
        Err(e) => return Err(e),
    };

    match file.try_lock() {
        Ok(()) => Ok(ExistingLock::Taken(file)),
        Err(TryLockError::WouldBlock) => Ok(ExistingLock::Held),
        Err(TryLockError::Error(e)) => Err(e),
    }
}

/// Never through a link and never something that is not a file: the directory can be written by the user of the tap,
/// and these files are also opened by root. A pipe in their place would block, a device would never end.
pub fn open_regular(options: &mut OpenOptions, path: &Path) -> io::Result<File> {
    let file = options.custom_flags((OFlag::O_NOFOLLOW | OFlag::O_NONBLOCK).bits()).open(path)?;

    if !file.metadata()?.is_file() {
        return Err(io::Error::new(io::ErrorKind::InvalidInput, format!("{} is not a regular file", path.display())));
    }

    Ok(file)
}

/// A file that root creates in the journal of a tap belongs to the user of the tap, which could not use it otherwise.
pub fn own_like_directory(file: &File, directory: &Path) {
    let (Ok(directory), Ok(own)) = (fs::metadata(directory), file.metadata()) else {
        return;
    };

    if directory.uid() != own.uid() || directory.gid() != own.gid() {
        let _ = std::os::unix::fs::fchown(file, Some(directory.uid()), Some(directory.gid()));
    }
}

fn with_path(e: io::Error, path: &Path) -> io::Error {
    io::Error::new(e.kind(), format!("{}: {}", path.display(), e))
}
