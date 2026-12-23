use crate::protocols::detection::taggers::remote_access::{tcp_session, Attributes};
use crate::state::tables::tcp_table::TcpSession;
use crate::wired::packets::{RemoteAccessProtocol, RemoteAccessSession};

const MAX_FIELD_BYTES: usize = 64;

#[derive(Debug, PartialEq)]
pub struct RloginSession {
    pub client_user: String,
    pub server_user: String,
    pub terminal_type: Option<String>,
    pub terminal_speed: Option<u32>
}

pub fn tag(cts: &[u8], stc: &[u8], session: &TcpSession) -> Option<RemoteAccessSession> {
    let rlogin = parse(cts, stc)?;

    let attributes = Attributes::new()
        .text("client_user", Some(rlogin.client_user))
        .text("server_user", Some(rlogin.server_user))
        .text("terminal_type", rlogin.terminal_type)
        .number("terminal_speed", rlogin.terminal_speed.map(u64::from));

    Some(tcp_session(RemoteAccessProtocol::Rlogin, attributes, session))
}

/*
 * The client opens with a zero byte and three strings that each end in one: its user, the user on the server
 * and the terminal with its speed. The server answers with a zero byte. The remote shell protocol opens the
 * same way with a command in place of the terminal, which is why the terminal has to have a speed.
 */
pub fn parse(cts: &[u8], stc: &[u8]) -> Option<RloginSession> {
    if cts.first() != Some(&0) || stc.first() != Some(&0) {
        return None;
    }

    let mut fields = cts[1..].splitn(4, |b| *b == 0);
    let client_user = user(fields.next()?)?;
    let server_user = user(fields.next()?)?;
    let terminal = fields.next()?;
    // The last string has to have ended.
    fields.next()?;

    let (terminal_type, terminal_speed) = terminal_and_speed(terminal)?;

    Some(RloginSession { client_user, server_user, terminal_type, terminal_speed: Some(terminal_speed) })
}

fn user(field: &[u8]) -> Option<String> {
    if field.is_empty() || field.len() > MAX_FIELD_BYTES || !field.iter().all(|b| b.is_ascii_graphic()) {
        return None;
    }

    Some(String::from_utf8_lossy(field).to_string())
}

fn terminal_and_speed(field: &[u8]) -> Option<(Option<String>, u32)> {
    if field.len() > MAX_FIELD_BYTES || !field.iter().all(|b| b.is_ascii_graphic()) {
        return None;
    }

    let text = String::from_utf8_lossy(field);
    let (terminal, speed) = text.rsplit_once('/')?;

    if speed.is_empty() || speed.len() > 7 || !speed.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }

    let terminal = if terminal.is_empty() { None } else { Some(terminal.to_string()) };

    Some((terminal, speed.parse().ok()?))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_users_and_terminal() {
        let rlogin = parse(b"\0alice\0root\0xterm-256color/38400\0", b"\0").unwrap();

        assert_eq!(rlogin, RloginSession {
            client_user: "alice".to_string(),
            server_user: "root".to_string(),
            terminal_type: Some("xterm-256color".to_string()),
            terminal_speed: Some(38400)
        });
    }

    #[test]
    fn reads_a_terminal_without_a_name() {
        let rlogin = parse(b"\0alice\0root\0/9600\0", b"\0Password: ").unwrap();

        assert_eq!(rlogin.terminal_type, None);
        assert_eq!(rlogin.terminal_speed, Some(9600));
    }

    #[test]
    fn waits_for_the_server_and_the_end_of_the_strings() {
        assert!(parse(b"\0alice\0root\0xterm/38400\0", b"").is_none());
        assert!(parse(b"\0alice\0root\0xterm/38400", b"\0").is_none());
        assert!(parse(b"\0alice\0ro", b"\0").is_none());
    }

    #[test]
    fn rejects_the_remote_shell_and_other_streams() {
        // rsh without a second channel: a command where the terminal would be.
        assert!(parse(b"\0alice\0root\0ls -la /tmp\0", b"\0").is_none());
        assert!(parse(b"\0alice\0root\0uptime\0", b"\0").is_none());

        assert!(parse(b"\0\0root\0xterm/38400\0", b"\0").is_none());
        assert!(parse(b"\0alice\0root\0xterm/fast\0", b"\0").is_none());
        assert!(parse(b"\0al ice\0root\0xterm/38400\0", b"\0").is_none());
        assert!(parse(b"\0alice\0root\0xterm/38400\0", b"\x01").is_none());
        assert!(parse(b"alice\0root\0xterm/38400\0", b"\0").is_none());
        assert!(parse(&[0u8; 64], &[0u8; 8]).is_none());
        assert!(parse(b"", b"").is_none());

        let long = [b'a'; 100];
        assert!(parse(&[b"\0".as_slice(), &long[..], b"\0root\0xterm/38400\0"].concat(), b"\0").is_none());
    }
}
