use byteorder::{BigEndian, ByteOrder};
use crate::protocols::detection::taggers::remote_access::{limited, tcp_session, Attributes};
use crate::helpers::encoding::printable;
use crate::state::tables::tcp_table::TcpSession;
use crate::wired::packets::{RemoteAccessProtocol, RemoteAccessSession};

const IAC: u8 = 255;
const DONT: u8 = 254;
const DO: u8 = 253;
const WONT: u8 = 252;
const WILL: u8 = 251;
const SB: u8 = 250;
const SE: u8 = 240;

const OPTION_ECHO: u8 = 1;
const OPTION_TERMINAL_TYPE: u8 = 24;
const OPTION_WINDOW_SIZE: u8 = 31;
const OPTION_NEW_ENVIRONMENT: u8 = 39;

const ENVIRONMENT_VAR: u8 = 0;
const ENVIRONMENT_VALUE: u8 = 1;
const ENVIRONMENT_ESC: u8 = 2;
const ENVIRONMENT_USERVAR: u8 = 3;

const MAX_STREAM_BYTES: usize = 8192;
const MAX_TEXT_BEFORE_NEGOTIATION: usize = 512;
const MAX_SUBNEGOTIATION_BYTES: usize = 512;
const MAX_PROMPT_POSITION: usize = 4096;
const MAX_NAME_CHARACTERS: usize = 64;
const ESTABLISHING_NEGOTIATIONS: usize = 2;

const LOGIN_PROMPTS: &[&[u8]] = &[b"login:", b"username:", b"user name:", b"user:", b"account:"];
const PASSWORD_PROMPTS: &[&[u8]] = &[b"password:", b"passcode:", b"password for"];

#[derive(Debug, PartialEq)]
pub struct TelnetSession {
    pub banner: Option<String>,
    pub login_name: Option<String>,
    pub terminal_type: Option<String>,
    pub terminal_width: Option<u16>,
    pub terminal_height: Option<u16>
}

#[derive(Debug, Default)]
struct Stream {
    text: Vec<u8>,
    negotiations: Vec<(u8, u8)>,
    subnegotiations: Vec<(u8, Vec<u8>)>,
    malformed: bool,
    // Held something that is no Telnet after the stream was taken for Telnet.
    irregular: bool
}

pub fn tag(cts: &[u8], stc: &[u8], session: &TcpSession) -> Option<RemoteAccessSession> {
    let telnet = parse(cts, stc)?;

    let attributes = Attributes::new()
        .text("banner", telnet.banner)
        .text("login_name", telnet.login_name)
        .text("terminal_type", telnet.terminal_type)
        .number("terminal_width", telnet.terminal_width.map(u64::from))
        .number("terminal_height", telnet.terminal_height.map(u64::from));

    Some(tcp_session(RemoteAccessProtocol::Telnet, attributes, session))
}

/*
 * A session is Telnet when the server negotiates options before it sends anything but text, and either goes on
 * negotiating or the client negotiates as well. A server that only ever sends text is not recognized: nothing
 * in such a stream tells it from any other line based protocol.
 *
 * Servers skip commands they do not know, so a stream stays Telnet when one shows up after the server negotiated
 * twice. Before that, anything that is no Telnet means another protocol.
 */
pub fn parse(cts: &[u8], stc: &[u8]) -> Option<TelnetSession> {
    let head = &stc[..stc.len().min(MAX_TEXT_BEFORE_NEGOTIATION + 1)];
    let first_command = head.iter().position(|b| *b == IAC)?;
    if !head[..first_command].iter().all(|b| is_terminal_text(*b)) {
        return None;
    }

    let server = decode(stc, ESTABLISHING_NEGOTIATIONS);
    // The byte order mark of UTF-16 text reads as a refusal of an option. A server opens with what it wants.
    if server.malformed || !server.negotiations.iter().any(|(command, _)| *command == WILL || *command == DO) {
        return None;
    }

    let client = decode(cts, 0);

    if server.negotiations.len() < ESTABLISHING_NEGOTIATIONS
        && (server.irregular || client.irregular
            || (client.negotiations.is_empty() && client.subnegotiations.is_empty())) {
        return None;
    }

    let server_echoes = server.negotiations.contains(&(WILL, OPTION_ECHO));
    let (banner, login_name) = read_login(&server.text, &client.text, server_echoes, !cts.is_empty());

    let window_size = client.subnegotiations.iter()
        .find(|(option, content)| *option == OPTION_WINDOW_SIZE && content.len() == 4)
        .map(|(_, content)| (BigEndian::read_u16(&content[0..2]), BigEndian::read_u16(&content[2..4])));

    Some(TelnetSession {
        banner,
        login_name: login_name.or_else(|| environment_user(&client)),
        terminal_type: terminal_type(&client),
        terminal_width: window_size.map(|(width, _)| width).filter(|width| *width > 0),
        terminal_height: window_size.map(|(_, height)| height).filter(|height| *height > 0)
    })
}

// With fewer negotiations than given, what is no Telnet makes the stream malformed. After that it is skipped.
fn decode(stream: &[u8], strict_before: usize) -> Stream {
    let data = &stream[..stream.len().min(MAX_STREAM_BYTES)];
    let mut decoded = Stream::default();

    let mut i = 0;
    while i < data.len() {
        if data[i] != IAC {
            decoded.text.push(data[i]);
            i += 1;
            continue;
        }

        // A command that the stream ends in the middle of is read in a later run.
        let Some(&command) = data.get(i + 1) else { break };

        match command {
            IAC => {
                decoded.text.push(IAC);
                i += 2;
            },
            WILL | WONT | DO | DONT => {
                let Some(&option) = data.get(i + 2) else { break };
                decoded.negotiations.push((command, option));
                i += 3;
            },
            SB => {
                let Some(&option) = data.get(i + 2) else { break };
                match read_subnegotiation(&data[i + 3..]) {
                    Subnegotiation::Complete(content, length) => {
                        decoded.subnegotiations.push((option, content));
                        i += 3 + length;
                    },
                    Subnegotiation::Incomplete => break,
                    Subnegotiation::Malformed => {
                        if decoded.negotiations.len() < strict_before {
                            decoded.malformed = true;
                        } else {
                            decoded.irregular = true;
                        }
                        break;
                    }
                }
            },
            241..=249 => i += 2,
            _ => {
                if decoded.negotiations.len() < strict_before {
                    decoded.malformed = true;
                    break;
                }

                decoded.irregular = true;
                i += 2;
            }
        }
    }

    decoded
}

enum Subnegotiation {
    // Content and the number of bytes it took in the stream, with its end.
    Complete(Vec<u8>, usize),
    Incomplete,
    Malformed
}

fn read_subnegotiation(data: &[u8]) -> Subnegotiation {
    let mut content = Vec::new();

    let mut i = 0;
    while i < data.len() {
        if content.len() > MAX_SUBNEGOTIATION_BYTES {
            return Subnegotiation::Malformed;
        }

        if data[i] != IAC {
            content.push(data[i]);
            i += 1;
            continue;
        }

        match data.get(i + 1) {
            Some(&SE) => return Subnegotiation::Complete(content, i + 2),
            Some(&IAC) => {
                content.push(IAC);
                i += 2;
            },
            Some(_) => return Subnegotiation::Malformed,
            None => return Subnegotiation::Incomplete
        }
    }

    Subnegotiation::Incomplete
}

/*
 * The banner is what the server wrote before it first asked for a name or a password. The login name is what
 * the server echoed after it asked for a name, or the first line of the client where the server does not echo.
 * Nothing is read after a password prompt, and nothing a client typed at a prompt that does not ask for a name.
 *
 * The first line of the client is what it typed at the first prompt of the server. It is only taken for the name
 * when nothing before the name prompt looks like a prompt, because not every prompt for a secret is known here.
 */
fn read_login(server_text: &[u8],
              client_text: &[u8],
              server_echoes: bool,
              client_seen: bool) -> (Option<String>, Option<String>) {
    let scanned = &server_text[..server_text.len().min(MAX_PROMPT_POSITION)];
    let lowercase = scanned.to_ascii_lowercase();

    let login_prompt = first_prompt(&lowercase, LOGIN_PROMPTS);
    let password_prompt = first_prompt(&lowercase, PASSWORD_PROMPTS);

    let first = match (login_prompt, password_prompt) {
        (Some(login), Some(password)) => Some(login.0.min(password.0)),
        (Some(login), None) => Some(login.0),
        (None, Some(password)) => Some(password.0),
        (None, None) => None
    };

    let banner = match first {
        Some(position) => readable(&scanned[..position]),
        // Without a prompt, text of the server can only be told from the output of commands while the client
        // has not typed anything. That is not known when nothing of the client was captured.
        None if client_seen && client_text.is_empty() => readable(scanned),
        None => None
    };

    let login_name = match (login_prompt, password_prompt) {
        (Some((start, end)), password) if password.is_none_or(|p| start < p.0) => {
            // A password prompt on the line of the name prompt ends what the server echoed of the name.
            let echoed = match password {
                Some((position, _)) if !scanned[end..position].iter().any(|b| *b == b'\r' || *b == b'\n') => {
                    Some(scanned[end..position].to_vec())
                },
                _ => echoed_line(&scanned[end..])
            };

            match echoed {
                Some(line) if !line.trim_ascii().is_empty() => name(&line),
                _ if server_echoes || asked_before(&scanned[..start]) => None,
                _ => first_line(client_text).and_then(|line| name(&line))
            }
        },
        _ => None
    };

    (banner, login_name)
}

// Start and end of the prompt that comes first.
fn first_prompt(lowercase: &[u8], prompts: &[&[u8]]) -> Option<(usize, usize)> {
    prompts.iter()
        .filter_map(|prompt| {
            lowercase.windows(prompt.len())
                .position(|window| window == *prompt)
                .map(|position| (position, position + prompt.len()))
        })
        .min()
}

// A line that ends like a prompt.
fn asked_before(text: &[u8]) -> bool {
    text.split(|b| *b == b'\r' || *b == b'\n')
        .filter_map(|line| line.trim_ascii_end().last())
        .any(|last| matches!(last, b':' | b'>' | b'?' | b'#' | b'$' | b'%'))
}

// The rest of the line after a prompt, once the line is complete.
fn echoed_line(after_prompt: &[u8]) -> Option<Vec<u8>> {
    let end = after_prompt.iter().position(|b| *b == b'\r' || *b == b'\n')?;
    Some(after_prompt[..end].to_vec())
}

fn first_line(text: &[u8]) -> Option<Vec<u8>> {
    let end = text.iter().position(|b| *b == b'\r' || *b == b'\n')?;
    Some(text[..end].to_vec())
}

fn name(line: &[u8]) -> Option<String> {
    let name = printable(&without_escape_sequences(&edited(line)));
    let name = name.trim();

    if name.is_empty() || name.chars().count() > MAX_NAME_CHARACTERS || name.chars().any(char::is_whitespace) {
        return None;
    }

    Some(name.to_string())
}

// A line as it stands after the backspaces in it.
fn edited(line: &[u8]) -> Vec<u8> {
    let mut edited = Vec::with_capacity(line.len());
    for byte in line {
        match byte {
            0x08 | 0x7f => { edited.pop(); },
            _ => edited.push(*byte)
        }
    }

    edited
}

fn readable(text: &[u8]) -> Option<String> {
    let spaced: Vec<u8> = without_escape_sequences(text).iter()
        .map(|b| if b.is_ascii_whitespace() || *b == 0 { b' ' } else { *b })
        .collect();

    let words: Vec<String> = printable(&spaced).split_whitespace().map(str::to_string).collect();

    limited(&words.join(" "))
}

fn without_escape_sequences(text: &[u8]) -> Vec<u8> {
    let mut cleaned = Vec::with_capacity(text.len());

    let mut i = 0;
    while i < text.len() {
        if text[i] != 0x1b {
            cleaned.push(text[i]);
            i += 1;
            continue;
        }

        if text.get(i + 1) == Some(&b'[') {
            // Parameters, then one final byte.
            i += 2;
            while i < text.len() && !(0x40..=0x7e).contains(&text[i]) {
                i += 1;
            }
            i += 1;
        } else {
            i += 2;
        }
    }

    cleaned
}

fn terminal_type(client: &Stream) -> Option<String> {
    client.subnegotiations.iter()
        .find(|(option, content)| *option == OPTION_TERMINAL_TYPE && content.first() == Some(&0))
        .and_then(|(_, content)| name(&content[1..]))
}

fn environment_user(client: &Stream) -> Option<String> {
    let (_, content) = client.subnegotiations.iter()
        .find(|(option, content)| {
            *option == OPTION_NEW_ENVIRONMENT && matches!(content.first(), Some(&0) | Some(&2))
        })?;

    let mut variables: Vec<(Vec<u8>, Vec<u8>)> = Vec::new();
    let mut in_value = false;

    let mut i = 1;
    while i < content.len() {
        match content[i] {
            ENVIRONMENT_VAR | ENVIRONMENT_USERVAR => {
                variables.push((Vec::new(), Vec::new()));
                in_value = false;
            },
            ENVIRONMENT_VALUE => in_value = true,
            byte => {
                let byte = if byte == ENVIRONMENT_ESC {
                    i += 1;
                    match content.get(i) {
                        Some(escaped) => *escaped,
                        None => break
                    }
                } else {
                    byte
                };

                if let Some((variable, value)) = variables.last_mut() {
                    if in_value { value.push(byte) } else { variable.push(byte) }
                }
            }
        }

        i += 1;
    }

    variables.iter()
        .find(|(variable, _)| variable == b"USER")
        .and_then(|(_, value)| name(value))
}

fn is_terminal_text(byte: u8) -> bool {
    matches!(byte, 0x20..=0x7e | b'\r' | b'\n' | b'\t' | 0x00 | 0x07 | 0x08 | 0x0c | 0x1b | 0x80..=0xfe)
}

#[cfg(test)]
mod tests {
    use super::*;

    const SERVER_NEGOTIATION: &[u8] = &[
        IAC, DO, 24, IAC, DO, 32, IAC, DO, 35, IAC, DO, 39,
        IAC, SB, 24, 1, IAC, SE,
        IAC, WILL, 3, IAC, DO, 1, IAC, DO, 31, IAC, WILL, 1
    ];

    const CLIENT_NEGOTIATION: &[u8] = &[
        IAC, WILL, 24, IAC, WONT, 32, IAC, WONT, 35, IAC, WILL, 39,
        IAC, SB, 24, 0, b'x', b't', b'e', b'r', b'm', b'-', b'2', b'5', b'6', b'c', b'o', b'l', b'o', b'r', IAC, SE,
        IAC, DO, 3, IAC, WONT, 1, IAC, WILL, 31,
        IAC, SB, 31, 0, 120, 0, 40, IAC, SE
    ];

    fn server(text: &[u8]) -> Vec<u8> {
        [SERVER_NEGOTIATION, text].concat()
    }

    fn client(text: &[u8]) -> Vec<u8> {
        [CLIENT_NEGOTIATION, text].concat()
    }

    #[test]
    fn reads_login_of_an_echoing_server() {
        let stc = server(b"\r\nDebian GNU/Linux 12\r\ndebian login: alice\r\nPassword: \r\nLast login: Sun\r\n$ ");
        let cts = client(b"alice\r\0hunter2\r\0");

        let telnet = parse(&cts, &stc).unwrap();

        assert_eq!(telnet.banner, Some("Debian GNU/Linux 12 debian".to_string()));
        assert_eq!(telnet.login_name, Some("alice".to_string()));
        assert_eq!(telnet.terminal_type, Some("xterm-256color".to_string()));
        assert_eq!(telnet.terminal_width, Some(120));
        assert_eq!(telnet.terminal_height, Some(40));
    }

    #[test]
    fn never_reads_what_was_typed_at_a_password_prompt() {
        let stc = server(b"\r\nUser Access Verification\r\n\r\nPassword: \r\nswitch>");
        let cts = client(b"hunter2\r\nenable\r\n");

        let telnet = parse(&cts, &stc).unwrap();

        assert_eq!(telnet.banner, Some("User Access Verification".to_string()));
        assert_eq!(telnet.login_name, None);
    }

    #[test]
    fn password_is_not_taken_for_a_name_when_the_name_prompt_comes_later() {
        let stc = server(b"Password: \r\nUsername: bob\r\n");
        let cts = client(b"hunter2\r\nbob\r\n");

        assert_eq!(parse(&cts, &stc).unwrap().login_name, None);
    }

    #[test]
    fn reads_the_client_line_when_the_server_does_not_echo() {
        let negotiation = [IAC, DO, 24, IAC, DO, 31];
        let stc = [&negotiation[..], b"Username: \r\nPassword: \r\n"].concat();
        let cts = client(b"carol\r\nhunter2\r\n");

        let telnet = parse(&cts, &stc).unwrap();

        assert_eq!(telnet.login_name, Some("carol".to_string()));
    }

    #[test]
    fn empty_name_at_an_echoing_server_is_no_name() {
        let stc = server(b"login: \r\nPassword: ");
        let cts = client(b"\r\0hunter2\r\0");

        assert_eq!(parse(&cts, &stc).unwrap().login_name, None);
    }

    #[test]
    fn waits_for_the_end_of_the_line() {
        let stc = server(b"login: ali");
        let cts = client(b"ali");

        assert_eq!(parse(&cts, &stc).unwrap().login_name, None);
    }

    #[test]
    fn applies_backspaces_of_the_echo() {
        let stc = server(b"login: alicw\x08 \x08e\r\nPassword: ");
        let cts = client(b"alicw\x7fe\r\0");

        assert_eq!(parse(&cts, &stc).unwrap().login_name, Some("alice".to_string()));
    }

    #[test]
    fn text_after_a_prompt_that_is_no_name_is_not_stored() {
        let stc = server(b"Last login: Sun Dec 20 from 10.0.0.1\r\n$ ");
        let cts = client(b"");

        assert_eq!(parse(&cts, &stc).unwrap().login_name, None);
    }

    #[test]
    fn reads_the_user_of_the_environment_when_no_name_was_asked_for() {
        let environment = [IAC, SB, 39, 0, 0, b'U', b'S', b'E', b'R', 1, b'd', b'a', b'v', b'e', IAC, SE];
        let stc = server(b"Password: ");
        let cts = [CLIENT_NEGOTIATION, &environment[..]].concat();

        assert_eq!(parse(&cts, &stc).unwrap().login_name, Some("dave".to_string()));
    }

    #[test]
    fn banner_without_prompt_only_before_the_client_typed() {
        let stc = server(b"\r\nBusyBox v1.36.1 built-in shell (ash)\r\n\r\n/ # ");

        assert_eq!(
            parse(&client(b""), &stc).unwrap().banner,
            Some("BusyBox v1.36.1 built-in shell (ash) / #".to_string())
        );

        let later = server(b"\r\nBusyBox v1.36.1 built-in shell (ash)\r\n\r\n/ # cat /etc/shadow\r\nroot:$6$\r\n");
        assert_eq!(parse(&client(b"cat /etc/shadow\r\n"), &later).unwrap().banner, None);
    }

    #[test]
    fn removes_escape_sequences_from_the_banner() {
        let stc = server(b"\x1b[2J\x1b[1;1H\x1b[31mRouter\x1b[0m OS\r\nlogin: ");

        assert_eq!(parse(&client(b""), &stc).unwrap().banner, Some("Router OS".to_string()));
    }

    #[test]
    fn accepts_text_before_the_negotiation() {
        let stc = [b"Welcome\r\n".as_slice(), SERVER_NEGOTIATION, b"login: "].concat();

        assert!(parse(&client(b""), &stc).is_some());
    }

    #[test]
    fn single_negotiation_needs_a_negotiating_client() {
        let stc = [&[IAC, WILL, 1][..], b"login: "].concat();

        assert!(parse(b"alice\r\n", &stc).is_none());
        assert!(parse(&[IAC, DO, 1], &stc).is_some());
    }

    #[test]
    fn rejects_streams_that_are_not_telnet() {
        assert!(parse(b"", b"").is_none());
        assert!(parse(b"GET / HTTP/1.1\r\n\r\n", b"HTTP/1.1 200 OK\r\n\r\n").is_none());
        assert!(parse(b"EHLO x\r\n", b"220 mail ESMTP\r\n250 ok\r\n").is_none());

        // SMB1 has 0xFF in its magic.
        assert!(parse(b"\x00\x00\x00\x2f\xffSMBr", b"\x00\x00\x00\x2f\xffSMBr\x00\x00").is_none());

        // Binary before the first command.
        assert!(parse(CLIENT_NEGOTIATION, &[&[0x01, 0x02][..], SERVER_NEGOTIATION].concat()).is_none());

        // A command byte that does not exist.
        assert!(parse(CLIENT_NEGOTIATION, &[IAC, 0x10, 0x01, IAC, WILL, 1]).is_none());

        // The first command only after too much text.
        let late = [&[b'a'; 600][..], SERVER_NEGOTIATION].concat();
        assert!(parse(CLIENT_NEGOTIATION, &late).is_none());
    }

    #[test]
    fn survives_truncated_commands() {
        for length in 0..SERVER_NEGOTIATION.len() {
            let _ = parse(CLIENT_NEGOTIATION, &SERVER_NEGOTIATION[..length]);
        }

        for length in 0..CLIENT_NEGOTIATION.len() {
            assert!(parse(&CLIENT_NEGOTIATION[..length], SERVER_NEGOTIATION).is_some());
        }
    }

    #[test]
    fn rejects_an_endless_subnegotiation() {
        let endless = [&[IAC, WILL, 1, IAC, SB, 24][..], &[b'a'; 2000][..]].concat();

        assert!(parse(CLIENT_NEGOTIATION, &endless).is_none());
    }

    #[test]
    fn a_secret_typed_at_an_unknown_prompt_is_not_taken_for_the_name() {
        let negotiation = [IAC, DO, 24, IAC, DO, 31];

        for prompts in [&b"Rack PDU 4\r\nAccess code> \r\nUser: \r\n"[..], b"PIN: \r\nlogin: \r\n", b"Kennwort:\r\nUsername: "] {
            let stc = [&negotiation[..], prompts].concat();
            let telnet = parse(&client(b"S3cr3t-Code-77\r\noperator\r\n"), &stc).unwrap();

            assert_eq!(telnet.login_name, None);
        }

        // Both prompts on one line, with and without an echoed name.
        let stc = [&negotiation[..], b"login: Password: "].concat();
        assert_eq!(parse(&client(b"dave\r\nhunter2\r\n"), &stc).unwrap().login_name, Some("dave".to_string()));
        let stc = server(b"login: erin Password: ");
        assert_eq!(parse(&client(b"erin\r\nhunter2\r\n"), &stc).unwrap().login_name, Some("erin".to_string()));
    }

    #[test]
    fn banner_without_prompt_needs_the_client_direction() {
        let stc = server(b"\r\nBusyBox v1.36.1 built-in shell (ash)\r\n\r\n/ # cat /etc/shadow\r\nroot:$6$\r\n");

        assert_eq!(parse(b"", &stc).unwrap().banner, None);
    }

    #[test]
    fn stays_telnet_when_something_else_follows_the_negotiation() {
        let stc = server(&[&[IAC, 0x01][..], b"login: alice\r\n", &[IAC, 0x10, IAC, SB, 24, IAC, 0x02]].concat());
        let cts = [&[IAC, 0x01][..], CLIENT_NEGOTIATION, b"alice\r\n"].concat();

        let telnet = parse(&cts, &stc).unwrap();
        assert_eq!(telnet.login_name, Some("alice".to_string()));
        assert_eq!(telnet.terminal_type, Some("xterm-256color".to_string()));

        // Not before the server negotiated twice.
        assert!(parse(CLIENT_NEGOTIATION, &[IAC, WILL, 1, IAC, 0x10, IAC, WILL, 3]).is_none());
        assert!(parse(&[IAC, 0x01, IAC, DO, 1], &[&[IAC, WILL, 1][..], b"login: "].concat()).is_none());
    }

    #[test]
    fn text_with_byte_order_marks_is_not_telnet() {
        let utf16 = [&[0xff, 0xfe][..], b"1\x002\x00", &[0xff, 0xfe], b"3\x00"].concat();

        assert!(parse(&utf16, &utf16).is_none());
    }

    #[test]
    fn limits_the_length_of_a_name() {
        let long = [b'a'; 100];
        let stc = server(&[b"login: ".as_slice(), &long[..], b"\r\n"].concat());

        assert_eq!(parse(&client(b""), &stc).unwrap().login_name, None);
    }
}
