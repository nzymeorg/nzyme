use serde_json::{Map, Value};
use crate::helpers::encoding::{printable, MAX_TEXT_CHARACTERS};
use crate::protocols::parsers::l4_key::L4Key;
use crate::protocols::parsers::tcp::tcp_tools::determine_tcp_session_state;
use crate::state::tables::tcp_table::TcpSession;
use crate::state::tables::udp_table::{UdpConversation, UdpConversationState};
use crate::wired::packets::{GenericConnectionStatus, RemoteAccessProtocol, RemoteAccessSession, RemoteAccessTransport};

pub mod ipmi_tagger;
pub mod rlogin_tagger;
pub mod telnet_tagger;
pub mod winrm_tagger;

pub const SUCCEEDED: &str = "Succeeded";
pub const FAILED: &str = "Failed";
pub const NOT_OBSERVED: &str = "NotObserved";


// What was read from a session. A value that was not read is left out.
#[derive(Debug, Default)]
pub struct Attributes {
    values: Map<String, Value>
}

impl Attributes {

    pub fn new() -> Self {
        Self::default()
    }

    pub fn text(mut self, name: &str, value: Option<String>) -> Self {
        if let Some(value) = value.filter(|v| !v.is_empty()) {
            self.values.insert(name.to_string(), Value::String(value));
        }
        self
    }

    pub fn number(mut self, name: &str, value: Option<u64>) -> Self {
        if let Some(value) = value {
            self.values.insert(name.to_string(), Value::from(value));
        }
        self
    }

    pub fn flag(mut self, name: &str, value: Option<bool>) -> Self {
        if let Some(value) = value {
            self.values.insert(name.to_string(), Value::Bool(value));
        }
        self
    }

}

pub fn tcp_session(protocol: RemoteAccessProtocol,
                   attributes: Attributes,
                   session: &TcpSession) -> RemoteAccessSession {
    let (connection_status, terminated_at) = determine_tcp_session_state(session);

    RemoteAccessSession {
        protocol,
        transport: RemoteAccessTransport::Tcp,
        attributes: attributes.values,
        connection_status,
        bytes_count: session.bytes_count(),
        session_key: session.session_key.clone(),
        source_mac: session.source_mac.clone(),
        destination_mac: session.destination_mac.clone(),
        source_address: session.source_address,
        destination_address: session.destination_address,
        source_port: session.source_port,
        destination_port: session.destination_port,
        established_at: session.start_time,
        terminated_at,
        most_recent_segment_time: session.most_recent_segment_time
    }
}

pub fn udp_session(protocol: RemoteAccessProtocol,
                   attributes: Attributes,
                   conversation: &UdpConversation) -> RemoteAccessSession {
    let connection_status = match conversation.state {
        UdpConversationState::Active => GenericConnectionStatus::Active,
        UdpConversationState::Closed => GenericConnectionStatus::Inactive
    };

    RemoteAccessSession {
        protocol,
        transport: RemoteAccessTransport::Udp,
        attributes: attributes.values,
        connection_status,
        bytes_count: conversation.bytes_count_rx + conversation.bytes_count_tx,
        session_key: L4Key::new(
            conversation.source_address,
            conversation.source_port,
            conversation.destination_address,
            conversation.destination_port
        ),
        source_mac: conversation.source_mac.clone(),
        destination_mac: conversation.destination_mac.clone(),
        source_address: conversation.source_address,
        destination_address: conversation.destination_address,
        source_port: conversation.source_port,
        destination_port: conversation.destination_port,
        established_at: conversation.start_time,
        terminated_at: conversation.end_time,
        most_recent_segment_time: conversation.most_recent_segment_time
    }
}

// Text a host on the network wrote, as it is stored: without control characters, trimmed and of limited length.
pub fn text(raw: &[u8]) -> Option<String> {
    limited(&printable(raw))
}

pub fn limited(text: &str) -> Option<String> {
    let text: String = text.trim().chars().take(MAX_TEXT_CHARACTERS).collect();
    let text = text.trim_end();

    if text.is_empty() { None } else { Some(text.to_string()) }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn leaves_out_what_was_not_read() {
        let attributes = Attributes::new()
            .text("a", Some("x".to_string()))
            .text("b", None)
            .text("c", Some(String::new()))
            .number("d", Some(7))
            .number("e", None)
            .flag("f", Some(false))
            .flag("g", None);

        let names: Vec<&String> = attributes.values.keys().collect();
        assert_eq!(names, vec!["a", "d", "f"]);
    }

    struct Random(u64);

    impl Random {
        fn next(&mut self) -> u64 {
            self.0 = self.0.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
            self.0 >> 33
        }

        fn below(&mut self, limit: usize) -> usize {
            (self.next() as usize) % limit.max(1)
        }

        // A seed that is cut, has bytes replaced and lengths blown up, or nothing but noise.
        fn stream(&mut self, seeds: &[&[u8]]) -> Vec<u8> {
            let mut stream = seeds[self.below(seeds.len())].to_vec();

            match self.below(5) {
                0 => stream.truncate(self.below(stream.len() + 1)),
                1 => {
                    for _ in 0..=self.below(6) {
                        let position = self.below(stream.len());
                        if let Some(byte) = stream.get_mut(position) {
                            *byte = [0x00, 0x01, 0x7f, 0x80, 0xff, self.next() as u8][self.below(6)];
                        }
                    }
                },
                2 => {
                    let extra = self.below(64);
                    stream.extend((0..extra).map(|_| self.next() as u8));
                },
                3 => stream = (0..self.below(96)).map(|_| self.next() as u8).collect(),
                _ => {}
            }

            stream
        }
    }

    const CLIENT_STREAMS: &[&[u8]] = &[
        b"\xff\xfb\x18\xff\xfb\x1f\xff\xfa\x1f\x00\x84\x00\x2b\xff\xf0\xff\xfa\x18\x00xterm\xff\xf0\xff\xfa\x27\x00\x00USER\x01root\xff\xf0operator\r\n",
        b"\x00jdoe\x00root\x00xterm/38400\x00ls\r",
        b"POST /wsman HTTP/1.1\r\nHost: h:5985\r\nUser-Agent: Client\r\nAuthorization: Negotiate TlRMTVNTUAADAAAAGAAYAEAAAAAYABgAWAAAAAoACgBwAAAACAAIAHoAAAAGAAYAggAAAAAAAACIAAAABYKIogAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAUABMAEEATgBUAGoAZABvAGUAVwBLAFMA\r\nContent-Length: 4\r\n\r\nbodyPOST /wsman HTTP/1.1\r\nAuthorization: Basic bG9jYWxhZG1pbjpwYXNz\r\nContent-Length: 0\r\n\r\n",
        b"\x06\x00\xff\x07\x06\x10\x00\x00\x00\x00\x00\x00\x00\x00\x20\x00\x00\x00\x00\x00\xa4\xa3\xa2\xa0\x00\x00\x00\x08\x01\x00\x00\x00\x01\x00\x00\x08\x01\x00\x00\x00\x02\x00\x00\x08\x01\x00\x00\x00",
        b"\x06\x00\xff\x07\x06\x12\x00\x00\x00\x00\x00\x00\x00\x00\x21\x00\x00\x00\x00\x00\x01\x02\x03\x04\x00\x01\x02\x03\x04\x05\x06\x07\x08\x09\x0a\x0b\x0c\x0d\x0e\x0f\x14\x00\x00\x05admin",
        b"\x06\x00\xff\x07\x00\x00\x00\x00\x00\x00\x00\x00\x00\x09\x20\x18\xc8\x81\x00\x38\x8e\x04\xb5"
    ];

    const SERVER_STREAMS: &[&[u8]] = &[
        b"\xff\xfd\x18\xff\xfd\x1f\xff\xfb\x01\xff\xfb\x03\xff\xfa\x18\x01\xff\xf0\r\nDebian GNU/Linux 12\r\nhost login: operator\r\nPassword: \r\n$ ",
        b"\x00Last login: today\r\n$ ",
        b"HTTP/1.1 401 Unauthorized\r\nWWW-Authenticate: Negotiate TlRMTVNTUAACAAAACgAKADgAAAAFgoriAQIDBAUGBwgAAAAAAAAAABwAHABCAAAACgB8TwAAAA9QAEwAQQBOAFQAAgAKAFAATABBAE4AVAABAAYASABNAEkAAAAAAA==\r\nContent-Length: 0\r\n\r\nHTTP/1.1 200 OK\r\nContent-Type: multipart/encrypted\r\nContent-Length: 2\r\n\r\nok",
        b"\x06\x00\xff\x07\x06\x11\x00\x00\x00\x00\x00\x00\x00\x00\x24\x00\x00\x00\x04\x00\xa4\xa3\xa2\xa0\x01\x02\x03\x04\x00\x00\x00\x08\x01\x00\x00\x00\x01\x00\x00\x08\x01\x00\x00\x00\x02\x00\x00\x08\x01\x00\x00\x00",
        b"\x06\x00\xff\x07\x06\x13\x00\x00\x00\x00\x00\x00\x00\x00\x08\x00\x00\x0d\x00\x00\xa4\xa3\xa2\xa0",
        b"\x06\x00\xff\x07\x00\x00\x00\x00\x00\x00\x00\x00\x00\x10\x81\x1c\x63\x20\x00\x38\x00\x01\x97\x04\x03\x00\x00\x00\x00\x09"
    ];

    // Whatever a peer sends, the parsers answer and never read past what they were given.
    #[test]
    fn parsers_survive_arbitrary_streams() {
        let rounds = std::env::var("REMOTE_ACCESS_PARSER_ROUNDS").ok()
            .and_then(|rounds| rounds.parse().ok())
            .unwrap_or(20_000);
        let mut random = Random(0x5eed);

        // The seeds are sessions the parsers read, so that the changed ones get past the first checks.
        assert!(telnet_tagger::parse(CLIENT_STREAMS[0], SERVER_STREAMS[0]).is_some());
        assert!(rlogin_tagger::parse(CLIENT_STREAMS[1], SERVER_STREAMS[1]).is_some());
        assert!(winrm_tagger::parse(CLIENT_STREAMS[2], SERVER_STREAMS[2]).is_some());
        assert!(matches!(
            ipmi_tagger::parse(&[CLIENT_STREAMS[3], CLIENT_STREAMS[4]], &[SERVER_STREAMS[3], SERVER_STREAMS[4]]),
            Some(Some(_))
        ));

        for _ in 0..rounds {
            let cts = random.stream(CLIENT_STREAMS);
            let stc = random.stream(SERVER_STREAMS);

            let _ = telnet_tagger::parse(&cts, &stc);
            let _ = rlogin_tagger::parse(&cts, &stc);
            let _ = winrm_tagger::parse(&cts, &stc);

            let second_request = random.stream(CLIENT_STREAMS);
            let second_response = random.stream(SERVER_STREAMS);
            let _ = ipmi_tagger::parse(&[&cts, &second_request], &[&stc, &second_response]);
        }
    }

    #[test]
    fn limits_and_cleans_text() {
        assert_eq!(text(b"  hello\x07\x1b world \r\n"), Some("hello world".to_string()));
        assert_eq!(text(b" \r\n"), None);
        assert_eq!(text(&[b'a'; 400]).unwrap().len(), 255);
    }
}
