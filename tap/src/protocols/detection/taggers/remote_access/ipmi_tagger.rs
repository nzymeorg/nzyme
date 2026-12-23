use std::net::IpAddr;
use byteorder::{ByteOrder, LittleEndian};
use crate::protocols::detection::taggers::remote_access::{text, udp_session, Attributes, FAILED, NOT_OBSERVED, SUCCEEDED};
use crate::state::tables::udp_table::{UdpConversation, UdpConversationState};
use crate::wired::packets::{Datagram, RemoteAccessProtocol, RemoteAccessSession};

const RMCP_VERSION: u8 = 0x06;
const RMCP_CLASS_IPMI: u8 = 0x07;
const RMCP_HEADER_LENGTH: usize = 4;
const MAX_SETUP_DATAGRAM_BYTES: usize = 512;

const AUTH_TYPE_NONE: u8 = 0x00;
const AUTH_TYPE_RMCP_PLUS: u8 = 0x06;

const PAYLOAD_OPEN_SESSION_REQUEST: u8 = 0x10;
const PAYLOAD_OPEN_SESSION_RESPONSE: u8 = 0x11;
const PAYLOAD_RAKP_1: u8 = 0x12;
const PAYLOAD_RAKP_2: u8 = 0x13;
const PAYLOAD_RAKP_3: u8 = 0x14;
const PAYLOAD_RAKP_4: u8 = 0x15;

const NETFN_APPLICATION_REQUEST: u8 = 0x06;
const NETFN_APPLICATION_RESPONSE: u8 = 0x07;

const COMMAND_GET_CHANNEL_AUTHENTICATION_CAPABILITIES: u8 = 0x38;
const COMMAND_GET_SESSION_CHALLENGE: u8 = 0x39;
const COMMAND_ACTIVATE_SESSION: u8 = 0x3a;

const KIND_IN_SESSION: u16 = 0xffff;
const SETUP_ABANDONED: &str = "Setup Abandoned After RAKP 2";

#[derive(Debug, Default, PartialEq)]
pub struct IpmiSession {
    pub version: Option<&'static str>,
    pub user_name: Option<String>,
    pub privilege_level: Option<String>,
    pub authentication_algorithm: Option<String>,
    pub integrity_algorithm: Option<String>,
    pub confidentiality_algorithm: Option<String>,
    pub anonymous_login_enabled: Option<bool>,
    pub authentication: &'static str,
    pub failure_reason: Option<String>,
    // The controller sent its RAKP 2 and the console neither answered it nor went on.
    pub abandoned_after_rakp_2: bool
}

enum Payload<'a> {
    // Network function, command and data of an IPMI message that is not encrypted.
    Message(u8, u8, &'a [u8]),
    // Payload type and payload of the messages that set up a session of IPMI 2.0.
    Setup(u8, &'a [u8]),
    // Of a session that was set up: encrypted, or with the ID of a session.
    InSession,
    // Of a type that is not read.
    Other
}

/*
 * The messages that set up a session, kept apart from the buffers of the conversation: a client can fill those
 * with other datagrams before it starts a session, and the controller answers all the same. The first datagram of
 * every kind is kept for each sender, so a conversation holds a fixed number of them.
 */
#[derive(Debug, Clone, Default)]
pub struct IpmiSetupState {
    datagrams: Vec<(IpAddr, u16, u16, Vec<u8>)>
}

impl IpmiSetupState {

    fn of_sender(&self, address: IpAddr, port: u16) -> Vec<&[u8]> {
        self.datagrams.iter()
            .filter(|(a, p, _, _)| *a == address && *p == port)
            .map(|(_, _, _, datagram)| datagram.as_slice())
            .collect()
    }

}

// Called for every datagram of a conversation, the first included.
pub fn observe(state: &mut Option<Box<IpmiSetupState>>, datagram: &Datagram) {
    let data = &datagram.payload;
    if data.len() > MAX_SETUP_DATAGRAM_BYTES || !data.starts_with(&[RMCP_VERSION, 0x00, 0xff, RMCP_CLASS_IPMI]) {
        return;
    }

    let kind = match payload(data) {
        Some(Payload::Message(function @ (NETFN_APPLICATION_REQUEST | NETFN_APPLICATION_RESPONSE),
                              command @ (COMMAND_GET_CHANNEL_AUTHENTICATION_CAPABILITIES
                                         | COMMAND_GET_SESSION_CHALLENGE
                                         | COMMAND_ACTIVATE_SESSION), _)) => ((function as u16) << 8) | command as u16,
        Some(Payload::Setup(kind, _)) => kind as u16,
        Some(Payload::InSession) => KIND_IN_SESSION,
        _ => return
    };

    let state = state.get_or_insert_with(Default::default);
    let known = state.datagrams.iter()
        .any(|(a, p, k, _)| *a == datagram.source_address && *p == datagram.source_port && *k == kind);

    if !known {
        state.datagrams.push((datagram.source_address, datagram.source_port, kind, data.clone()));
    }
}

pub fn tag(conversation: &UdpConversation) -> Option<Option<RemoteAccessSession>> {
    let client: Vec<&[u8]> = conversation.datagrams_client_to_server.iter().map(Vec::as_slice).collect();
    let server: Vec<&[u8]> = conversation.datagrams_server_to_client.iter().map(Vec::as_slice).collect();

    let set_up = conversation.ipmi_setup.as_ref().and_then(|setup| {
        let requests = setup.of_sender(conversation.source_address, conversation.source_port);
        let responses = setup.of_sender(conversation.destination_address, conversation.destination_port);

        parse(&requests, &responses).flatten()
    });

    // A session that was set up is one, whatever else the two sockets exchanged.
    let ipmi = match set_up {
        Some(session) => Some(session),
        None => parse(&client, &server)?
    };

    Some(ipmi.map(|mut ipmi| {
        /*
         * RAKP 2 holds the controller's proof that it knows the password. A console that finds the proof wrong
         * sends nothing more, and so does one that only came to collect it. A console that is still busy looks
         * the same until the conversation has ended.
         */
        if ipmi.abandoned_after_rakp_2 && conversation.state == UdpConversationState::Closed {
            ipmi.authentication = FAILED;
            ipmi.failure_reason = Some(SETUP_ABANDONED.to_string());
        }

        let attributes = Attributes::new()
            .text("version", ipmi.version.map(str::to_string))
            .text("user_name", ipmi.user_name)
            .text("privilege_level", ipmi.privilege_level)
            .text("authentication_algorithm", ipmi.authentication_algorithm)
            .text("integrity_algorithm", ipmi.integrity_algorithm)
            .text("confidentiality_algorithm", ipmi.confidentiality_algorithm)
            .flag("anonymous_login_enabled", ipmi.anonymous_login_enabled)
            .text("authentication", Some(ipmi.authentication.to_string()))
            .text("failure_reason", ipmi.failure_reason);

        udp_session(RemoteAccessProtocol::Ipmi, attributes, conversation)
    }))
}

/*
 * None when the datagrams are not IPMI over LAN. A conversation that is IPMI is only a session when it holds
 * the start of one and the management controller answered: the tap cuts a session into several conversations
 * when it pauses, and the later ones hold nothing that could be read.
 */
pub fn parse(client: &[&[u8]], server: &[&[u8]]) -> Option<Option<IpmiSession>> {
    if client.is_empty() {
        return None;
    }

    let requests: Vec<Payload> = client.iter().map(|d| payload(d)).collect::<Option<_>>()?;
    let responses: Vec<Payload> = server.iter().map(|d| payload(d)).collect::<Option<_>>()?;

    let mut ipmi = IpmiSession { authentication: NOT_OBSERVED, ..Default::default() };
    let mut started = false;
    let mut controller_proved = false;

    let console_went_on = requests.iter()
        .any(|request| matches!(request, Payload::Setup(PAYLOAD_RAKP_3, _) | Payload::InSession));

    for request in &requests {
        match request {
            Payload::Message(NETFN_APPLICATION_REQUEST, COMMAND_GET_CHANNEL_AUTHENTICATION_CAPABILITIES, _) => {
                started = true;
            },
            Payload::Message(NETFN_APPLICATION_REQUEST, COMMAND_GET_SESSION_CHALLENGE, data) if data.len() >= 17 => {
                started = true;
                ipmi.version = Some("1.5");
                ipmi.authentication_algorithm = Some(authentication_type(data[0]));
                ipmi.user_name = padded_text(&data[1..17]);
            },
            Payload::Message(NETFN_APPLICATION_REQUEST, COMMAND_ACTIVATE_SESSION, data) if data.len() >= 2 => {
                ipmi.privilege_level = privilege_level(data[1]);
            },
            Payload::Setup(PAYLOAD_OPEN_SESSION_REQUEST, data) if data.len() >= 32 => {
                started = true;
                ipmi.version = Some("2.0");
                ipmi.authentication_algorithm = Some(authentication_algorithm(data[12]));
                ipmi.integrity_algorithm = Some(integrity_algorithm(data[20]));
                ipmi.confidentiality_algorithm = Some(confidentiality_algorithm(data[28]));
            },
            Payload::Setup(PAYLOAD_RAKP_1, data) if data.len() >= 28 => {
                started = true;
                ipmi.version = Some("2.0");
                ipmi.privilege_level = privilege_level(data[24]);
                ipmi.user_name = data.get(28..28 + data[27] as usize).and_then(text);
            },
            Payload::Setup(PAYLOAD_RAKP_3, data) if data.len() >= 2 && data[1] != 0 => {
                ipmi.authentication = FAILED;
                ipmi.failure_reason = Some(status(data[1]));
            },
            _ => {}
        }
    }

    if !started || responses.is_empty() {
        return Some(None);
    }

    for response in &responses {
        match response {
            Payload::Message(NETFN_APPLICATION_RESPONSE, COMMAND_GET_CHANNEL_AUTHENTICATION_CAPABILITIES, data)
            if data.len() >= 4 && data[0] == 0 => {
                ipmi.anonymous_login_enabled = Some(data[3] & 0x01 != 0);
            },
            Payload::Message(NETFN_APPLICATION_RESPONSE, COMMAND_GET_SESSION_CHALLENGE, data)
            if !data.is_empty() && data[0] != 0 => {
                ipmi.authentication = FAILED;
                ipmi.failure_reason = Some(match data[0] {
                    0x81 => "Invalid User Name".to_string(),
                    0x82 => "Null User Name Not Enabled".to_string(),
                    code => completion_code(code)
                });
            },
            Payload::Message(NETFN_APPLICATION_RESPONSE, COMMAND_ACTIVATE_SESSION, data) if !data.is_empty() => {
                if data[0] == 0 {
                    ipmi.authentication = SUCCEEDED;
                    ipmi.failure_reason = None;
                } else {
                    ipmi.authentication = FAILED;
                    ipmi.failure_reason = Some(completion_code(data[0]));
                }
            },
            Payload::Setup(PAYLOAD_OPEN_SESSION_RESPONSE, data) if data.len() >= 2 => {
                if data[1] != 0 {
                    ipmi.authentication = FAILED;
                    ipmi.failure_reason = Some(status(data[1]));
                } else if data.len() >= 36 {
                    // What the controller chose of what was asked for.
                    ipmi.authentication_algorithm = Some(authentication_algorithm(data[16]));
                    ipmi.integrity_algorithm = Some(integrity_algorithm(data[24]));
                    ipmi.confidentiality_algorithm = Some(confidentiality_algorithm(data[32]));
                }
            },
            Payload::Setup(PAYLOAD_RAKP_2, data) if data.len() >= 2 => {
                if data[1] == 0 {
                    controller_proved = true;
                } else {
                    ipmi.authentication = FAILED;
                    ipmi.failure_reason = Some(status(data[1]));
                }
            },
            Payload::Setup(PAYLOAD_RAKP_4, data) if data.len() >= 2 => {
                if data[1] == 0 {
                    if ipmi.authentication == NOT_OBSERVED {
                        ipmi.authentication = SUCCEEDED;
                    }
                } else {
                    ipmi.authentication = FAILED;
                    ipmi.failure_reason = Some(status(data[1]));
                }
            },
            _ => {}
        }
    }

    ipmi.abandoned_after_rakp_2 = controller_proved && !console_went_on && ipmi.authentication == NOT_OBSERVED;

    Some(Some(ipmi))
}

// None when the datagram is not IPMI over LAN.
fn payload(datagram: &[u8]) -> Option<Payload<'_>> {
    if datagram.len() < RMCP_HEADER_LENGTH + 10
        || datagram[0] != RMCP_VERSION
        || datagram[1] != 0x00
        || datagram[2] != 0xff
        || datagram[3] != RMCP_CLASS_IPMI {
        return None;
    }

    let session = &datagram[RMCP_HEADER_LENGTH..];

    if session[0] == AUTH_TYPE_RMCP_PLUS {
        let payload_type = session[1];
        // An OEM payload names its vendor before the session.
        let header = if payload_type & 0x3f == 0x02 { 18 } else { 12 };

        let length = LittleEndian::read_u16(session.get(header - 2..header)?) as usize;
        let payload = session.get(header..header + length)?;

        // Encrypted payloads are not read, authenticated ones are followed by a trailer.
        if payload_type & 0x80 != 0 {
            return Some(Payload::InSession);
        }

        let session_id = &session[header - 10..header - 6];

        return Some(match payload_type & 0x3f {
            kind @ PAYLOAD_OPEN_SESSION_REQUEST..=PAYLOAD_RAKP_4 => {
                // The messages that set up a session are the whole datagram.
                if session.len() != header + length {
                    return None;
                }
                Payload::Setup(kind, payload)
            },
            _ if session_id != [0u8; 4] => Payload::InSession,
            0x00 => message(payload).unwrap_or(Payload::Other),
            _ => Payload::Other
        });
    }

    if !matches!(session[0], 0x00 | 0x01 | 0x02 | 0x04 | 0x05) {
        return None;
    }

    // Authentication type, sequence number and session ID, then a code where the type is not none.
    let header = if session[0] == AUTH_TYPE_NONE { 9 } else { 25 };
    let length = *session.get(header)? as usize;
    let body = session.get(header + 1..)?;

    // Some implementations pad the datagram by one byte.
    if body.len() != length && body.len() != length + 1 {
        return None;
    }

    Some(message(&body[..length]).unwrap_or(Payload::Other))
}

// Responder address, network function, checksum, requester address, sequence number, command, data, checksum.
fn message(message: &[u8]) -> Option<Payload<'_>> {
    if message.len() < 7 {
        return None;
    }

    if message[0].wrapping_add(message[1]).wrapping_add(message[2]) != 0 {
        return None;
    }

    Some(Payload::Message(message[1] >> 2, message[5], &message[6..message.len() - 1]))
}

fn padded_text(raw: &[u8]) -> Option<String> {
    let end = raw.iter().position(|b| *b == 0).unwrap_or(raw.len());
    text(&raw[..end])
}

fn privilege_level(level: u8) -> Option<String> {
    Some(match level & 0x0f {
        1 => "Callback",
        2 => "User",
        3 => "Operator",
        4 => "Administrator",
        5 => "OEM",
        _ => return None
    }.to_string())
}

fn authentication_type(kind: u8) -> String {
    match kind & 0x0f {
        0 => "None",
        1 => "MD2",
        2 => "MD5",
        4 => "Straight Password",
        5 => "OEM",
        other => return format!("Unknown ({})", other)
    }.to_string()
}

fn authentication_algorithm(algorithm: u8) -> String {
    match algorithm & 0x3f {
        0 => "RAKP-none",
        1 => "RAKP-HMAC-SHA1",
        2 => "RAKP-HMAC-MD5",
        3 => "RAKP-HMAC-SHA256",
        other => return format!("Unknown ({})", other)
    }.to_string()
}

fn integrity_algorithm(algorithm: u8) -> String {
    match algorithm & 0x3f {
        0 => "None",
        1 => "HMAC-SHA1-96",
        2 => "HMAC-MD5-128",
        3 => "MD5-128",
        4 => "HMAC-SHA256-128",
        other => return format!("Unknown ({})", other)
    }.to_string()
}

fn confidentiality_algorithm(algorithm: u8) -> String {
    match algorithm & 0x3f {
        0 => "None",
        1 => "AES-CBC-128",
        2 => "xRC4-128",
        3 => "xRC4-40",
        other => return format!("Unknown ({})", other)
    }.to_string()
}

fn status(code: u8) -> String {
    match code {
        0x01 => "Insufficient Resources",
        0x02 => "Invalid Session ID",
        0x03 => "Invalid Payload Type",
        0x04 => "Invalid Authentication Algorithm",
        0x05 => "Invalid Integrity Algorithm",
        0x06 => "No Matching Authentication Payload",
        0x07 => "No Matching Integrity Payload",
        0x08 => "Inactive Session ID",
        0x09 => "Invalid Role",
        0x0a => "Unauthorized Role Or Privilege Level",
        0x0b => "Insufficient Resources For Role",
        0x0c => "Invalid Name Length",
        0x0d => "Unauthorized Name",
        0x0e => "Unauthorized GUID",
        0x0f => "Invalid Integrity Check Value",
        0x10 => "Invalid Confidentiality Algorithm",
        0x11 => "No Matching Cipher Suite",
        0x12 => "Illegal Parameter",
        other => return format!("Status {:#04x}", other)
    }.to_string()
}

fn completion_code(code: u8) -> String {
    match code {
        0x81 => "No Session Slot Available".to_string(),
        0x82 => "No Slot Available For User".to_string(),
        0x83 => "No Slot Available For Privilege Level".to_string(),
        0x84 => "Session Sequence Number Out Of Range".to_string(),
        0x85 => "Invalid Session ID".to_string(),
        0x86 => "Privilege Level Exceeds Limit".to_string(),
        0xd4 => "Insufficient Privilege Level".to_string(),
        other => format!("Completion Code {:#04x}", other)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn rmcp(session: &[u8]) -> Vec<u8> {
        [&[RMCP_VERSION, 0x00, 0xff, RMCP_CLASS_IPMI][..], session].concat()
    }

    fn ipmi_message(netfn: u8, command: u8, data: &[u8]) -> Vec<u8> {
        let mut message = vec![0x20, netfn << 2];
        message.push(0u8.wrapping_sub(message[0]).wrapping_sub(message[1]));
        message.extend([0x81, 0x04, command]);
        message.extend(data);
        let sum = message[3..].iter().fold(0u8, |sum, b| sum.wrapping_add(*b));
        message.push(0u8.wrapping_sub(sum));
        message
    }

    fn v15(auth_type: u8, netfn: u8, command: u8, data: &[u8]) -> Vec<u8> {
        let message = ipmi_message(netfn, command, data);

        let mut session = vec![auth_type];
        session.extend([0u8; 8]);
        if auth_type != 0 {
            session.extend([0xCC; 16]);
        }
        session.push(message.len() as u8);
        session.extend(message);
        rmcp(&session)
    }

    fn v20(payload_type: u8, payload: &[u8]) -> Vec<u8> {
        let mut session = vec![AUTH_TYPE_RMCP_PLUS, payload_type];
        session.extend([0u8; 8]);
        session.extend((payload.len() as u16).to_le_bytes());
        session.extend(payload);
        rmcp(&session)
    }

    fn capabilities_request() -> Vec<u8> {
        v15(0, NETFN_APPLICATION_REQUEST, COMMAND_GET_CHANNEL_AUTHENTICATION_CAPABILITIES, &[0x8e, 0x04])
    }

    fn capabilities_response(status_flags: u8) -> Vec<u8> {
        v15(0, NETFN_APPLICATION_RESPONSE, COMMAND_GET_CHANNEL_AUTHENTICATION_CAPABILITIES,
            &[0x00, 0x01, 0x80, status_flags, 0x03, 0, 0, 0, 0])
    }

    fn open_session_request() -> Vec<u8> {
        let mut payload = vec![0x00, 0x00, 0x00, 0x00, 0xa4, 0xa3, 0xa2, 0xa0];
        payload.extend([0x00, 0x00, 0x00, 0x08, 0x01, 0x00, 0x00, 0x00]);
        payload.extend([0x01, 0x00, 0x00, 0x08, 0x01, 0x00, 0x00, 0x00]);
        payload.extend([0x02, 0x00, 0x00, 0x08, 0x01, 0x00, 0x00, 0x00]);
        v20(PAYLOAD_OPEN_SESSION_REQUEST, &payload)
    }

    fn open_session_response(authentication: u8) -> Vec<u8> {
        let mut payload = vec![0x00, 0x00, 0x04, 0x00, 0xa4, 0xa3, 0xa2, 0xa0, 0x01, 0x02, 0x03, 0x04];
        payload.extend([0x00, 0x00, 0x00, 0x08, authentication, 0x00, 0x00, 0x00]);
        payload.extend([0x01, 0x00, 0x00, 0x08, 0x01, 0x00, 0x00, 0x00]);
        payload.extend([0x02, 0x00, 0x00, 0x08, 0x01, 0x00, 0x00, 0x00]);
        v20(PAYLOAD_OPEN_SESSION_RESPONSE, &payload)
    }

    fn rakp_1(user: &[u8]) -> Vec<u8> {
        let mut payload = vec![0x00, 0x00, 0x00, 0x00, 0x01, 0x02, 0x03, 0x04];
        payload.extend([0x5a; 16]);
        payload.extend([0x14, 0x00, 0x00, user.len() as u8]);
        payload.extend(user);
        v20(PAYLOAD_RAKP_1, &payload)
    }

    fn rakp(kind: u8, status: u8, code_length: usize) -> Vec<u8> {
        let mut payload = vec![0x00, status, 0x00, 0x00, 0xa4, 0xa3, 0xa2, 0xa0];
        if status == 0 {
            payload.extend(vec![0xee; code_length]);
        }
        v20(kind, &payload)
    }

    fn slices(datagrams: &[Vec<u8>]) -> Vec<&[u8]> {
        datagrams.iter().map(Vec::as_slice).collect()
    }

    fn datagram(from: (&str, u16), to: (&str, u16), payload: Vec<u8>) -> Datagram {
        let (source_address, destination_address) = (from.0.parse().unwrap(), to.0.parse().unwrap());

        Datagram {
            session_key: crate::protocols::parsers::l4_key::L4Key::new(source_address, from.1, destination_address, to.1),
            source_mac: None,
            destination_mac: None,
            source_address,
            destination_address,
            source_port: from.1,
            destination_port: to.1,
            payload,
            size: 82,
            timestamp: chrono::Utc::now(),
            tags: std::sync::Mutex::new(std::collections::HashSet::new())
        }
    }

    #[test]
    fn keeps_the_start_of_a_session_whatever_else_the_sockets_exchange() {
        let console = ("10.0.0.5", 40000);
        let controller = ("10.0.0.9", 623);
        let mut state = None;

        // An ASF presence ping, something that is not RMCP at all, and more requests than a buffer holds.
        observe(&mut state, &datagram(console, controller, b"\x06\x00\xff\x06\x00\x00\x11\xbe\x80\x00\x00\x00".to_vec()));
        observe(&mut state, &datagram(console, controller, vec![0; 20]));
        for _ in 0..40 {
            observe(&mut state, &datagram(console, controller, capabilities_request()));
            observe(&mut state, &datagram(controller, console, capabilities_response(0x01)));
        }

        observe(&mut state, &datagram(console, controller, open_session_request()));
        observe(&mut state, &datagram(controller, console, open_session_response(1)));
        observe(&mut state, &datagram(console, controller, rakp_1(b"admin")));
        observe(&mut state, &datagram(console, controller, rakp_1(b"decoy")));
        observe(&mut state, &datagram(controller, console, rakp(PAYLOAD_RAKP_2, 0, 52)));
        observe(&mut state, &datagram(console, controller, rakp(PAYLOAD_RAKP_3, 0, 20)));
        observe(&mut state, &datagram(controller, console, rakp(PAYLOAD_RAKP_4, 0, 12)));
        observe(&mut state, &datagram(console, controller, vec![0x06; 2000]));

        let state = state.unwrap();
        assert_eq!(state.datagrams.len(), 8);

        let requests = state.of_sender(console.0.parse().unwrap(), console.1);
        let responses = state.of_sender(controller.0.parse().unwrap(), controller.1);
        let ipmi = parse(&requests, &responses).unwrap().unwrap();

        assert_eq!(ipmi.user_name, Some("admin".to_string()));
        assert_eq!(ipmi.authentication, SUCCEEDED);
        assert_eq!(ipmi.anonymous_login_enabled, Some(true));
    }

    #[test]
    fn reads_an_accepted_session_of_version_2() {
        let client = [capabilities_request(), open_session_request(), rakp_1(b"admin"), rakp(PAYLOAD_RAKP_3, 0, 20)];
        let server = [capabilities_response(0x04), open_session_response(1), rakp(PAYLOAD_RAKP_2, 0, 52), rakp(PAYLOAD_RAKP_4, 0, 12)];

        let ipmi = parse(&slices(&client), &slices(&server)).unwrap().unwrap();

        assert_eq!(ipmi, IpmiSession {
            version: Some("2.0"),
            user_name: Some("admin".to_string()),
            privilege_level: Some("Administrator".to_string()),
            authentication_algorithm: Some("RAKP-HMAC-SHA1".to_string()),
            integrity_algorithm: Some("HMAC-SHA1-96".to_string()),
            confidentiality_algorithm: Some("AES-CBC-128".to_string()),
            anonymous_login_enabled: Some(false),
            authentication: SUCCEEDED,
            failure_reason: None,
            abandoned_after_rakp_2: false
        });
    }

    #[test]
    fn reads_a_name_the_controller_does_not_know() {
        let client = [capabilities_request(), open_session_request(), rakp_1(b"nobody")];
        let server = [capabilities_response(0x04), open_session_response(1), rakp(PAYLOAD_RAKP_2, 0x0d, 0)];

        let ipmi = parse(&slices(&client), &slices(&server)).unwrap().unwrap();

        assert_eq!(ipmi.user_name, Some("nobody".to_string()));
        assert_eq!(ipmi.authentication, FAILED);
        assert_eq!(ipmi.failure_reason, Some("Unauthorized Name".to_string()));
    }

    #[test]
    fn reads_a_password_the_controller_refuses() {
        let client = [open_session_request(), rakp_1(b"admin"), rakp(PAYLOAD_RAKP_3, 0, 20)];
        let server = [open_session_response(1), rakp(PAYLOAD_RAKP_2, 0, 52), rakp(PAYLOAD_RAKP_4, 0x0f, 0)];

        let ipmi = parse(&slices(&client), &slices(&server)).unwrap().unwrap();

        assert_eq!(ipmi.authentication, FAILED);
        assert_eq!(ipmi.failure_reason, Some("Invalid Integrity Check Value".to_string()));
    }

    #[test]
    fn reads_a_password_the_console_finds_wrong() {
        let client = [open_session_request(), rakp_1(b"admin"), rakp(PAYLOAD_RAKP_3, 0x0f, 0)];
        let server = [open_session_response(1), rakp(PAYLOAD_RAKP_2, 0, 52)];

        assert_eq!(parse(&slices(&client), &slices(&server)).unwrap().unwrap().authentication, FAILED);
    }

    #[test]
    fn knows_a_console_that_left_after_the_proof_of_the_controller() {
        let client = [capabilities_request(), open_session_request(), rakp_1(b"admin")];
        let server = [capabilities_response(0x04), open_session_response(1), rakp(PAYLOAD_RAKP_2, 0, 52)];

        let ipmi = parse(&slices(&client), &slices(&server)).unwrap().unwrap();
        assert_eq!(ipmi.authentication, NOT_OBSERVED);
        assert!(ipmi.abandoned_after_rakp_2);

        // No RAKP 2, a refused one, an answer to it, or a session that went on without the answer being seen.
        let unanswered = parse(&slices(&client), &slices(&server[..2])).unwrap().unwrap();
        assert!(!unanswered.abandoned_after_rakp_2);

        let refused = [capabilities_response(0x04), open_session_response(1), rakp(PAYLOAD_RAKP_2, 0x0d, 0)];
        assert!(!parse(&slices(&client), &slices(&refused)).unwrap().unwrap().abandoned_after_rakp_2);

        let mut answered = client.to_vec();
        answered.push(rakp(PAYLOAD_RAKP_3, 0, 20));
        assert!(!parse(&slices(&answered), &slices(&server)).unwrap().unwrap().abandoned_after_rakp_2);

        let mut in_session = v20(0xc0, &[0x99; 32]);
        in_session[6..10].copy_from_slice(&[0xa4, 0xa3, 0xa2, 0xa0]);
        let mut went_on = client.to_vec();
        went_on.push(in_session);
        assert!(!parse(&slices(&went_on), &slices(&server)).unwrap().unwrap().abandoned_after_rakp_2);
    }

    #[test]
    fn keeps_the_first_datagram_of_a_session_that_went_on() {
        let console = ("10.0.0.5", 40000);
        let controller = ("10.0.0.9", 623);
        let mut state = None;

        let mut plain = v20(0x00, &ipmi_message(NETFN_APPLICATION_REQUEST, 0x3b, &[0x04]));
        plain[6..10].copy_from_slice(&[0xa4, 0xa3, 0xa2, 0xa0]);

        observe(&mut state, &datagram(console, controller, rakp_1(b"admin")));
        observe(&mut state, &datagram(controller, console, rakp(PAYLOAD_RAKP_2, 0, 52)));
        for _ in 0..10 {
            observe(&mut state, &datagram(console, controller, plain.clone()));
            observe(&mut state, &datagram(console, controller, v20(0xc0, &[0x99; 32])));
        }

        let state = state.unwrap();
        assert_eq!(state.datagrams.len(), 3);

        let requests = state.of_sender(console.0.parse().unwrap(), console.1);
        let responses = state.of_sender(controller.0.parse().unwrap(), controller.1);
        assert!(!parse(&requests, &responses).unwrap().unwrap().abandoned_after_rakp_2);
    }

    #[test]
    fn reads_authentication_that_is_switched_off() {
        let client = [capabilities_request(), open_session_request(), rakp_1(b"")];
        let server = [capabilities_response(0x07), open_session_response(0)];

        let ipmi = parse(&slices(&client), &slices(&server)).unwrap().unwrap();

        assert_eq!(ipmi.user_name, None);
        assert_eq!(ipmi.authentication_algorithm, Some("RAKP-none".to_string()));
        assert_eq!(ipmi.anonymous_login_enabled, Some(true));
        assert_eq!(ipmi.authentication, NOT_OBSERVED);
    }

    #[test]
    fn reads_a_session_of_version_1_5() {
        let mut challenge = vec![0x02];
        challenge.extend(b"operator\0\0\0\0\0\0\0\0");

        let mut activate = vec![0x02, 0x03];
        activate.extend([0u8; 20]);

        let client = [
            capabilities_request(),
            v15(0, NETFN_APPLICATION_REQUEST, COMMAND_GET_SESSION_CHALLENGE, &challenge),
            v15(2, NETFN_APPLICATION_REQUEST, COMMAND_ACTIVATE_SESSION, &activate)
        ];

        let server = [
            capabilities_response(0x04),
            v15(0, NETFN_APPLICATION_RESPONSE, COMMAND_GET_SESSION_CHALLENGE, &[0u8; 21]),
            v15(2, NETFN_APPLICATION_RESPONSE, COMMAND_ACTIVATE_SESSION, &[0u8; 11])
        ];

        let ipmi = parse(&slices(&client), &slices(&server)).unwrap().unwrap();

        assert_eq!(ipmi.version, Some("1.5"));
        assert_eq!(ipmi.user_name, Some("operator".to_string()));
        assert_eq!(ipmi.privilege_level, Some("Operator".to_string()));
        assert_eq!(ipmi.authentication_algorithm, Some("MD5".to_string()));
        assert_eq!(ipmi.authentication, SUCCEEDED);

        let refused = [
            capabilities_response(0x04),
            v15(0, NETFN_APPLICATION_RESPONSE, COMMAND_GET_SESSION_CHALLENGE, &[0x81])
        ];

        let ipmi = parse(&slices(&client[..2]), &slices(&refused)).unwrap().unwrap();
        assert_eq!(ipmi.authentication, FAILED);
        assert_eq!(ipmi.failure_reason, Some("Invalid User Name".to_string()));
    }

    #[test]
    fn a_probe_that_was_answered_is_a_session() {
        let ipmi = parse(&slices(&[capabilities_request()]), &slices(&[capabilities_response(0x05)])).unwrap().unwrap();

        assert_eq!(ipmi.version, None);
        assert_eq!(ipmi.anonymous_login_enabled, Some(true));
        assert_eq!(ipmi.authentication, NOT_OBSERVED);
    }

    #[test]
    fn ipmi_without_the_start_of_a_session_is_no_session() {
        let encrypted = v20(0xc0, &[0x99; 32]);

        // Recognized, but not recorded.
        assert_eq!(parse(&slices(&[encrypted.clone()]), &slices(&[encrypted.clone()])), Some(None));
        assert_eq!(parse(&slices(&[capabilities_request()]), &[]), Some(None));
    }

    #[test]
    fn rejects_other_datagrams() {
        assert_eq!(parse(&[], &[]), None);
        assert_eq!(parse(&[b"\x06\x00\xff\x06\x00\x00\x11\xbe\x80\x00\x00\x00"], &[]), None);
        assert_eq!(parse(&[b"hello world, this is not ipmi"], &[]), None);
        assert_eq!(parse(&slices(&[capabilities_request()]), &[b"something else entirely"]), None);

        // A length that does not match the datagram.
        let mut request = capabilities_request();
        request.extend([0u8; 5]);
        assert_eq!(parse(&slices(&[request]), &[]), None);

        let mut open = open_session_request();
        open.truncate(open.len() - 3);
        assert_eq!(parse(&slices(&[open]), &[]), None);

        // An authentication type that does not exist.
        let mut request = capabilities_request();
        request[4] = 0x09;
        assert_eq!(parse(&slices(&[request]), &[]), None);
    }

    #[test]
    fn survives_every_cut() {
        let datagrams = [capabilities_request(), open_session_request(), rakp_1(b"admin"), rakp(PAYLOAD_RAKP_3, 0, 20)];

        for datagram in &datagrams {
            for length in 0..datagram.len() {
                let _ = parse(&[&datagram[..length]], &[&datagram[..length]]);
            }
        }
    }
}
