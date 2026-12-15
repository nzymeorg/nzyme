use std::fs::{self, OpenOptions};
use std::io::{self, BufWriter, Read, Write};
use std::path::{Path, PathBuf};

use serde_json::{json, Value};

use crate::api::client::ApiClient;
use crate::api::endpoints::assets;
use crate::api::error::ApiError;
use crate::apps::api::assets::labels;
use crate::apps::api::assets::profile::{self, LocatedAsset, LookupScope};
use crate::apps::api::scopes::discover_scopes;
use crate::apps::api::{connect, exit_with_api_error, fixed_time_range, print_json, BOLD, FG_RED, FG_YELLOW, RESET};
use crate::arguments::{ConnectionArgs, ExportFiles};
use crate::exit_codes::{EX_DATAERR, EX_IOERR, EX_PROTOCOL, EX_UNAVAILABLE, EX_USAGE};
use crate::tools::format_bytes;

const MAX_DESCRIPTION_CHARS: usize = 500;

// The node writes frames of at most 64 KB. Anything far larger is not a bundle.
const MAX_FRAME_BYTES: usize = 16*1024*1024;

pub struct ExportOptions {
    pub mac: String,
    pub organization_id: Option<String>,
    pub tenant_id: Option<String>,
    pub last_minutes: u32,
    pub from: Option<String>,
    pub to: Option<String>,
    pub description: Option<String>,
    pub files: ExportFiles,
    pub output_dir: PathBuf,
}

#[derive(Debug)]
pub struct About {
    pub file_name: String,
    pub key_fingerprint: String,
    pub key_user: String,
}

#[derive(Debug)]
pub struct Bundle {
    pub about: About,
    pub limited: Vec<String>,
    pub plain_bytes: u64,
    pub encrypted_bytes: u64,
}

#[derive(Debug)]
pub enum BundleError {
    Incomplete,
    Write(io::Error),
}

// A bundle is a sequence of frames: one type byte, a length of four bytes, and that many bytes. M comes first and
// tells what the export is about, P is plain text, E is the encrypted message, and D ends a bundle that is whole.
pub fn read_bundle<R: Read>(mut body: R,
                            open: impl FnOnce(&About) -> io::Result<(Box<dyn Write>, Box<dyn Write>)>)
    -> Result<Bundle, BundleError> {
    let mut open = Some(open);
    let mut sinks: Option<(Box<dyn Write>, Box<dyn Write>)> = None;
    let mut about: Option<About> = None;
    let mut limited: Option<Vec<String>> = None;
    let (mut plain_bytes, mut encrypted_bytes) = (0u64, 0u64);
    let mut payload = Vec::new();

    loop {
        let mut frame_type = [0u8; 1];
        match body.read(&mut frame_type) {
            Ok(0) => break,
            Ok(_) => {}
            Err(e) if e.kind() == io::ErrorKind::Interrupted => continue,
            Err(_) => return Err(BundleError::Incomplete),
        }

        let mut length = [0u8; 4];
        body.read_exact(&mut length).map_err(|_| BundleError::Incomplete)?;
        let length = u32::from_be_bytes(length) as usize;
        if length > MAX_FRAME_BYTES || limited.is_some() {
            return Err(BundleError::Incomplete);
        }

        payload.resize(length, 0);
        body.read_exact(&mut payload).map_err(|_| BundleError::Incomplete)?;

        match frame_type[0] {
            b'M' => {
                let Some(open) = open.take() else { return Err(BundleError::Incomplete); };
                let parsed = parse_about(&payload).ok_or(BundleError::Incomplete)?;
                sinks = Some(open(&parsed).map_err(BundleError::Write)?);
                about = Some(parsed);
            }
            b'P' | b'E' => {
                let Some((plain, encrypted)) = sinks.as_mut() else { return Err(BundleError::Incomplete); };
                if frame_type[0] == b'P' {
                    plain.write_all(&payload).map_err(BundleError::Write)?;
                    plain_bytes += length as u64;
                } else {
                    encrypted.write_all(&payload).map_err(BundleError::Write)?;
                    encrypted_bytes += length as u64;
                }
            }
            b'D' => {
                let end: Value = serde_json::from_slice(&payload).map_err(|_| BundleError::Incomplete)?;
                limited = Some(end.get("limited").and_then(Value::as_array)
                    .map(|l| l.iter().filter_map(|v| v.as_str().map(str::to_string)).collect())
                    .unwrap_or_default());
            }
            _ => return Err(BundleError::Incomplete),
        }
    }

    let (Some(about), Some(limited), Some((mut plain, mut encrypted))) = (about, limited, sinks) else {
        return Err(BundleError::Incomplete);
    };
    plain.flush().map_err(BundleError::Write)?;
    encrypted.flush().map_err(BundleError::Write)?;

    Ok(Bundle { about, limited, plain_bytes, encrypted_bytes })
}

// The file name comes from the server and becomes a path: nothing but a plain name is accepted.
fn parse_about(payload: &[u8]) -> Option<About> {
    let value: Value = serde_json::from_slice(payload).ok()?;
    let file_name = value.get("file_name")?.as_str()?;
    let plain_name = !file_name.is_empty() && file_name.len() <= 120 && !file_name.starts_with('.')
        && file_name.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_' || c == '.');
    if !plain_name {
        return None;
    }

    Some(About {
        file_name: file_name.to_string(),
        key_fingerprint: value.get("key_fingerprint").and_then(Value::as_str).unwrap_or("").to_string(),
        key_user: value.get("key_user").and_then(Value::as_str).unwrap_or("").to_string(),
    })
}

struct Target {
    path: PathBuf,
    part: PathBuf,
}

impl Target {
    fn of(directory: &Path, name: String) -> Target {
        Target { part: directory.join(format!("{}.part", name)), path: directory.join(name) }
    }

    fn create(&self) -> io::Result<Box<dyn Write>> {
        if self.path.exists() {
            return Err(io::Error::new(io::ErrorKind::AlreadyExists, format!("{} exists", self.path.display())));
        }

        let mut options = OpenOptions::new();
        options.write(true).create_new(true);
        #[cfg(unix)]
        {
            use std::os::unix::fs::OpenOptionsExt;
            options.mode(0o600);
        }

        Ok(Box::new(BufWriter::new(options.open(&self.part)?)))
    }
}

pub fn run(connection: &ConnectionArgs, options: ExportOptions) {
    let Some(mac) = labels::normalize_mac(&options.mac) else {
        eprintln!("{FG_RED}[x] ERROR:{RESET} [{}] is not a MAC address. Use six hex pairs like 94:83:C4:CE:D3:B0.", options.mac);
        std::process::exit(EX_USAGE);
    };

    let description = options.description.as_deref().map(str::trim).filter(|d| !d.is_empty());
    if description.is_some_and(|d| d.chars().count() > MAX_DESCRIPTION_CHARS) {
        eprintln!("{FG_RED}[x] ERROR:{RESET} The description can have up to {} characters.", MAX_DESCRIPTION_CHARS);
        std::process::exit(EX_USAGE);
    }

    if !options.output_dir.is_dir() {
        eprintln!("{FG_RED}[x] ERROR:{RESET} [{}] is not a directory.", options.output_dir.display());
        std::process::exit(EX_USAGE);
    }

    let last = if options.from.is_some() { None } else { Some(options.last_minutes) };
    let Some(time_range) = fixed_time_range(last, None, options.from.as_deref(), options.to.as_deref()) else {
        eprintln!("{FG_RED}[x] ERROR:{RESET} No time range.");
        std::process::exit(EX_USAGE);
    };

    let client = connect(connection);
    let asset = locate(&client, &options, &mac);

    eprintln!("{FG_YELLOW}[>] Creating the export of {}. This can take a while for a long time range...{RESET}", mac);
    let body = match assets::export_bundle(&client, &asset.as_ref(), &time_range, description) {
        Ok(body) => body,
        Err(ApiError::Status(429, _)) => {
            eprintln!("{FG_RED}[x] ERROR:{RESET} The node is creating other exports, or another one for this user. \
                Try again in a moment.");
            std::process::exit(EX_UNAVAILABLE);
        }
        Err(e) => exit_with_api_error(&e),
    };

    let mut targets: Vec<Target> = Vec::new();
    let result = read_bundle(body, |about| {
        let plain = Target::of(&options.output_dir, format!("{}.json", about.file_name));
        let encrypted = Target::of(&options.output_dir, format!("{}.json.asc", about.file_name));

        let plain_sink: Box<dyn Write> = match options.files {
            ExportFiles::Encrypted => Box::new(io::sink()),
            _ => { let sink = plain.create()?; targets.push(plain); sink }
        };
        let encrypted_sink: Box<dyn Write> = match options.files {
            ExportFiles::Plain => Box::new(io::sink()),
            _ => { let sink = encrypted.create()?; targets.push(encrypted); sink }
        };

        Ok((plain_sink, encrypted_sink))
    });

    let bundle = match result {
        Ok(bundle) => bundle,
        Err(e) => {
            for target in &targets {
                let _ = fs::remove_file(&target.part);
            }

            match e {
                BundleError::Incomplete => {
                    eprintln!("{FG_RED}[x] ERROR:{RESET} The export did not arrive completely. Nothing was kept. Create it again.");
                    std::process::exit(EX_PROTOCOL);
                }
                BundleError::Write(e) => {
                    eprintln!("{FG_RED}[x] ERROR:{RESET} Could not write the export: {}", e);
                    std::process::exit(EX_IOERR);
                }
            }
        }
    };

    for target in &targets {
        if let Err(e) = fs::rename(&target.part, &target.path) {
            eprintln!("{FG_RED}[x] ERROR:{RESET} Could not write [{}]: {}", target.path.display(), e);
            std::process::exit(EX_IOERR);
        }
    }

    let path_of = |extension: &str| targets.iter()
        .find(|t| t.path.to_string_lossy().ends_with(extension))
        .map(|t| t.path.display().to_string());
    let (plain_path, encrypted_path) = (path_of(".json"), path_of(".json.asc"));

    if connection.json {
        print_json(&json!({
            "mac": mac,
            "organization_id": asset.scope.organization_id,
            "tenant_id": asset.scope.tenant_id,
            "plain_file": plain_path,
            "plain_bytes": bundle.plain_bytes,
            "encrypted_file": encrypted_path,
            "encrypted_bytes": bundle.encrypted_bytes,
            "key_user": bundle.about.key_user,
            "key_fingerprint": bundle.about.key_fingerprint,
            "limited": bundle.limited,
        }));
        return;
    }

    eprintln!("{BOLD}==> Nzyme Asset Export{RESET}");
    eprintln!("    Server: {}\n", client.base_url());

    println!("Asset:           {}", mac);
    if let Some(path) = &plain_path {
        println!("Plain text file: {} ({})", path, format_bytes(bundle.plain_bytes as i64));
    }
    if let Some(path) = &encrypted_path {
        println!("Encrypted file:  {} ({})", path, format_bytes(bundle.encrypted_bytes as i64));
        println!("Encrypted for:   {}", bundle.about.key_user);
        println!("Key fingerprint: {}", bundle.about.key_fingerprint);
    }

    if !bundle.limited.is_empty() {
        println!("\n{FG_YELLOW}This export does not hold everything:{RESET}");
        for line in &bundle.limited {
            println!("  - {}", line);
        }
    }

    println!("\nBoth files hold exactly the same export. The encrypted file can only be read by the Nzyme team.");
    println!("An export shows whose device this is and what it does on the network. Read it before you pass it on.");
}

fn locate(client: &ApiClient, options: &ExportOptions, mac: &str) -> LocatedAsset {
    let scopes: Vec<LookupScope> = discover_scopes(client, options.organization_id.clone(), options.tenant_id.clone())
        .into_iter()
        .map(|s| LookupScope {
            organization_id: s.organization_id, organization_name: s.organization_name,
            tenant_id: s.tenant_id, tenant_name: s.tenant_name,
        })
        .collect();

    let mut located = match profile::lookup(client, &scopes, mac) {
        Ok(located) => located,
        Err(e) => exit_with_api_error(&e),
    };

    if located.is_empty() {
        eprintln!("{FG_RED}[x] ERROR:{RESET} No asset with MAC address {} in the selected scope.", mac);
        std::process::exit(EX_DATAERR);
    }

    if located.len() > 1 {
        eprintln!("{FG_RED}[x] ERROR:{RESET} {} assets have the MAC address {}. Select one with --organization-id and --tenant-id:", located.len(), mac);
        for asset in &located {
            eprintln!("    --organization-id {} --tenant-id {}  ({} / {})", asset.scope.organization_id, asset.scope.tenant_id,
                      asset.scope.organization_name.as_deref().unwrap_or(&asset.scope.organization_id), asset.scope.tenant_label());
        }
        std::process::exit(EX_USAGE);
    }

    located.remove(0)
}

#[cfg(test)]
mod tests {
    use std::cell::RefCell;
    use std::io::Cursor;
    use std::rc::Rc;

    use super::*;

    fn frame(frame_type: u8, payload: &[u8]) -> Vec<u8> {
        let mut out = vec![frame_type];
        out.extend_from_slice(&(payload.len() as u32).to_be_bytes());
        out.extend_from_slice(payload);
        out
    }

    fn whole(limited: &str) -> Vec<u8> {
        let mut bundle = frame(b'M', br#"{"file_name":"nzyme-asset-export-0200-1","key_fingerprint":"AAAA BBBB","key_user":"Team"}"#);
        bundle.extend(frame(b'P', b"{\n  \"a\": 1,"));
        bundle.extend(frame(b'E', b"-----BEGIN"));
        bundle.extend(frame(b'P', b"\n  \"b\": 2\n}\n"));
        bundle.extend(frame(b'E', b"END-----"));
        bundle.extend(frame(b'D', limited.as_bytes()));
        bundle
    }

    struct Shared(Rc<RefCell<Vec<u8>>>);

    impl Write for Shared {
        fn write(&mut self, buf: &[u8]) -> io::Result<usize> {
            self.0.borrow_mut().extend_from_slice(buf);
            Ok(buf.len())
        }

        fn flush(&mut self) -> io::Result<()> {
            Ok(())
        }
    }

    fn read(bytes: &[u8]) -> (Result<Bundle, BundleError>, Vec<u8>, Vec<u8>) {
        let plain = Rc::new(RefCell::new(Vec::new()));
        let encrypted = Rc::new(RefCell::new(Vec::new()));
        let (p, e) = (plain.clone(), encrypted.clone());
        let result = read_bundle(Cursor::new(bytes.to_vec()), move |_| {
            Ok((Box::new(Shared(p)) as Box<dyn Write>, Box::new(Shared(e)) as Box<dyn Write>))
        });
        let (plain, encrypted) = (plain.borrow().clone(), encrypted.borrow().clone());
        (result, plain, encrypted)
    }

    #[test]
    fn takes_a_whole_bundle_apart() {
        let (result, plain, encrypted) = read(&whole(r#"{"limited":["connections: cut to 1000000 records"]}"#));
        let bundle = result.expect("a whole bundle");

        assert_eq!(plain, b"{\n  \"a\": 1,\n  \"b\": 2\n}\n");
        assert_eq!(encrypted, b"-----BEGINEND-----");
        assert_eq!(bundle.plain_bytes, plain.len() as u64);
        assert_eq!(bundle.encrypted_bytes, encrypted.len() as u64);
        assert_eq!(bundle.about.file_name, "nzyme-asset-export-0200-1");
        assert_eq!(bundle.about.key_fingerprint, "AAAA BBBB");
        assert_eq!(bundle.limited, vec!["connections: cut to 1000000 records".to_string()]);
    }

    #[test]
    fn a_bundle_cut_off_anywhere_is_incomplete() {
        let bundle = whole(r#"{"limited":[]}"#);
        for end in 0..bundle.len() {
            let (result, _, _) = read(&bundle[..end]);
            assert!(matches!(result, Err(BundleError::Incomplete)), "accepted a bundle cut at {}", end);
        }
    }

    #[test]
    fn refuses_what_is_not_a_bundle() {
        let ok = r#"{"limited":[]}"#;

        let mut after_end = whole(ok);
        after_end.extend(frame(b'P', b"more"));
        let mut second_about = whole(ok);
        second_about.splice(0..0, frame(b'M', br#"{"file_name":"first"}"#));
        let mut unknown = frame(b'M', br#"{"file_name":"x"}"#);
        unknown.extend(frame(b'X', b""));
        unknown.extend(frame(b'D', ok.as_bytes()));
        let mut no_about = frame(b'P', b"text");
        no_about.extend(frame(b'D', ok.as_bytes()));
        let mut huge = frame(b'M', br#"{"file_name":"x"}"#);
        huge.push(b'P');
        huge.extend_from_slice(&u32::MAX.to_be_bytes());

        for (name, bytes) in [
            ("frames after the end", after_end), ("a second M frame", second_about), ("an unknown frame", unknown),
            ("plain text before M", no_about), ("a frame of 4 GB", huge), ("an end that is not JSON", whole("x")),
            ("a JSON document", b"{\"message\": \"no\"}".to_vec()), ("nothing", Vec::new()),
        ] {
            let (result, _, _) = read(&bytes);
            assert!(matches!(result, Err(BundleError::Incomplete)), "accepted {}", name);
        }
    }

    #[test]
    fn a_file_name_is_a_plain_name() {
        for name in ["../x", "/etc/passwd", "a/b", "", ".hidden", "a b", "x\\y", "name\u{202e}gpj"] {
            let about = json!({"file_name": name}).to_string();
            assert!(parse_about(about.as_bytes()).is_none(), "accepted [{}]", name);
        }

        assert!(parse_about(br#"{"file_name":"nzyme-asset-export-74563c4377af-20261215-054614"}"#).is_some());
        assert!(parse_about(br#"{"key_user":"x"}"#).is_none());
    }
}
