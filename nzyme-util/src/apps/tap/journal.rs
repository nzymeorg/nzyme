use std::collections::BTreeMap;
use std::io::{self, IsTerminal, Read, Write};
use std::path::{Path, PathBuf};
use std::process::exit;
use std::sync::atomic::{AtomicBool, Ordering};

use flate2::read::GzDecoder;
use nzyme_tap_journal::inspect::{self, ClearOutcome, WalkReport};
use nzyme_tap_journal::{Compression, Record};
use serde::Deserialize;
use serde_json::{json, Value};

use crate::apps::api::{print_json, BOLD, FG_RED, FG_YELLOW, RESET};
use crate::apps::api::search_app::clean;
use crate::arguments::{TapJournalCommand, TapJournalSubcommand};
use crate::exit_codes::{EX_CONFIG, EX_DATAERR, EX_IOERR, EX_PERMISSION_DENIED, EX_USAGE};

// A report that expands to more than this is not one a node takes. Showing one takes many times its size in memory.
const MAX_SHOWN_REPORT_BYTES: u64 = 64 * 1024 * 1024;

static AS_JSON: AtomicBool = AtomicBool::new(false);

struct Style {
    bold: &'static str,
    yellow: &'static str,
    red: &'static str,
    reset: &'static str,
}

fn style() -> Style {
    if io::stdout().is_terminal() && io::stderr().is_terminal() && std::env::var_os("NO_COLOR").is_none() {
        Style { bold: BOLD, yellow: FG_YELLOW, red: FG_RED, reset: RESET }
    } else {
        Style { bold: "", yellow: "", red: "", reset: "" }
    }
}

// Paths and versions are read from the journal files. They are not trusted to be printable.
fn printable(text: &str) -> String {
    clean(text)
}

// Reports hold text from the network. Characters that act on a terminal are written the way JSON spells them, which
// changes nothing for whoever parses the output.
fn terminal_safe(json: &str) -> String {
    let mut safe = String::with_capacity(json.len());

    for c in json.chars() {
        match c {
            '\u{7F}'..='\u{9F}' | '\u{061C}' | '\u{200B}'..='\u{200F}' | '\u{202A}'..='\u{202E}'
            | '\u{2066}'..='\u{2069}' | '\u{FEFF}' => safe.push_str(&format!("\\u{:04x}", c as u32)),
            c => safe.push(c),
        }
    }

    safe
}

fn plural(count: u64, one: &str, many: &str) -> String {
    format!("{} {}", format_count(count as i64), if count == 1 { one } else { many })
}
use crate::tools::{format_age_seconds, format_bytes, format_count, format_iso8601_utc, now_unix};

#[derive(Deserialize)]
struct TapConfiguration {
    journal: TapJournalConfiguration,
}

#[derive(Deserialize)]
struct TapJournalConfiguration {
    directory: String,
    max_size_bytes: Option<u64>,
}

struct Target {
    directory: PathBuf,
    max_size_bytes: Option<u64>,
}

#[derive(Default)]
struct PathSummary {
    reports: u64,
    bytes: u64,
}

#[derive(Default)]
pub struct Summary {
    pub waiting: u64,
    pub waiting_bytes: u64,
    pub delivered_on_disk: u64,
    pub oldest_ms: Option<i64>,
    pub newest_ms: Option<i64>,
    paths: BTreeMap<String, PathSummary>,
}

pub fn run(command: TapJournalCommand) {
    AS_JSON.store(command.json, Ordering::Relaxed);

    let target = resolve_target(&command);

    match command.command {
        TapJournalSubcommand::Status => status(&target, command.json),
        TapJournalSubcommand::List { path, limit, all } => list(&target, path, limit, all, command.json),
        TapJournalSubcommand::Show { seq } => show(&target, seq),
        TapJournalSubcommand::Verify => verify(&target, command.json),
        TapJournalSubcommand::Clear { yes } => clear(&target, yes, command.json),
    }
}

fn resolve_target(command: &TapJournalCommand) -> Target {
    if let Some(directory) = &command.directory {
        return Target { directory: PathBuf::from(directory), max_size_bytes: None };
    }

    let content = match std::fs::read_to_string(&command.configuration_file) {
        Ok(content) => content,
        Err(e) => fail(EX_CONFIG, &format!(
            "Could not read tap configuration [{}]: {}. Run as root or as a member of the group of the tap, or name \
             the journal with --directory.", command.configuration_file, e
        )),
    };

    match toml::from_str::<TapConfiguration>(&content) {
        // The tap fills in environment variables that are not set here.
        Ok(configuration) if configuration.journal.directory.contains("${") => fail(EX_CONFIG, &format!(
            "Tap configuration [{}] names the journal with an environment variable. Name the directory with \
             --directory.", command.configuration_file
        )),
        Ok(configuration) => Target {
            directory: PathBuf::from(configuration.journal.directory),
            max_size_bytes: configuration.journal.max_size_bytes,
        },
        Err(e) => fail(EX_CONFIG, &format!(
            "Tap configuration [{}] names no journal: {}", command.configuration_file, e.message()
        )),
    }
}

fn fail(code: i32, message: &str) -> ! {
    if AS_JSON.load(Ordering::Relaxed) {
        print_json(&json!({ "error": message }));
    } else {
        let Style { red, reset, .. } = style();
        eprintln!("{red}[x] ERROR:{reset} {}", message);
    }

    exit(code);
}

fn fail_io(target: &Target, error: &io::Error) -> ! {
    match error.kind() {
        io::ErrorKind::NotFound => fail(EX_IOERR, &format!(
            "Journal directory [{}] does not exist. A tap creates it when it starts.", target.directory.display()
        )),
        io::ErrorKind::PermissionDenied => fail(EX_PERMISSION_DENIED, &format!(
            "Could not read journal [{}]: {}. Run as root or as a member of the group of the tap.",
            target.directory.display(), error
        )),
        _ => fail(EX_IOERR, &format!("Could not read journal [{}]: {}.", target.directory.display(), error))
    }
}

fn is_waiting(record: &Record, acknowledged: Option<u64>) -> bool {
    acknowledged.is_none_or(|acknowledged| record.seq > acknowledged)
}

pub fn summarize(directory: &Path) -> io::Result<(Summary, WalkReport)> {
    let acknowledged = nzyme_tap_journal::journal::read_cursor(directory);
    let mut summary = Summary::default();

    let report = inspect::walk(directory, |record| {
        if !is_waiting(record, acknowledged) {
            summary.delivered_on_disk += 1;
            return true;
        }

        summary.waiting += 1;
        summary.waiting_bytes += record.payload.len() as u64;
        summary.oldest_ms = Some(summary.oldest_ms.map_or(record.generated_at_ms, |t| t.min(record.generated_at_ms)));
        summary.newest_ms = Some(summary.newest_ms.map_or(record.generated_at_ms, |t| t.max(record.generated_at_ms)));

        let path = summary.paths.entry(record.path.clone()).or_default();
        path.reports += 1;
        path.bytes += record.payload.len() as u64;

        true
    })?;

    Ok((summary, report))
}

fn status(target: &Target, as_json: bool) {
    let (summary, report) = summarize(&target.directory).unwrap_or_else(|e| fail_io(target, &e));
    // Not known if the lock file cannot be opened.
    let running = inspect::is_locked(&target.directory).ok();
    let clear_requested = inspect::clear_requested(&target.directory);

    let size: u64 = report.segments.iter().map(|segment| segment.size_bytes).sum();
    let damaged: u64 = report.segments.iter().map(|segment| segment.damaged_bytes).sum();

    if as_json {
        print_json(&json!({
            "directory": target.directory,
            "tap_running": running,
            "clear_requested": clear_requested,
            "size_bytes": size,
            "max_size_bytes": target.max_size_bytes,
            "segments": report.segments.len(),
            "damaged_bytes": damaged,
            "waiting_reports": summary.waiting,
            "waiting_bytes": summary.waiting_bytes,
            "oldest_report": summary.oldest_ms.map(|ms| format_iso8601_utc(ms / 1000)),
            "newest_report": summary.newest_ms.map(|ms| format_iso8601_utc(ms / 1000)),
            "paths": summary.paths.iter().map(|(path, s)| json!({ "path": path, "reports": s.reports, "bytes": s.bytes })).collect::<Vec<Value>>(),
        }));
        return;
    }

    let Style { bold, yellow, reset, .. } = style();

    eprintln!("{bold}==> Nzyme Tap Journal{reset}");
    eprintln!("    Directory: {}\n", target.directory.display());

    let row = |name: &str, value: String| println!("{:<10}{}", name, value);
    let segments = plural(report.segments.len() as u64, "segment", "segments");

    row("Tap", match running {
        Some(true) => "Running".to_string(),
        Some(false) => "Not running".to_string(),
        None => "Unknown, the lock file of the journal cannot be read".to_string()
    });
    row("Size", match target.max_size_bytes {
        Some(max) if max > 0 => format!(
            "{} of {} ({:.0}%) in {}",
            format_bytes(size as i64), format_bytes(max as i64), size as f64 / max as f64 * 100.0, segments
        ),
        _ => format!("{} in {}", format_bytes(size as i64), segments),
    });
    row("Waiting", format!("{}, {} compressed", plural(summary.waiting, "report", "reports"), format_bytes(summary.waiting_bytes as i64)));

    if let (Some(oldest), Some(newest)) = (summary.oldest_ms, summary.newest_ms) {
        row("Oldest", format!("{} ({} ago)", format_iso8601_utc(oldest / 1000), format_age_seconds(now_unix() - oldest / 1000)));
        row("Newest", format!("{} ({} ago)", format_iso8601_utc(newest / 1000), format_age_seconds(now_unix() - newest / 1000)));
    }

    if damaged > 0 {
        row("Damaged", format!("{yellow}{}{reset} cannot be read and are skipped", format_bytes(damaged as i64)));
    }

    if clear_requested {
        println!("\n{yellow}[!]{reset} A clear was requested. {}", match running {
            Some(false) => "No tap is running. The next tap that starts acts on it.",
            _ => "The tap acts on it within seconds."
        });
    }

    if !summary.paths.is_empty() {
        println!("\n{bold}{:<28}{:>10}{:>14}{reset}", "Path", "Reports", "Compressed");
        for (path, path_summary) in &summary.paths {
            println!("{:<28}{:>10}{:>14}", printable(path), format_count(path_summary.reports as i64), format_bytes(path_summary.bytes as i64));
        }
    }
}

fn list(target: &Target, path: Option<String>, limit: usize, all: bool, as_json: bool) {
    let acknowledged = nzyme_tap_journal::journal::read_cursor(&target.directory);
    let mut rows: Vec<Value> = Vec::new();
    let mut matching = 0u64;

    let result = inspect::walk(&target.directory, |record| {
        if !all && !is_waiting(record, acknowledged) {
            return true;
        }
        if path.as_ref().is_some_and(|path| *path != record.path) {
            return true;
        }

        matching += 1;
        if limit == 0 || rows.len() < limit {
            rows.push(json!({
                "seq": record.seq,
                "id": format_id(&record.id),
                "path": record.path,
                "generated_at": format_iso8601_utc(record.generated_at_ms / 1000),
                "age_seconds": (now_unix() - record.generated_at_ms / 1000).max(0),
                "compressed_bytes": record.payload.len(),
                "tap_version": record.tap_version,
                "waiting": is_waiting(record, acknowledged),
            }));
        }

        true
    });

    if let Err(e) = result {
        fail_io(target, &e);
    }

    if as_json {
        print_json(&json!({ "matching_reports": matching, "limit": limit, "reports": rows }));
        return;
    }

    let Style { bold, reset, .. } = style();

    eprintln!("{bold}==> Nzyme Tap Journal{reset}");
    eprintln!("    Directory: {}\n", target.directory.display());

    if rows.is_empty() {
        println!("No reports.");
        return;
    }

    // 80 columns. The tap version of a report is in the JSON output and in `show`.
    println!("{bold}{:>10}  {:<20}  {:>8}  {:<22}  {:>10}{reset}", "Seq", "Generated", "Age", "Path", "Compressed");
    for row in &rows {
        println!(
            "{:>10}  {:<20}  {:>8}  {:<22}  {:>10}{}",
            row["seq"].as_u64().unwrap_or(0),
            row["generated_at"].as_str().unwrap_or(""),
            format_age_seconds(row["age_seconds"].as_i64().unwrap_or(0)),
            printable(row["path"].as_str().unwrap_or("")),
            format_bytes(row["compressed_bytes"].as_i64().unwrap_or(0)),
            if row["waiting"].as_bool() == Some(false) { "  sent" } else { "" },
        );
    }

    if matching > rows.len() as u64 {
        eprintln!(
            "\n[*] Showing the oldest {} of {} reports. Use --limit to see more, 0 for all.",
            rows.len(), format_count(matching as i64)
        );
    }
}

fn show(target: &Target, seq: u64) {
    let mut found: Option<Record> = None;

    let result = inspect::walk(&target.directory, |record| {
        if record.seq == seq {
            found = Some(record.clone());
        }
        found.is_none() && record.seq < seq
    });

    if let Err(e) = result {
        fail_io(target, &e);
    }

    let Some(record) = found else {
        fail(EX_USAGE, &format!("The journal holds no report with sequence number {}. See `nzyme-util tap journal list`.", seq));
    };

    let Style { bold, reset, .. } = style();

    eprintln!("{bold}==> Report {}{reset}", record.seq);
    eprintln!("    ID:          {}", format_id(&record.id));
    eprintln!("    Path:        {}", printable(&record.path));
    eprintln!("    Generated:   {}", format_iso8601_utc(record.generated_at_ms / 1000));
    eprintln!("    Tap Version: {}\n", printable(&record.tap_version));

    let body = match record.compression {
        Compression::None => record.payload,
        Compression::Gzip => {
            let mut body = Vec::new();
            let mut decoder = GzDecoder::new(&record.payload[..]).take(MAX_SHOWN_REPORT_BYTES + 1);
            if let Err(e) = decoder.read_to_end(&mut body) {
                fail(EX_DATAERR, &format!("Could not decompress report: {}", e));
            }
            if body.len() as u64 > MAX_SHOWN_REPORT_BYTES {
                fail(EX_DATAERR, &format!(
                    "Report expands to more than {} and is not shown.", format_bytes(MAX_SHOWN_REPORT_BYTES as i64)
                ));
            }
            body
        }
    };

    let printed = match serde_json::from_slice::<Value>(&body) {
        Ok(value) => serde_json::to_string_pretty(&value).unwrap_or_default(),
        Err(_) => {
            // Not what a tap writes. Shown as text, and as valid JSON for whoever reads this with a program.
            eprintln!("[!] The body of this report is not JSON. It is shown as a JSON string.\n");
            serde_json::to_string_pretty(&json!({ "not_json": String::from_utf8_lossy(&body) })).unwrap_or_default()
        }
    };

    let mut stdout = io::stdout().lock();
    let _ = stdout.write_all(terminal_safe(&printed).as_bytes());
    let _ = stdout.write_all(b"\n");
}

fn verify(target: &Target, as_json: bool) {
    let (summary, report) = summarize(&target.directory).unwrap_or_else(|e| fail_io(target, &e));

    let damaged: u64 = report.segments.iter().map(|segment| segment.damaged_bytes).sum();
    let reports = summary.waiting + summary.delivered_on_disk;

    if as_json {
        print_json(&json!({
            "directory": target.directory,
            "intact_reports": reports,
            "waiting_reports": summary.waiting,
            "damaged_bytes": damaged,
            "segments": report.segments.iter().map(|segment| json!({
                "first_seq": segment.first_seq,
                "size_bytes": segment.size_bytes,
                "reports": segment.records,
                "damaged_bytes": segment.damaged_bytes,
                "header_intact": segment.readable,
            })).collect::<Vec<Value>>(),
        }));

        exit(if damaged == 0 { 0 } else { EX_DATAERR });
    }

    let Style { bold, yellow, reset, .. } = style();

    eprintln!("{bold}==> Nzyme Tap Journal{reset}");
    eprintln!("    Directory: {}\n", target.directory.display());

    println!("{bold}{:>22}  {:>12}  {:>10}  {:>10}{reset}", "Segment", "Size", "Reports", "Damaged");
    for segment in &report.segments {
        println!(
            "{:>22}  {:>12}  {:>10}  {:>10}{}",
            segment.first_seq,
            format_bytes(segment.size_bytes as i64),
            format_count(segment.records as i64),
            format_bytes(segment.damaged_bytes as i64),
            if segment.readable { "" } else { "  damaged header" },
        );
    }

    let segments = plural(report.segments.len() as u64, "segment", "segments");

    if damaged == 0 {
        eprintln!("\n[*] {} in {}, of which {} for delivery. No damage.",
            plural(reports, "report", "reports"), segments, plural(summary.waiting, "waits", "wait"));
        return;
    }

    eprintln!(
        "\n{yellow}[!]{reset} {} cannot be read. The tap skips them. {} intact, of which {} for delivery. A tap that \
         is writing at this moment shows its unfinished last report as damaged.",
        format_bytes(damaged as i64), plural(reports, "report is", "reports are"), plural(summary.waiting, "waits", "wait")
    );
    exit(EX_DATAERR);
}

fn clear(target: &Target, yes: bool, as_json: bool) {
    let (summary, _) = summarize(&target.directory).unwrap_or_else(|e| fail_io(target, &e));
    let running = inspect::is_locked(&target.directory).unwrap_or(false);

    if as_json && !yes {
        fail(EX_USAGE, "With --json, clear does not ask. Pass --yes to clear.");
    }

    if summary.waiting == 0 && !running {
        if as_json {
            print_json(&json!({ "outcome": "nothing_to_clear", "discarded_reports": 0 }));
        } else {
            eprintln!("[*] No reports wait in the journal. Nothing was changed.");
        }
        return;
    }

    if !yes {
        eprint!(
            "Discard {} that {} not delivered to the node? {}They cannot be recovered. Type yes to continue: ",
            plural(summary.waiting, "report", "reports"), if summary.waiting == 1 { "was" } else { "were" },
            if running { "The tap is running: reports it still holds in memory are discarded too. " } else { "" }
        );
        let _ = io::stderr().flush();

        let mut answer = String::new();
        if io::stdin().read_line(&mut answer).is_err() || answer.trim() != "yes" {
            eprintln!("[*] Nothing was changed.");
            exit(1);
        }
    }

    match inspect::clear(&target.directory) {
        Ok(ClearOutcome::Cleared { segments }) if as_json => {
            print_json(&json!({ "outcome": "cleared", "segments": segments, "discarded_reports": summary.waiting }));
        }
        Ok(ClearOutcome::Requested) if as_json => {
            print_json(&json!({ "outcome": "requested_from_running_tap" }));
        }
        Ok(ClearOutcome::Cleared { segments }) => {
            eprintln!("[*] Journal cleared. Removed {} with {}.",
                plural(segments as u64, "segment", "segments"), plural(summary.waiting, "undelivered report", "undelivered reports"));
        }
        Ok(ClearOutcome::Requested) => {
            eprintln!("[*] The tap is running and was asked to clear its journal. It does so within seconds and logs it.");
        }
        Err(e) => fail(if e.kind() == io::ErrorKind::PermissionDenied { EX_PERMISSION_DENIED } else { EX_IOERR }, &format!(
            "Could not clear journal [{}]: {}. Run as root or as the user of the tap.", target.directory.display(), e
        )),
    }
}

fn format_id(id: &[u8; 16]) -> String {
    let hex: String = id.iter().map(|byte| format!("{:02x}", byte)).collect();
    format!("{}-{}-{}-{}-{}", &hex[0..8], &hex[8..12], &hex[12..16], &hex[16..20], &hex[20..32])
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::Duration;
    use nzyme_tap_journal::{Journal, JournalConfig, NewRecord};

    fn journal(directory: &Path) -> Journal {
        Journal::open(JournalConfig {
            directory: directory.to_path_buf(),
            max_size_bytes: 1024 * 1024,
            segment_size_bytes: 4096,
            min_free_space_bytes: 0,
            sync_interval: Duration::ZERO,
            cursor_interval_records: 1,
            segment_max_records: 1_000_000,
        }).unwrap()
    }

    fn append(journal: &mut Journal, number: u8, path: &str) {
        journal.append(NewRecord {
            id: [number; 16],
            generated_at_ms: 1_800_000_000_000 + number as i64 * 10_000,
            boot_id: [0; 16],
            boot_clock_ms: 0,
            compression: Compression::None,
            tap_version: "test",
            path,
            payload: &vec![number; 500],
        }).unwrap();
    }

    #[test]
    fn summary_counts_only_what_was_not_delivered() {
        let dir = tempfile::TempDir::new().unwrap();
        let mut journal = journal(dir.path());

        for number in 1..=20u8 {
            append(&mut journal, number, if number % 2 == 0 { "tcp/sessions" } else { "dns/summary" });
        }
        for seq in 1..=5u64 {
            journal.peek().unwrap();
            journal.acknowledge(seq).unwrap();
        }
        journal.sync_now().unwrap();

        let (summary, report) = summarize(dir.path()).unwrap();
        assert_eq!(summary.waiting, 15);
        assert_eq!(summary.waiting_bytes, 15 * 500);
        assert_eq!(summary.oldest_ms, Some(1_800_000_060_000));
        assert_eq!(summary.newest_ms, Some(1_800_000_200_000));
        assert_eq!(summary.paths["tcp/sessions"].reports, 8);
        assert_eq!(summary.paths["dns/summary"].reports, 7);
        assert_eq!(summary.waiting + summary.delivered_on_disk, report.segments.iter().map(|s| s.records).sum::<u64>());
    }

    #[test]
    fn an_empty_or_missing_cursor_means_everything_waits() {
        let dir = tempfile::TempDir::new().unwrap();
        let mut journal = journal(dir.path());
        append(&mut journal, 1, "tcp/sessions");
        append(&mut journal, 2, "tcp/sessions");

        let (summary, _) = summarize(dir.path()).unwrap();
        assert_eq!(summary.waiting, 2);
        assert_eq!(summary.delivered_on_disk, 0);
    }

    #[test]
    fn ids_print_like_the_node_logs_them() {
        assert_eq!(format_id(&[0xab; 16]), "abababab-abab-abab-abab-abababababab");
    }
}
