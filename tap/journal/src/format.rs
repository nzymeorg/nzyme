use std::fs::File;
use std::io;
use std::os::unix::fs::FileExt;

pub const SEGMENT_MAGIC: [u8; 4] = *b"NZJS";
pub const RECORD_MAGIC: [u8; 4] = *b"NZJR";
pub const FORMAT_VERSION: u16 = 1;
pub const SEGMENT_HEADER_LEN: u64 = 8;
pub const SEGMENT_EXTENSION: &str = "nzj";

const RECORD_PREFIX_LEN: usize = 10;
const RECORD_FIXED_HEADER_LEN: usize = 57;
const CRC_LEN: usize = 4;
const MAX_HEADER_LEN: usize = RECORD_FIXED_HEADER_LEN + 2 + 2 * u8::MAX as usize;
pub const MAX_PAYLOAD_LEN: usize = 128 * 1024 * 1024;

pub const MIN_RECORD_LEN: u64 = (RECORD_PREFIX_LEN + RECORD_FIXED_HEADER_LEN + 2 + CRC_LEN) as u64;

const RESYNC_CHUNK: usize = 64 * 1024;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Compression {
    None,
    Gzip,
}

impl Compression {
    fn to_byte(self) -> u8 {
        match self {
            Compression::None => 0,
            Compression::Gzip => 1,
        }
    }

    fn from_byte(byte: u8) -> Option<Self> {
        match byte {
            0 => Some(Compression::None),
            1 => Some(Compression::Gzip),
            _ => None,
        }
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Record {
    pub seq: u64,
    pub id: [u8; 16],
    pub generated_at_ms: i64,
    /// Boot the report was built in. The boot clock is only comparable within the same boot.
    pub boot_id: [u8; 16],
    pub boot_clock_ms: u64,
    pub compression: Compression,
    pub tap_version: String,
    pub path: String,
    pub payload: Vec<u8>,
}

impl Record {
    pub fn encode(&self) -> io::Result<Vec<u8>> {
        if self.tap_version.len() > u8::MAX as usize || self.path.len() > u8::MAX as usize {
            return Err(io::Error::new(io::ErrorKind::InvalidInput, "Record version or path is too long."));
        }

        if self.payload.len() > MAX_PAYLOAD_LEN {
            return Err(io::Error::new(io::ErrorKind::InvalidInput, "Record payload is too large."));
        }

        let header_len = RECORD_FIXED_HEADER_LEN + 2 + self.tap_version.len() + self.path.len();
        let mut out = Vec::with_capacity(RECORD_PREFIX_LEN + header_len + self.payload.len() + CRC_LEN);

        out.extend_from_slice(&RECORD_MAGIC);
        out.extend_from_slice(&(header_len as u16).to_le_bytes());
        out.extend_from_slice(&(self.payload.len() as u32).to_le_bytes());

        out.extend_from_slice(&self.seq.to_le_bytes());
        out.extend_from_slice(&self.id);
        out.extend_from_slice(&self.generated_at_ms.to_le_bytes());
        out.extend_from_slice(&self.boot_id);
        out.extend_from_slice(&self.boot_clock_ms.to_le_bytes());
        out.push(self.compression.to_byte());
        out.push(self.tap_version.len() as u8);
        out.extend_from_slice(self.tap_version.as_bytes());
        out.push(self.path.len() as u8);
        out.extend_from_slice(self.path.as_bytes());

        out.extend_from_slice(&self.payload);

        let crc = crc32fast::hash(&out);
        out.extend_from_slice(&crc.to_le_bytes());

        Ok(out)
    }

    pub fn encoded_len(&self) -> u64 {
        (RECORD_PREFIX_LEN + RECORD_FIXED_HEADER_LEN + 2 + self.tap_version.len() + self.path.len()
            + self.payload.len() + CRC_LEN) as u64
    }
}

pub fn segment_header() -> [u8; SEGMENT_HEADER_LEN as usize] {
    let mut header = [0u8; SEGMENT_HEADER_LEN as usize];
    header[..4].copy_from_slice(&SEGMENT_MAGIC);
    header[4..6].copy_from_slice(&FORMAT_VERSION.to_le_bytes());
    header
}

pub fn has_valid_segment_header(file: &File) -> bool {
    let mut header = [0u8; SEGMENT_HEADER_LEN as usize];
    if file.read_exact_at(&mut header, 0).is_err() {
        return false;
    }

    header[..4] == SEGMENT_MAGIC && header[4..6] == FORMAT_VERSION.to_le_bytes()
}

pub enum ReadOutcome {
    Record { record: Record, next_offset: u64 },
    End,
    Damaged,
}

pub fn read_record(file: &File, offset: u64, end: u64) -> io::Result<ReadOutcome> {
    if offset >= end {
        return Ok(ReadOutcome::End);
    }

    let available = end - offset;
    if available < (RECORD_PREFIX_LEN + RECORD_FIXED_HEADER_LEN + 2 + CRC_LEN) as u64 {
        return Ok(ReadOutcome::Damaged);
    }

    let mut prefix = [0u8; RECORD_PREFIX_LEN];
    file.read_exact_at(&mut prefix, offset)?;

    if prefix[..4] != RECORD_MAGIC {
        return Ok(ReadOutcome::Damaged);
    }

    let header_len = u16::from_le_bytes([prefix[4], prefix[5]]) as usize;
    let payload_len = u32::from_le_bytes([prefix[6], prefix[7], prefix[8], prefix[9]]) as usize;

    if !(RECORD_FIXED_HEADER_LEN + 2..=MAX_HEADER_LEN).contains(&header_len) || payload_len > MAX_PAYLOAD_LEN {
        return Ok(ReadOutcome::Damaged);
    }

    let total = RECORD_PREFIX_LEN + header_len + payload_len + CRC_LEN;
    if total as u64 > available {
        return Ok(ReadOutcome::Damaged);
    }

    let mut buffer = vec![0u8; total];
    file.read_exact_at(&mut buffer, offset)?;

    let body_len = total - CRC_LEN;
    let stored_crc = u32::from_le_bytes([buffer[body_len], buffer[body_len + 1], buffer[body_len + 2], buffer[body_len + 3]]);
    if crc32fast::hash(&buffer[..body_len]) != stored_crc {
        return Ok(ReadOutcome::Damaged);
    }

    match parse_header(&buffer[RECORD_PREFIX_LEN..RECORD_PREFIX_LEN + header_len]) {
        Some(mut record) => {
            record.payload = buffer[RECORD_PREFIX_LEN + header_len..body_len].to_vec();
            Ok(ReadOutcome::Record { record, next_offset: offset + total as u64 })
        }
        None => Ok(ReadOutcome::Damaged),
    }
}

fn parse_header(header: &[u8]) -> Option<Record> {
    let seq = u64::from_le_bytes(header.get(0..8)?.try_into().ok()?);
    let id: [u8; 16] = header.get(8..24)?.try_into().ok()?;
    let generated_at_ms = i64::from_le_bytes(header.get(24..32)?.try_into().ok()?);
    let boot_id: [u8; 16] = header.get(32..48)?.try_into().ok()?;
    let boot_clock_ms = u64::from_le_bytes(header.get(48..56)?.try_into().ok()?);
    let compression = Compression::from_byte(*header.get(56)?)?;

    let version_len = *header.get(57)? as usize;
    let version_end = 58 + version_len;
    let tap_version = String::from_utf8(header.get(58..version_end)?.to_vec()).ok()?;

    let path_len = *header.get(version_end)? as usize;
    let path_end = version_end + 1 + path_len;
    let path = String::from_utf8(header.get(version_end + 1..path_end)?.to_vec()).ok()?;

    if path_end != header.len() {
        return None;
    }

    Some(Record { seq, id, generated_at_ms, boot_id, boot_clock_ms, compression, tap_version, path, payload: Vec::new() })
}

/// Whether a record with this sequence number can be at this place of the segment that starts with `first_seq`.
/// A segment holds consecutive numbers: a record cannot be ahead of the bytes in front of it, nor behind the record
/// that was read before it. This tells a record from stale or foreign bytes that happen to be intact.
pub fn is_plausible(first_seq: u64, offset: u64, previous: Option<u64>, seq: u64) -> bool {
    let most = first_seq.saturating_add(offset.saturating_sub(SEGMENT_HEADER_LEN) / MIN_RECORD_LEN);

    seq >= first_seq && seq <= most && previous.is_none_or(|previous| seq > previous)
}

pub struct Found {
    pub record: Record,
    pub offset: u64,
    pub next_offset: u64,
}

pub fn next_record(file: &File, first_seq: u64, mut offset: u64, end: u64, previous: Option<u64>) -> io::Result<Option<Found>> {
    loop {
        match read_record(file, offset, end)? {
            ReadOutcome::Record { record, next_offset } if is_plausible(first_seq, offset, previous, record.seq) => {
                return Ok(Some(Found { record, offset, next_offset }));
            }
            ReadOutcome::End => return Ok(None),
            _ => match find_next_record(file, offset, end, &|at, seq| is_plausible(first_seq, at, previous, seq))? {
                Some(next) => offset = next,
                None => return Ok(None),
            },
        }
    }
}

fn peek_seq(file: &File, offset: u64, end: u64) -> io::Result<Option<u64>> {
    if end.saturating_sub(offset) < MIN_RECORD_LEN {
        return Ok(None);
    }

    let mut start = [0u8; RECORD_PREFIX_LEN + 8];
    file.read_exact_at(&mut start, offset)?;

    let header_len = u16::from_le_bytes([start[4], start[5]]) as usize;
    let payload_len = u32::from_le_bytes([start[6], start[7], start[8], start[9]]) as usize;

    if start[..4] != RECORD_MAGIC || !(RECORD_FIXED_HEADER_LEN + 2..=MAX_HEADER_LEN).contains(&header_len)
        || payload_len > MAX_PAYLOAD_LEN
        || (RECORD_PREFIX_LEN + header_len + payload_len + CRC_LEN) as u64 > end - offset {
        return Ok(None);
    }

    Ok(Some(u64::from_le_bytes(start[RECORD_PREFIX_LEN..].try_into().expect("eight bytes"))))
}

/// Finds the next intact record that starts after `offset`, for reading on behind a damaged part. `accept` is asked
/// with the place and the sequence number of a candidate before its payload is read.
pub fn find_next_record(file: &File, offset: u64, end: u64, accept: &dyn Fn(u64, u64) -> bool) -> io::Result<Option<u64>> {
    let mut position = offset + 1;

    while position < end {
        let length = RESYNC_CHUNK.min((end - position) as usize);
        let mut chunk = vec![0u8; length];
        file.read_exact_at(&mut chunk, position)?;

        let mut search_from = 0;
        while let Some(found) = find_magic(&chunk[search_from..]) {
            let candidate = position + (search_from + found) as u64;
            if peek_seq(file, candidate, end)?.is_some_and(|seq| accept(candidate, seq))
                && let ReadOutcome::Record { .. } = read_record(file, candidate, end)? {
                return Ok(Some(candidate));
            }
            search_from += found + 1;
        }

        if length < RECORD_MAGIC.len() {
            break;
        }

        // A magic number can straddle two chunks.
        position += (length - (RECORD_MAGIC.len() - 1)) as u64;
    }

    Ok(None)
}

fn find_magic(haystack: &[u8]) -> Option<usize> {
    haystack.windows(RECORD_MAGIC.len()).position(|window| window == RECORD_MAGIC)
}
