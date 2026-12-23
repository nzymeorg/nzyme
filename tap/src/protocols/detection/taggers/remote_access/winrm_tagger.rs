use base64::Engine;
use base64::engine::general_purpose::STANDARD;
use byteorder::{ByteOrder, LittleEndian};
use crate::protocols::detection::taggers::remote_access::{tcp_session, text, Attributes, FAILED, NOT_OBSERVED, SUCCEEDED};
use crate::state::tables::tcp_table::TcpSession;
use crate::wired::packets::{RemoteAccessProtocol, RemoteAccessSession};

const MAX_MESSAGES: usize = 16;
const MAX_HEAD_BYTES: usize = 16 * 1024;
const MAX_TOKEN_CHARACTERS: usize = 16 * 1024;
const MAX_SIGNATURE_POSITION: usize = 512;

const NTLM_SIGNATURE: &[u8] = b"NTLMSSP\0";
const NTLM_CHALLENGE: u32 = 2;
const NTLM_AUTHENTICATE: u32 = 3;
const NTLM_FLAG_UNICODE: u32 = 0x0000_0001;

const NTLM_NAME_COMPUTER: u16 = 1;
const NTLM_NAME_DNS_COMPUTER: u16 = 3;

const KERBEROS_OIDS: &[&[u8]] = &[
    &[0x2a, 0x86, 0x48, 0x86, 0xf7, 0x12, 0x01, 0x02, 0x02],
    &[0x2a, 0x86, 0x48, 0x82, 0xf7, 0x12, 0x01, 0x02, 0x02]
];

#[derive(Debug, Default, PartialEq)]
pub struct WinRmSession {
    pub path: String,
    pub user_agent: Option<String>,
    pub authentication_scheme: Option<&'static str>,
    pub user_name: Option<String>,
    pub user_domain: Option<String>,
    pub workstation: Option<String>,
    pub server_name: Option<String>,
    pub server_dns_name: Option<String>,
    pub authentication: &'static str,
    pub message_encryption: Option<bool>
}

struct Message {
    start_line: String,
    headers: Vec<(String, String)>,
    body_length: usize
}

impl Message {

    fn header(&self, name: &str) -> Option<&str> {
        self.headers.iter().find(|(n, _)| n == name).map(|(_, value)| value.as_str())
    }

    fn headers<'a>(&'a self, name: &'a str) -> impl Iterator<Item = &'a str> {
        self.headers.iter().filter(move |(n, _)| n == name).map(|(_, value)| value.as_str())
    }

    fn status(&self) -> Option<u16> {
        self.start_line.split(' ').nth(1)?.parse().ok()
    }

}

enum Token {
    NtlmChallenge { server_name: Option<String>, server_dns_name: Option<String> },
    NtlmAuthenticate { user_name: Option<String>, user_domain: Option<String>, workstation: Option<String> },
    NtlmOther,
    Kerberos,
    Unknown
}

pub fn tag(cts: &[u8], stc: &[u8], session: &TcpSession) -> Option<(RemoteAccessSession, bool)> {
    let winrm = parse(cts, stc)?;
    let unencrypted = winrm.message_encryption == Some(false);

    let attributes = Attributes::new()
        .text("path", Some(winrm.path))
        .text("user_agent", winrm.user_agent)
        .text("authentication_scheme", winrm.authentication_scheme.map(str::to_string))
        .text("user_name", winrm.user_name)
        .text("user_domain", winrm.user_domain)
        .text("workstation", winrm.workstation)
        .text("server_name", winrm.server_name)
        .text("server_dns_name", winrm.server_dns_name)
        .text("authentication", Some(winrm.authentication.to_string()))
        .flag("message_encryption", winrm.message_encryption);

    Some((tcp_session(RemoteAccessProtocol::WinRm, attributes, session), unencrypted))
}

/*
 * WS-Management over HTTP: requests are posted to /wsman or a path below it. Who signs in is read from the
 * Authorization headers where the scheme names it in the clear, which NTLM and Basic do. Passwords, hashes and
 * the bodies of the messages are never read.
 */
pub fn parse(cts: &[u8], stc: &[u8]) -> Option<WinRmSession> {
    let requests = messages(cts, is_request);
    // Any request of the connection makes it WinRM, a client can send others first.
    let first = requests.iter().find(|request| is_wsman_request(&request.start_line))?;

    // An interim response answers no request, and would shift every answer after it by one.
    let responses: Vec<Message> = messages(stc, is_response).into_iter()
        .filter(|response| !response.status().is_some_and(|status| (100..200).contains(&status)))
        .collect();
    responses.first()?;

    let mut winrm = WinRmSession {
        path: text(first.start_line.split(' ').nth(1)?.as_bytes())?,
        user_agent: first.header("user-agent").and_then(|agent| text(agent.as_bytes())),
        authentication: NOT_OBSERVED,
        ..Default::default()
    };

    for response in &responses {
        for value in response.headers("www-authenticate") {
            if let Some((_, Token::NtlmChallenge { server_name, server_dns_name })) = credentials(value) {
                winrm.server_name = server_name;
                winrm.server_dns_name = server_dns_name;
            }
        }
    }

    for (i, request) in requests.iter().enumerate() {
        if request.body_length > 0 {
            if let Some(content_type) = request.header("content-type").map(str::to_ascii_lowercase) {
                if content_type.contains("multipart/encrypted") {
                    winrm.message_encryption = Some(true);
                } else if content_type.contains("application/soap+xml") && winrm.message_encryption.is_none() {
                    winrm.message_encryption = Some(false);
                }
            }
        }

        let Some(authorization) = request.header("authorization") else { continue };
        let status = responses.get(i).and_then(Message::status);

        // With these the request carries all a server needs to decide, so that its answer is the outcome.
        let mut decisive = false;

        match authorization.split_once(' ').map(|(scheme, _)| scheme.to_ascii_lowercase()).as_deref() {
            Some("basic") => {
                winrm.authentication_scheme = Some("Basic");
                winrm.user_name = basic_user(authorization);
                decisive = true;
            },
            Some("credssp") => winrm.authentication_scheme = Some("CredSSP"),
            Some("negotiate") | Some("kerberos") | Some("ntlm") => {
                match credentials(authorization).map(|(_, token)| token) {
                    Some(Token::NtlmAuthenticate { user_name, user_domain, workstation }) => {
                        winrm.authentication_scheme = Some("NTLM");
                        winrm.user_name = user_name;
                        winrm.user_domain = user_domain;
                        winrm.workstation = workstation;
                        decisive = true;
                    },
                    Some(Token::NtlmOther) | Some(Token::NtlmChallenge { .. }) => {
                        winrm.authentication_scheme = Some("NTLM");
                    },
                    Some(Token::Kerberos) => {
                        winrm.authentication_scheme = Some("Kerberos");
                        decisive = true;
                    },
                    _ => {
                        winrm.authentication_scheme.get_or_insert("Negotiate");
                    }
                }
            },
            _ => continue
        }

        match status {
            Some(401) if decisive => winrm.authentication = FAILED,
            Some(401) | None => {},
            Some(_) => winrm.authentication = SUCCEEDED
        }
    }

    Some(winrm)
}

fn messages(stream: &[u8], is_start_line: fn(&str) -> bool) -> Vec<Message> {
    let mut messages = Vec::new();

    let mut position = 0;
    while messages.len() < MAX_MESSAGES && position < stream.len() {
        let rest = &stream[position..];
        let window = &rest[..rest.len().min(MAX_HEAD_BYTES)];
        let Some(head_end) = window.windows(4).position(|w| w == b"\r\n\r\n") else { break };

        let head = String::from_utf8_lossy(&rest[..head_end]);
        let mut lines = head.split("\r\n");

        let start_line = lines.next().unwrap_or_default().to_string();
        if !is_start_line(&start_line) {
            break;
        }

        let headers: Vec<(String, String)> = lines
            .filter_map(|line| line.split_once(':'))
            .map(|(name, value)| (name.trim().to_ascii_lowercase(), value.trim().to_string()))
            .collect();

        let mut message = Message { start_line, headers, body_length: 0 };

        // Where a body of unknown length ends cannot be told, so nothing is read after it.
        let chunked = message.header("transfer-encoding").is_some_and(|v| v.to_ascii_lowercase().contains("chunked"));
        message.body_length = message.header("content-length").and_then(|v| v.parse().ok()).unwrap_or(0);

        position = position.saturating_add(head_end + 4).saturating_add(message.body_length);
        messages.push(message);

        if chunked {
            break;
        }
    }

    messages
}

fn is_request(start_line: &str) -> bool {
    let mut parts = start_line.split(' ');

    matches!(
        (parts.next(), parts.next(), parts.next(), parts.next()),
        (Some(method), Some(target), Some(version), None)
            if !method.is_empty() && method.bytes().all(|b| b.is_ascii_uppercase())
                && path_of(target).is_some() && version.starts_with("HTTP/1.")
    )
}

// The path of a request target, which can be a whole URL.
fn path_of(target: &str) -> Option<&str> {
    if target.starts_with('/') {
        return Some(target);
    }

    let scheme = target.get(..7).filter(|scheme| scheme.eq_ignore_ascii_case("http://"))?;
    let after_authority = &target[scheme.len()..];

    after_authority.find('/').map(|position| &after_authority[position..])
}

/*
 * The first segment of the path is "wsman", read the way a server reads a path: with percent encoding resolved
 * and without empty segments and segments of a single dot.
 */
fn is_wsman_request(start_line: &str) -> bool {
    let mut parts = start_line.split(' ');
    let (Some("POST"), Some(target)) = (parts.next(), parts.next()) else { return false };
    let Some(path) = path_of(target) else { return false };

    let path = path.split(['?', '#']).next().unwrap_or_default();

    percent_decoded(path)
        .split(|b| *b == b'/')
        .find(|segment| !segment.is_empty() && *segment != b".")
        .is_some_and(|segment| segment.eq_ignore_ascii_case(b"wsman"))
}

fn percent_decoded(path: &str) -> Vec<u8> {
    let bytes = path.as_bytes();
    let mut decoded = Vec::with_capacity(bytes.len());

    let mut i = 0;
    while i < bytes.len() {
        let value = (bytes[i] == b'%').then(|| bytes.get(i + 1..i + 3))
            .flatten()
            .and_then(|hex| std::str::from_utf8(hex).ok())
            .and_then(|hex| u8::from_str_radix(hex, 16).ok());

        match value {
            Some(value) => {
                decoded.push(value);
                i += 3;
            },
            None => {
                decoded.push(bytes[i]);
                i += 1;
            }
        }
    }

    decoded
}

fn is_response(start_line: &str) -> bool {
    let mut parts = start_line.split(' ');

    matches!(
        (parts.next(), parts.next()),
        (Some(version), Some(status))
            if version.starts_with("HTTP/1.") && status.len() == 3 && status.bytes().all(|b| b.is_ascii_digit())
    )
}

// Scheme and token of an Authorization or WWW-Authenticate header.
fn credentials(header: &str) -> Option<(&str, Token)> {
    let (scheme, token) = header.split_once(' ')?;
    let token = token.trim();
    if token.len() > MAX_TOKEN_CHARACTERS {
        return None;
    }

    let token = STANDARD.decode(token).ok()?;

    Some((scheme, classify(&token)))
}

// A token is NTLM as it is or inside of SPNEGO, where it follows the list of the mechanisms.
fn classify(token: &[u8]) -> Token {
    let head = &token[..token.len().min(MAX_SIGNATURE_POSITION)];

    if let Some(position) = head.windows(NTLM_SIGNATURE.len()).position(|w| w == NTLM_SIGNATURE) {
        return ntlm(&token[position..]).unwrap_or(Token::NtlmOther);
    }

    if KERBEROS_OIDS.iter().any(|oid| head.windows(oid.len()).any(|w| w == *oid)) {
        return Token::Kerberos;
    }

    Token::Unknown
}

fn ntlm(message: &[u8]) -> Option<Token> {
    match LittleEndian::read_u32(message.get(8..12)?) {
        NTLM_CHALLENGE => {
            let unicode = LittleEndian::read_u32(message.get(20..24)?) & NTLM_FLAG_UNICODE != 0;
            let target_name = ntlm_field(message, 12).and_then(|name| ntlm_text(name, unicode));

            let mut server_name = None;
            let mut server_dns_name = None;

            let mut names = ntlm_field(message, 40).unwrap_or_default();
            while names.len() >= 4 {
                let id = LittleEndian::read_u16(&names[0..2]);
                let length = LittleEndian::read_u16(&names[2..4]) as usize;
                let Some(value) = names.get(4..4 + length) else { break };

                match id {
                    0 => break,
                    NTLM_NAME_COMPUTER => server_name = ntlm_text(value, true),
                    NTLM_NAME_DNS_COMPUTER => server_dns_name = ntlm_text(value, true),
                    _ => {}
                }

                names = &names[4 + length..];
            }

            Some(Token::NtlmChallenge { server_name: server_name.or(target_name), server_dns_name })
        },
        NTLM_AUTHENTICATE => {
            let unicode = LittleEndian::read_u32(message.get(60..64)?) & NTLM_FLAG_UNICODE != 0;

            Some(Token::NtlmAuthenticate {
                user_domain: ntlm_field(message, 28).and_then(|name| ntlm_text(name, unicode)),
                user_name: ntlm_field(message, 36).and_then(|name| ntlm_text(name, unicode)),
                workstation: ntlm_field(message, 44).and_then(|name| ntlm_text(name, unicode))
            })
        },
        _ => Some(Token::NtlmOther)
    }
}

// A field of an NTLM message: length, allocated length and offset of its content in the message.
fn ntlm_field(message: &[u8], at: usize) -> Option<&[u8]> {
    let field = message.get(at..at + 8)?;
    let length = LittleEndian::read_u16(&field[0..2]) as usize;
    let offset = LittleEndian::read_u32(&field[4..8]) as usize;

    message.get(offset..offset.checked_add(length)?)
}

fn ntlm_text(raw: &[u8], unicode: bool) -> Option<String> {
    if !unicode {
        return text(raw);
    }

    let units: Vec<u16> = raw.chunks_exact(2).map(LittleEndian::read_u16).collect();

    text(String::from_utf16_lossy(&units).as_bytes())
}

// Only the name: what follows the colon is the password.
fn basic_user(authorization: &str) -> Option<String> {
    let (_, token) = authorization.split_once(' ')?;
    let token = token.trim();
    if token.len() > MAX_TOKEN_CHARACTERS {
        return None;
    }

    let decoded = STANDARD.decode(token).ok()?;
    let end = decoded.iter().position(|b| *b == b':')?;

    text(&decoded[..end])
}

#[cfg(test)]
mod tests {
    use super::*;

    fn utf16(text: &str) -> Vec<u8> {
        text.encode_utf16().flat_map(u16::to_le_bytes).collect()
    }

    fn ntlm_negotiate() -> Vec<u8> {
        let mut message = NTLM_SIGNATURE.to_vec();
        message.extend(1u32.to_le_bytes());
        message.extend(0xe208_8297u32.to_le_bytes());
        message.extend([0u8; 16]);
        message
    }

    fn ntlm_challenge(computer: &str, dns: &str) -> Vec<u8> {
        let target = utf16("CORP");

        let mut names = Vec::new();
        for (id, value) in [(2u16, "CORP"), (1, computer), (4, "corp.example"), (3, dns)] {
            let value = utf16(value);
            names.extend(id.to_le_bytes());
            names.extend((value.len() as u16).to_le_bytes());
            names.extend(value);
        }
        names.extend([0u8; 4]);

        let mut message = NTLM_SIGNATURE.to_vec();
        message.extend(2u32.to_le_bytes());
        message.extend((target.len() as u16).to_le_bytes());
        message.extend((target.len() as u16).to_le_bytes());
        message.extend(56u32.to_le_bytes());
        message.extend(0xe28a_8215u32.to_le_bytes());
        message.extend([0x11; 8]);
        message.extend([0u8; 8]);
        message.extend((names.len() as u16).to_le_bytes());
        message.extend((names.len() as u16).to_le_bytes());
        message.extend((56 + target.len() as u32).to_le_bytes());
        message.extend([0u8; 8]);
        message.extend(target);
        message.extend(names);
        message
    }

    fn ntlm_authenticate(domain: &str, user: &str, workstation: &str) -> Vec<u8> {
        let (domain, user, workstation) = (utf16(domain), utf16(user), utf16(workstation));
        let responses = [0x22u8; 48];

        let mut message = NTLM_SIGNATURE.to_vec();
        message.extend(3u32.to_le_bytes());

        let mut offset = 88u32;
        let mut payload: Vec<u8> = Vec::new();
        for content in [&responses[..24], &responses[..], &domain[..], &user[..], &workstation[..], &[][..]] {
            message.extend((content.len() as u16).to_le_bytes());
            message.extend((content.len() as u16).to_le_bytes());
            message.extend(offset.to_le_bytes());
            offset += content.len() as u32;
            payload.extend(content);
        }

        message.extend(0xe288_8215u32.to_le_bytes());
        message.extend([0u8; 24]);
        message.extend(payload);
        message
    }

    fn spnego(token: &[u8]) -> Vec<u8> {
        let mut wrapped = vec![0x60, 0x82, 0x01, 0x00, 0x06, 0x06, 0x2b, 0x06, 0x01, 0x05, 0x05, 0x02, 0xa0, 0x82];
        wrapped.extend([0x30, 0x0c, 0x06, 0x0a, 0x2b, 0x06, 0x01, 0x04, 0x01, 0x82, 0x37, 0x02, 0x02, 0x0a]);
        wrapped.extend([0xa2, 0x82, 0x00, 0x00, 0x04, 0x82, 0x00, 0x00]);
        wrapped.extend(token);
        wrapped
    }

    fn request(authorization: Option<String>, content_type: &str, body: &[u8]) -> Vec<u8> {
        let mut request = b"POST /wsman?PSVersion=5.1.19041.4648 HTTP/1.1\r\n".to_vec();
        request.extend(b"Host: srv01:5985\r\nUser-Agent: Microsoft WinRM Client\r\n");
        if let Some(authorization) = authorization {
            request.extend(format!("Authorization: {}\r\n", authorization).as_bytes());
        }
        request.extend(format!("Content-Type: {}\r\nContent-Length: {}\r\n\r\n", content_type, body.len()).as_bytes());
        request.extend(body);
        request
    }

    fn response(status: u16, authenticate: Option<String>, body: &[u8]) -> Vec<u8> {
        let mut response = format!("HTTP/1.1 {} X\r\nServer: Microsoft-HTTPAPI/2.0\r\n", status).into_bytes();
        if let Some(authenticate) = authenticate {
            response.extend(format!("WWW-Authenticate: {}\r\n", authenticate).as_bytes());
        }
        response.extend(format!("Content-Length: {}\r\n\r\n", body.len()).as_bytes());
        response.extend(body);
        response
    }

    fn negotiate(token: &[u8]) -> Option<String> {
        Some(format!("Negotiate {}", STANDARD.encode(token)))
    }

    const ENCRYPTED: &str = "multipart/encrypted;protocol=\"application/HTTP-SPNEGO-session-encrypted\";boundary=\"x\"";

    fn ntlm_exchange(last_status: u16) -> (Vec<u8>, Vec<u8>) {
        let cts = [
            request(negotiate(&ntlm_negotiate()), "application/soap+xml;charset=UTF-8", b""),
            request(negotiate(&ntlm_authenticate("CORP", "jdoe", "WKS-ACCT-07")), ENCRYPTED, &[0x99; 300])
        ].concat();

        let stc = [
            response(401, negotiate(&ntlm_challenge("SRV01", "srv01.corp.example")), b""),
            response(last_status, None, &[0x77; 120])
        ].concat();

        (cts, stc)
    }

    #[test]
    fn reads_an_ntlm_sign_in() {
        let (cts, stc) = ntlm_exchange(200);

        assert_eq!(parse(&cts, &stc).unwrap(), WinRmSession {
            path: "/wsman?PSVersion=5.1.19041.4648".to_string(),
            user_agent: Some("Microsoft WinRM Client".to_string()),
            authentication_scheme: Some("NTLM"),
            user_name: Some("jdoe".to_string()),
            user_domain: Some("CORP".to_string()),
            workstation: Some("WKS-ACCT-07".to_string()),
            server_name: Some("SRV01".to_string()),
            server_dns_name: Some("srv01.corp.example".to_string()),
            authentication: SUCCEEDED,
            message_encryption: Some(true)
        });
    }

    #[test]
    fn reads_a_refused_ntlm_sign_in() {
        let (cts, stc) = ntlm_exchange(401);

        let winrm = parse(&cts, &stc).unwrap();

        assert_eq!(winrm.user_name, Some("jdoe".to_string()));
        assert_eq!(winrm.authentication, FAILED);
    }

    #[test]
    fn reads_ntlm_inside_of_spnego() {
        let cts = [
            request(negotiate(&spnego(&ntlm_negotiate())), ENCRYPTED, b""),
            request(negotiate(&spnego(&ntlm_authenticate("CORP", "asmith", "WKS-2"))), ENCRYPTED, &[1; 10])
        ].concat();

        let stc = [
            response(401, negotiate(&spnego(&ntlm_challenge("SRV02", "srv02.corp.example"))), b""),
            response(200, None, b"")
        ].concat();

        let winrm = parse(&cts, &stc).unwrap();

        assert_eq!(winrm.authentication_scheme, Some("NTLM"));
        assert_eq!(winrm.user_name, Some("asmith".to_string()));
        assert_eq!(winrm.server_name, Some("SRV02".to_string()));
        assert_eq!(winrm.authentication, SUCCEEDED);
    }

    #[test]
    fn the_challenge_alone_decides_nothing() {
        let (cts, stc) = ntlm_exchange(200);
        let first_request = request(negotiate(&ntlm_negotiate()), "application/soap+xml;charset=UTF-8", b"").len();
        let first_response = response(401, negotiate(&ntlm_challenge("SRV01", "srv01.corp.example")), b"").len();

        let winrm = parse(&cts[..first_request], &stc[..first_response]).unwrap();

        assert_eq!(winrm.authentication_scheme, Some("NTLM"));
        assert_eq!(winrm.user_name, None);
        assert_eq!(winrm.server_name, Some("SRV01".to_string()));
        assert_eq!(winrm.authentication, NOT_OBSERVED);
    }

    #[test]
    fn reads_the_name_of_basic_and_never_the_password() {
        let authorization = Some(format!("Basic {}", STANDARD.encode("administrator:hunter2:x")));
        let cts = request(authorization, "application/soap+xml;charset=UTF-8", b"<s:Envelope/>");

        let winrm = parse(&cts, &response(200, None, b"<s:Envelope/>")).unwrap();

        assert_eq!(winrm.authentication_scheme, Some("Basic"));
        assert_eq!(winrm.user_name, Some("administrator".to_string()));
        assert_eq!(winrm.authentication, SUCCEEDED);
        assert_eq!(winrm.message_encryption, Some(false));
        assert!(!format!("{:?}", winrm).contains("hunter2"));
    }

    #[test]
    fn reads_kerberos_without_a_name() {
        let mut token = vec![0x60, 0x82, 0x05, 0x00, 0x06, 0x06, 0x2b, 0x06, 0x01, 0x05, 0x05, 0x02, 0xa0, 0x82];
        token.extend([0x30, 0x0d, 0x06, 0x09]);
        token.extend(KERBEROS_OIDS[1]);
        token.extend([0x6e; 200]);

        let cts = request(negotiate(&token), ENCRYPTED, &[1; 10]);

        let accepted = parse(&cts, &response(200, None, b"")).unwrap();
        assert_eq!(accepted.authentication_scheme, Some("Kerberos"));
        assert_eq!(accepted.user_name, None);
        assert_eq!(accepted.authentication, SUCCEEDED);

        assert_eq!(parse(&cts, &response(401, None, b"")).unwrap().authentication, FAILED);
    }

    #[test]
    fn a_request_without_credentials_is_winrm_all_the_same() {
        let cts = request(None, "application/soap+xml;charset=UTF-8", b"<s:Envelope/>");

        let winrm = parse(&cts, &response(401, Some("Negotiate".to_string()), b"")).unwrap();

        assert_eq!(winrm.authentication_scheme, None);
        assert_eq!(winrm.authentication, NOT_OBSERVED);
    }

    #[test]
    fn waits_for_the_server() {
        let (cts, _) = ntlm_exchange(200);

        assert!(parse(&cts, b"").is_none());
        assert!(parse(&cts, b"HTTP/1.1 401").is_none());
    }

    #[test]
    fn survives_every_cut() {
        let (cts, stc) = ntlm_exchange(200);

        for length in 0..cts.len() {
            let _ = parse(&cts[..length], &stc);
        }
        for length in 0..stc.len() {
            let _ = parse(&cts, &stc[..length]);
        }
    }

    #[test]
    fn survives_broken_tokens() {
        let mut authenticate = ntlm_authenticate("CORP", "jdoe", "WKS");
        authenticate[40..44].copy_from_slice(&u32::MAX.to_le_bytes());
        authenticate[36..38].copy_from_slice(&u16::MAX.to_le_bytes());

        let cts = [
            request(negotiate(&authenticate), ENCRYPTED, b""),
            request(negotiate(&NTLM_SIGNATURE[..]), ENCRYPTED, b""),
            request(Some("Negotiate !!!not base64!!!".to_string()), ENCRYPTED, b""),
            request(Some("Basic".to_string()), ENCRYPTED, b"")
        ].concat();

        let stc = [response(200, None, b""), response(200, None, b""), response(200, None, b""), response(200, None, b"")].concat();

        let winrm = parse(&cts, &stc).unwrap();
        assert_eq!(winrm.user_name, None);
        assert_eq!(winrm.user_domain, Some("CORP".to_string()));
    }

    #[test]
    fn rejects_other_http() {
        assert!(parse(b"", b"").is_none());
        assert!(parse(b"GET /wsman HTTP/1.1\r\n\r\n", b"HTTP/1.1 200 OK\r\n\r\n").is_none());
        assert!(parse(b"POST /api/v1/items HTTP/1.1\r\n\r\n", b"HTTP/1.1 200 OK\r\n\r\n").is_none());
        assert!(parse(b"POST /wsman HTTP/1.1\r\n\r\n", b"SSH-2.0-OpenSSH\r\n\r\n").is_none());
        assert!(parse(b"POST /wsman", b"HTTP/1.1 200 OK\r\n\r\n").is_none());
        assert!(parse(b"POST /wsmanager/upload HTTP/1.1\r\n\r\n", b"HTTP/1.1 200 OK\r\n\r\n").is_none());
        assert!(parse(b"POST /api/wsman HTTP/1.1\r\n\r\n", b"HTTP/1.1 200 OK\r\n\r\n").is_none());
        assert!(parse(b"POST /%zzwsman HTTP/1.1\r\n\r\n", b"HTTP/1.1 200 OK\r\n\r\n").is_none());
    }

    #[test]
    fn reads_the_paths_a_server_takes_for_wsman() {
        let ok = b"HTTP/1.1 200 OK\r\n\r\n";

        for target in ["/wsman", "/WSMAN?PSVersion=5.1", "/wsman/SubscriptionManager/WEC", "/%77sman", "//wsman",
                       "/./wsman", "http://10.0.0.9:5985/wsman", "/wsman#x", "/wsma%6E"] {
            let request = format!("POST {} HTTP/1.1\r\nUser-Agent: Microsoft WinRM Client\r\n\r\n", target);
            assert!(parse(request.as_bytes(), ok).is_some(), "{}", target);
        }
    }

    #[test]
    fn another_request_first_does_not_hide_the_session() {
        let cts = b"OPTIONS / HTTP/1.1\r\nHost: x\r\n\r\nPOST /wsman HTTP/1.1\r\nUser-Agent: tool\x07\r\n\r\n";
        let stc = b"HTTP/1.1 200 OK\r\n\r\nHTTP/1.1 401 Unauthorized\r\n\r\n";

        let winrm = parse(cts, stc).unwrap();
        assert_eq!(winrm.path, "/wsman");
        assert_eq!(winrm.user_agent, Some("tool".to_string()));
    }

    #[test]
    fn an_interim_response_does_not_turn_a_refused_sign_in_into_a_success() {
        let cts = b"POST /wsman HTTP/1.1\r\nAuthorization: Basic YWxpY2U6c2VjcmV0\r\n\r\n";
        let stc = b"HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 401 Unauthorized\r\n\r\n";

        assert_eq!(parse(cts, stc).unwrap().authentication, FAILED);
    }
}
