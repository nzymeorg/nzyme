use byteorder::{BigEndian, ByteOrder, LittleEndian};
use crate::helpers::encoding::{printable, printable_text, to_hex, MAX_TEXT_CHARACTERS};
use crate::protocols::detection::taggers::tunnel_payload::TunnelPayload;
use crate::protocols::parsers::tcp::tcp_tools::determine_tcp_session_state;
use crate::state::tables::tcp_table::TcpSession;
use crate::wired::packets::{RdpNegotiation, RdpSession};

const TPKT_HEADER_LENGTH: usize = 4;
const X224_CONNECTION_HEADER_LENGTH: usize = 7;
const X224_CONNECTION_REQUEST: u8 = 0xE0;
const X224_CONNECTION_CONFIRM: u8 = 0xD0;

const NEGOTIATION_LENGTH: usize = 8;
const NEGOTIATION_REQUEST: u8 = 0x01;
const NEGOTIATION_RESPONSE: u8 = 0x02;
const NEGOTIATION_FAILURE: u8 = 0x03;
const CORRELATION_INFO: u8 = 0x06;
const CORRELATION_INFO_LENGTH: usize = 36;
const CORRELATION_ID_LENGTH: usize = 16;

const MCS_CONNECT_INITIAL: [u8; 5] = [0x02, 0xF0, 0x80, 0x7F, 0x65];
const CLIENT_CORE_DATA: u16 = 0xC001;
const CLIENT_CORE_DATA_MINIMUM_LENGTH: usize = 56;
const CLIENT_DATA_SEARCH_WINDOW: usize = 512;


#[derive(Debug, PartialEq)]
pub struct RdpHandshake {
    pub cookie: Option<String>,
    pub routing_token: Option<String>,
    pub requested_protocols: Vec<String>,
    pub client_flags: Vec<String>,
    pub negotiation: RdpNegotiation,
    pub security_protocol: Option<String>,
    pub negotiation_failure: Option<String>,
    pub client_name: Option<String>,
    pub client_build: Option<u32>,
    pub keyboard_layout: Option<u32>,
    pub desktop_width: Option<u16>,
    pub desktop_height: Option<u16>,
    pub correlation_id: Option<String>,
    // Where a TLS handshake starts in both directions, if the negotiated security protocol runs on TLS.
    pub tls_payload: Option<TunnelPayload>
}

struct ConnectionRequest {
    length: usize,
    token: Option<String>,
    // Flags and requested protocols.
    negotiation: Option<(u8, u32)>,
    correlation_id: Option<String>
}

enum ConnectionConfirm {
    WithoutNegotiation,
    Selected(u32),
    Failed(u32)
}

pub fn tag(cts: &[u8], stc: &[u8], session: &TcpSession) -> Option<(RdpSession, Option<TunnelPayload>)> {
    let handshake = parse(cts, stc)?;

    let (connection_status, terminated_at) = determine_tcp_session_state(session);

    Some((RdpSession {
        cookie: handshake.cookie,
        routing_token: handshake.routing_token,
        requested_protocols: handshake.requested_protocols,
        client_flags: handshake.client_flags,
        negotiation: handshake.negotiation,
        security_protocol: handshake.security_protocol,
        negotiation_failure: handshake.negotiation_failure,
        client_name: handshake.client_name,
        client_build: handshake.client_build,
        keyboard_layout: handshake.keyboard_layout,
        desktop_width: handshake.desktop_width,
        desktop_height: handshake.desktop_height,
        correlation_id: handshake.correlation_id,
        connection_status,
        bytes_count: session.bytes_count(),
        tcp_session_key: session.session_key.clone(),
        source_mac: session.source_mac.clone(),
        destination_mac: session.destination_mac.clone(),
        source_address: session.source_address,
        destination_address: session.destination_address,
        source_port: session.source_port,
        destination_port: session.destination_port,
        established_at: session.start_time,
        terminated_at,
        most_recent_segment_time: session.most_recent_segment_time
    }, handshake.tls_payload))
}

/*
 * A session is RDP when it starts with an X.224 connection request and confirm that hold nothing but what RDP puts
 * into them. Other protocols on ISO transport (RFC 1006), such as S7comm, open the same way with other parameters.
 */
pub fn parse(cts: &[u8], stc: &[u8]) -> Option<RdpHandshake> {
    let request = parse_connection_request(cts)?;
    let (confirm_length, confirm) = parse_connection_confirm(stc)?;

    let after_request = &cts[request.length..];

    // Nothing in either message is specific to RDP then, so the next client message has to be.
    if request.token.is_none() && request.negotiation.is_none()
        && matches!(confirm, ConnectionConfirm::WithoutNegotiation)
        && !starts_with_mcs_connect_initial(after_request) {
        return None;
    }

    let (cookie, routing_token) = match request.token {
        Some(token) => match token.strip_prefix("Cookie: mstshash=") {
            Some(cookie) => (Some(cookie.to_string()), None),
            None => (None, Some(token.strip_prefix("Cookie: ").unwrap_or(&token).to_string()))
        },
        None => (None, None)
    };

    let (flags, requested_protocols) = request.negotiation.unwrap_or((0, 0));

    let mut handshake = RdpHandshake {
        cookie,
        routing_token,
        requested_protocols: requested_protocol_names(requested_protocols),
        client_flags: client_flag_names(flags),
        negotiation: RdpNegotiation::Succeeded,
        security_protocol: None,
        negotiation_failure: None,
        client_name: None,
        client_build: None,
        keyboard_layout: None,
        desktop_width: None,
        desktop_height: None,
        correlation_id: request.correlation_id,
        tls_payload: None
    };

    match confirm {
        ConnectionConfirm::Failed(code) => {
            handshake.negotiation = RdpNegotiation::Failed;
            handshake.negotiation_failure = Some(failure_name(code));
        },
        ConnectionConfirm::WithoutNegotiation | ConnectionConfirm::Selected(0) => {
            handshake.security_protocol = Some(security_protocol_name(0));
            read_client_core_data(&mut handshake, after_request);
        },
        ConnectionConfirm::Selected(protocol) => {
            handshake.security_protocol = Some(security_protocol_name(protocol));
            handshake.tls_payload = Some(TunnelPayload::new(request.length, confirm_length));
        }
    }

    Some(handshake)
}

// Length of the TPDU and what follows the seven bytes of its X.224 header.
fn parse_connection_tpdu(data: &[u8], code: u8) -> Option<(usize, &[u8])> {
    if data.len() < TPKT_HEADER_LENGTH + X224_CONNECTION_HEADER_LENGTH || data[0] != 0x03 {
        return None;
    }

    let length = BigEndian::read_u16(&data[2..4]) as usize;
    if length < TPKT_HEADER_LENGTH + X224_CONNECTION_HEADER_LENGTH || data.len() < length {
        return None;
    }

    /*
     * Length indicator, which does not count itself. Servers do not look at the reserved byte of the TPKT header, the
     * references and the class, so a client can put anything there and still be answered.
     */
    if data[4] as usize != length - TPKT_HEADER_LENGTH - 1 || data[5] != code {
        return None;
    }

    Some((length, &data[TPKT_HEADER_LENGTH + X224_CONNECTION_HEADER_LENGTH..length]))
}

// A routing token or cookie that ends with CR LF, a negotiation request, correlation info. All three are optional.
fn parse_connection_request(cts: &[u8]) -> Option<ConnectionRequest> {
    let (length, mut rest) = parse_connection_tpdu(cts, X224_CONNECTION_REQUEST)?;

    // Clients put the user name into the cookie in the encoding of their system, so it is not always ASCII.
    let mut token = None;
    if !rest.is_empty() && !is_negotiation(rest, NEGOTIATION_REQUEST) {
        let end = rest.windows(2).position(|window| window == b"\r\n")?;
        if end == 0 {
            return None;
        }

        token = Some(printable(&rest[..end]).chars().take(MAX_TEXT_CHARACTERS).collect());
        rest = &rest[end + 2..];
    }

    let mut negotiation = None;
    if is_negotiation(rest, NEGOTIATION_REQUEST) {
        negotiation = Some((rest[1], LittleEndian::read_u32(&rest[4..8])));
        rest = &rest[NEGOTIATION_LENGTH..];
    }

    // The client repeats the identifier when it opens a UDP transport for the connection.
    let mut correlation_id = None;
    if rest.len() == CORRELATION_INFO_LENGTH && rest[0] == CORRELATION_INFO
        && LittleEndian::read_u16(&rest[2..4]) as usize == CORRELATION_INFO_LENGTH {
        correlation_id = Some(to_hex(&rest[4..4 + CORRELATION_ID_LENGTH]));
        rest = &rest[CORRELATION_INFO_LENGTH..];
    }

    if !rest.is_empty() {
        return None;
    }

    Some(ConnectionRequest { length, token, negotiation, correlation_id })
}

fn parse_connection_confirm(stc: &[u8]) -> Option<(usize, ConnectionConfirm)> {
    let (length, rest) = parse_connection_tpdu(stc, X224_CONNECTION_CONFIRM)?;

    let confirm = if rest.is_empty() {
        ConnectionConfirm::WithoutNegotiation
    } else if rest.len() != NEGOTIATION_LENGTH {
        return None;
    } else if is_negotiation(rest, NEGOTIATION_RESPONSE) {
        ConnectionConfirm::Selected(LittleEndian::read_u32(&rest[4..8]))
    } else if is_negotiation(rest, NEGOTIATION_FAILURE) {
        ConnectionConfirm::Failed(LittleEndian::read_u32(&rest[4..8]))
    } else {
        return None;
    };

    Some((length, confirm))
}

// Type, flags, a length of 8 in two bytes, four bytes of value.
fn is_negotiation(data: &[u8], negotiation_type: u8) -> bool {
    data.len() >= NEGOTIATION_LENGTH && data[0] == negotiation_type && data[2] == 0x08 && data[3] == 0x00
}

fn starts_with_mcs_connect_initial(data: &[u8]) -> bool {
    data.len() >= TPKT_HEADER_LENGTH + MCS_CONNECT_INITIAL.len()
        && data[0] == 0x03
        && data[TPKT_HEADER_LENGTH..TPKT_HEADER_LENGTH + MCS_CONNECT_INITIAL.len()] == MCS_CONNECT_INITIAL
}

/*
 * Only readable with Standard RDP Security: every other security protocol sends this inside of TLS. The client data
 * blocks follow the "Duca" key of the conference create request, behind a length of one or two bytes. Each block
 * starts with its type and its length, both two bytes, and the core data block comes first.
 */
fn read_client_core_data(handshake: &mut RdpHandshake, after_request: &[u8]) -> Option<()> {
    if !starts_with_mcs_connect_initial(after_request) {
        return None;
    }

    let window = &after_request[..after_request.len().min(CLIENT_DATA_SEARCH_WINDOW)];
    let key = window.windows(4).position(|bytes| bytes == b"Duca")?;

    let length_field = *window.get(key + 4)?;
    let block = window.get(key + 4 + if length_field & 0x80 != 0 { 2 } else { 1 }..)?;

    if block.len() < CLIENT_CORE_DATA_MINIMUM_LENGTH
        || LittleEndian::read_u16(&block[0..2]) != CLIENT_CORE_DATA
        || (LittleEndian::read_u16(&block[2..4]) as usize) < CLIENT_CORE_DATA_MINIMUM_LENGTH {
        return None;
    }

    handshake.desktop_width = Some(LittleEndian::read_u16(&block[8..10]));
    handshake.desktop_height = Some(LittleEndian::read_u16(&block[10..12]));
    handshake.keyboard_layout = Some(LittleEndian::read_u32(&block[16..20]));
    handshake.client_build = Some(LittleEndian::read_u32(&block[20..24]));

    // 15 characters and a terminator, UTF-16.
    let units: Vec<u16> = block[24..56]
        .chunks_exact(2)
        .map(LittleEndian::read_u16)
        .take_while(|unit| *unit != 0)
        .collect();
    let name = printable_text(&String::from_utf16_lossy(&units));
    if !name.is_empty() {
        handshake.client_name = Some(name);
    }

    Some(())
}

fn requested_protocol_names(protocols: u32) -> Vec<String> {
    let mut names = Vec::new();
    for bit in 0..32 {
        if protocols & (1 << bit) != 0 {
            names.push(security_protocol_name(1 << bit));
        }
    }

    // No bit, or no negotiation request at all: the client only knows the security of the first RDP versions.
    if names.is_empty() {
        names.push(security_protocol_name(0));
    }

    names
}

fn security_protocol_name(protocol: u32) -> String {
    match protocol {
        0 => "Standard RDP Security",
        1 => "TLS",
        2 => "CredSSP",
        4 => "RDSTLS",
        8 => "CredSSP with Early User Authorization",
        16 => "RDS AAD Authentication",
        _ => return format!("Protocol {}", protocol)
    }.to_string()
}

fn client_flag_names(flags: u8) -> Vec<String> {
    let mut names = Vec::new();
    if flags & 0x01 != 0 {
        names.push("Restricted Admin Mode".to_string());
    }
    if flags & 0x02 != 0 {
        names.push("Remote Credential Guard".to_string());
    }

    names
}

fn failure_name(code: u32) -> String {
    match code {
        1 => "TLS Required by Server",
        2 => "TLS Not Allowed by Server",
        3 => "No TLS Certificate on Server",
        4 => "Inconsistent Flags",
        5 => "CredSSP Required by Server",
        6 => "TLS with User Authentication Required by Server",
        _ => return format!("Code {}", code)
    }.to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn bytes(hex: &str) -> Vec<u8> {
        let hex: String = hex.chars().filter(|c| !c.is_whitespace()).collect();
        (0..hex.len()).step_by(2).map(|i| u8::from_str_radix(&hex[i..i + 2], 16).unwrap()).collect()
    }

    // Recorded from FreeRDP 3 (xfreerdp3 /u:jdoe). The TLS client hello is cut short.
    const CREDSSP_CLIENT: &str = "0300002a 25e00000000000 436f6f6b69653a206d737473686173683d6a646f650d0a \
        010008000b000000 160301062a0100062603038db213ba";
    const TLS_CLIENT: &str = "0300002a 25e00000000000 436f6f6b69653a206d737473686173683d6a646f650d0a \
        0100080001000000 160301062a010006260303c54ee133";
    const RESTRICTED_ADMIN_CLIENT: &str = "0300002a 25e00000000000 436f6f6b69653a206d737473686173683d6a646f650d0a \
        010108000b000000 16030106";
    const LOAD_BALANCED_CLIENT: &str = "0300003e 39e00000000000 \
        7473763a2f2f4d535f5465726d696e616c5f53657276696365735f506c7567696e2e312e4661726d310d0a 010008000b000000";

    // xfreerdp3 /sec:rdp /client-hostname:WKS-ACCT-07 sends no negotiation request, then the MCS Connect Initial.
    const STANDARD_SECURITY_CLIENT: &str = "03000022 1de00000000000 436f6f6b69653a206d737473686173683d6a646f650d0a \
        030001d302f0807f658201c70401010401010101ff301a020122020102020100020101020100020101020300ffff0201 \
        023019020101020101020101020101020100020101020204200201023020020300ffff020300fc17020300ffff020101 \
        020100020101020300ffff02010204820161000500147c00018158000800100001c00044756361814a01c0ea00110008 \
        000004000301ca03aa09040000bb47000057004b0053002d0041004300430054002d0030003700000000000000000000 \
        0004000000000000000c000000";

    const SELECTED_CREDSSP: &str = "03000013 0ed00000123400 021f080002000000";
    const SELECTED_TLS: &str = "03000013 0ed00000123400 021f080001000000";
    const SELECTED_STANDARD: &str = "03000013 0ed00000123400 021f080000000000";
    const FAILED_CREDSSP_REQUIRED: &str = "03000013 0ed00000123400 0300080005000000";
    const WITHOUT_NEGOTIATION: &str = "0300000b 06d00000123400";

    #[test]
    fn credssp_session() {
        let client = bytes(CREDSSP_CLIENT);
        let server = bytes(&format!("{} 160303", SELECTED_CREDSSP));
        let handshake = parse(&client, &server).unwrap();

        assert_eq!(handshake.cookie.as_deref(), Some("jdoe"));
        assert_eq!(handshake.routing_token, None);
        assert_eq!(handshake.requested_protocols, vec!["TLS", "CredSSP", "CredSSP with Early User Authorization"]);
        assert!(handshake.client_flags.is_empty());
        assert_eq!(handshake.negotiation, RdpNegotiation::Succeeded);
        assert_eq!(handshake.security_protocol.as_deref(), Some("CredSSP"));
        assert_eq!(handshake.negotiation_failure, None);
        assert_eq!(handshake.client_name, None);

        let (client_tls, server_tls) = handshake.tls_payload.unwrap().slice(&client, &server);
        assert_eq!(&client_tls[..3], &[0x16, 0x03, 0x01]);
        assert_eq!(server_tls, &[0x16, 0x03, 0x03]);
    }

    #[test]
    fn tls_session() {
        let handshake = parse(&bytes(TLS_CLIENT), &bytes(SELECTED_TLS)).unwrap();

        assert_eq!(handshake.requested_protocols, vec!["TLS"]);
        assert_eq!(handshake.security_protocol.as_deref(), Some("TLS"));
        assert!(handshake.tls_payload.is_some());
    }

    #[test]
    fn restricted_admin_mode() {
        let handshake = parse(&bytes(RESTRICTED_ADMIN_CLIENT), &bytes(SELECTED_CREDSSP)).unwrap();

        assert_eq!(handshake.client_flags, vec!["Restricted Admin Mode"]);
    }

    #[test]
    fn routing_token_instead_of_cookie() {
        let handshake = parse(&bytes(LOAD_BALANCED_CLIENT), &bytes(SELECTED_CREDSSP)).unwrap();

        assert_eq!(handshake.cookie, None);
        assert_eq!(handshake.routing_token.as_deref(), Some("tsv://MS_Terminal_Services_Plugin.1.Farm1"));
    }

    #[test]
    fn routing_token_in_cookie_form() {
        let token = b"Cookie: msts=3640205228.15629.0000\r\n";
        let mut client = vec![0x03, 0x00, 0x00, (11 + token.len()) as u8, (6 + token.len()) as u8, 0xE0, 0, 0, 0, 0, 0];
        client.extend(token);
        let handshake = parse(&client, &bytes(SELECTED_STANDARD)).unwrap();

        assert_eq!(handshake.cookie, None);
        assert_eq!(handshake.routing_token.as_deref(), Some("msts=3640205228.15629.0000"));
    }

    #[test]
    fn standard_security_shows_the_client() {
        let handshake = parse(&bytes(STANDARD_SECURITY_CLIENT), &bytes(SELECTED_STANDARD)).unwrap();

        assert_eq!(handshake.cookie.as_deref(), Some("jdoe"));
        assert_eq!(handshake.requested_protocols, vec!["Standard RDP Security"]);
        assert_eq!(handshake.security_protocol.as_deref(), Some("Standard RDP Security"));
        assert_eq!(handshake.client_name.as_deref(), Some("WKS-ACCT-07"));
        assert_eq!(handshake.client_build, Some(18363));
        assert_eq!(handshake.keyboard_layout, Some(0x409));
        assert_eq!(handshake.desktop_width, Some(1024));
        assert_eq!(handshake.desktop_height, Some(768));
        assert_eq!(handshake.tls_payload, None);
    }

    #[test]
    fn standard_security_before_the_client_data_arrived() {
        let client = bytes(STANDARD_SECURITY_CLIENT);
        let handshake = parse(&client[..34], &bytes(SELECTED_STANDARD)).unwrap();

        assert_eq!(handshake.security_protocol.as_deref(), Some("Standard RDP Security"));
        assert_eq!(handshake.client_name, None);
        assert_eq!(handshake.desktop_width, None);
    }

    #[test]
    fn negotiation_failure() {
        let client = bytes(STANDARD_SECURITY_CLIENT);
        let handshake = parse(&client[..34], &bytes(FAILED_CREDSSP_REQUIRED)).unwrap();

        assert_eq!(handshake.negotiation, RdpNegotiation::Failed);
        assert_eq!(handshake.negotiation_failure.as_deref(), Some("CredSSP Required by Server"));
        assert_eq!(handshake.security_protocol, None);
        assert_eq!(handshake.tls_payload, None);
    }

    #[test]
    fn server_without_negotiation() {
        let handshake = parse(&bytes(STANDARD_SECURITY_CLIENT), &bytes(WITHOUT_NEGOTIATION)).unwrap();

        assert_eq!(handshake.security_protocol.as_deref(), Some("Standard RDP Security"));
        assert_eq!(handshake.client_name.as_deref(), Some("WKS-ACCT-07"));
    }

    #[test]
    fn bare_request_and_confirm_need_the_mcs_connect_initial() {
        let bare = "0300000b 06e00000000000";

        assert!(parse(&bytes(bare), &bytes(WITHOUT_NEGOTIATION)).is_none());
        assert!(parse(&bytes(&format!("{} 03000016 02f08032", bare)), &bytes(WITHOUT_NEGOTIATION)).is_none());

        let handshake = parse(&bytes(&format!("{} 030001d3 02f0807f 65", bare)), &bytes(WITHOUT_NEGOTIATION)).unwrap();
        assert_eq!(handshake.security_protocol.as_deref(), Some("Standard RDP Security"));
        assert_eq!(handshake.cookie, None);

        assert!(parse(&bytes(bare), &bytes(SELECTED_STANDARD)).is_some());
    }

    #[test]
    fn correlation_info_after_the_negotiation_request() {
        let client = format!("0300004e 49e00000000000 436f6f6b69653a206d737473686173683d6a646f650d0a 010808000b000000 \
            06002400 d235ac43894142dab10edd6887f7f9fb {}", "00".repeat(16));
        let handshake = parse(&bytes(&client), &bytes(SELECTED_CREDSSP)).unwrap();

        assert_eq!(handshake.cookie.as_deref(), Some("jdoe"));
        assert!(handshake.client_flags.is_empty());
        assert_eq!(handshake.correlation_id.as_deref(), Some("d235ac43894142dab10edd6887f7f9fb"));

        let without = parse(&bytes(CREDSSP_CLIENT), &bytes(SELECTED_CREDSSP)).unwrap();
        assert_eq!(without.correlation_id, None);
    }

    #[test]
    fn other_protocols_on_iso_transport_are_not_rdp() {
        // S7comm connection request and confirm with TSAP parameters.
        let s7_request = "03000016 11e00000000100 c0010ac1020100c2020102";
        let s7_confirm = "03000016 11d00001000200 c0010ac1020100c2020102";
        assert!(parse(&bytes(s7_request), &bytes(s7_confirm)).is_none());
        assert!(parse(&bytes(CREDSSP_CLIENT), &bytes(s7_confirm)).is_none());
        assert!(parse(&bytes(s7_request), &bytes(SELECTED_CREDSSP)).is_none());
    }

    #[test]
    fn malformed_messages_are_not_rdp() {
        let server = bytes(SELECTED_CREDSSP);

        assert!(parse(b"", &server).is_none());
        assert!(parse(&bytes(CREDSSP_CLIENT), b"").is_none());

        // Wrong length indicator, a data TPDU, no line end after the cookie, an empty token.
        assert!(parse(&bytes("0300002a 24e00000000000 436f6f6b69653a206d737473686173683d6a646f650d0a 010008000b000000"), &server).is_none());
        assert!(parse(&bytes("0300002a 25f00000000000 436f6f6b69653a206d737473686173683d6a646f650d0a 010008000b000000"), &server).is_none());
        assert!(parse(&bytes("03000022 1de00000000000 436f6f6b69653a206d737473686173683d6a646f656565"), &server).is_none());
        assert!(parse(&bytes("0300000d 08e00000000000 0d0a"), &server).is_none());

        // Bytes after the negotiation request.
        assert!(parse(&bytes("03000014 0fe00000000000 010008000b000000 ff"), &server).is_none());

        // A confirm with a negotiation type that does not exist, and one that is too long.
        let client = bytes(CREDSSP_CLIENT);
        assert!(parse(&client, &bytes("03000013 0ed00000123400 071f080002000000")).is_none());
        assert!(parse(&client, &bytes("03000014 0fd00000123400 021f080002000000 00")).is_none());
    }

    #[test]
    fn requests_that_servers_accept_are_rdp() {
        let server = bytes(SELECTED_CREDSSP);

        // Recorded from xfreerdp3 /u:jörg, which sends the name in UTF-8.
        let utf8 = parse(&bytes("0300002b 26e00000000000 436f6f6b69653a206d737473686173683d6ac3b672670d0a 010008000b000000"), &server).unwrap();
        assert_eq!(utf8.cookie, Some("jörg".to_string()));

        // The same name in a single byte code page, and a control character in the cookie.
        let latin1 = parse(&bytes("0300002a 25e00000000000 436f6f6b69653a206d737473686173683d6af672670d0a 010008000b000000"), &server).unwrap();
        assert_eq!(latin1.cookie, Some("j?rg".to_string()));
        let tab = parse(&bytes("0300002a 25e00000000000 436f6f6b69653a206d737473686173683d6a09646f0d0a 010008000b000000"), &server).unwrap();
        assert_eq!(tab.cookie, Some("jdo".to_string()));

        // A nonzero reserved byte of the TPKT header, destination reference and class.
        assert!(parse(&bytes("03010013 0ee00000000000 010008000b000000"), &server).is_some());
        assert!(parse(&bytes("03000013 0ee00001000000 010008000b000000"), &server).is_some());
        assert!(parse(&bytes("03000013 0ee00000000002 010008000b000000"), &server).is_some());
    }

    #[test]
    fn unknown_values_are_named_by_number() {
        let handshake = parse(&bytes(CREDSSP_CLIENT), &bytes("03000013 0ed00000123400 021f080040000000")).unwrap();
        assert_eq!(handshake.security_protocol.as_deref(), Some("Protocol 64"));

        let handshake = parse(&bytes(CREDSSP_CLIENT), &bytes("03000013 0ed00000123400 0300080063000000")).unwrap();
        assert_eq!(handshake.negotiation_failure.as_deref(), Some("Code 99"));
    }

    #[test]
    fn client_data_that_is_cut_or_forged_is_left_out() {
        let full = bytes(STANDARD_SECURITY_CLIENT);
        let server = bytes(SELECTED_STANDARD);

        for length in 34..full.len() {
            let handshake = parse(&full[..length], &server).unwrap();
            assert_eq!(handshake.cookie.as_deref(), Some("jdoe"));
            if length < full.len() - 12 {
                assert_eq!(handshake.client_name, None, "length {}", length);
            }
        }

        // A block length that is shorter than the core data.
        let mut forged = full.clone();
        let key = forged.windows(4).position(|w| w == b"Duca").unwrap();
        forged[key + 8] = 0x10;
        forged[key + 9] = 0x00;
        assert_eq!(parse(&forged, &server).unwrap().client_name, None);

        // The key at the very end of what was captured.
        let handshake = parse(&full[..key + 4], &server).unwrap();
        assert_eq!(handshake.client_name, None);
    }

    #[test]
    fn client_name_is_cleaned() {
        let mut client = bytes(STANDARD_SECURITY_CLIENT);
        let key = client.windows(4).position(|w| w == b"Duca").unwrap();
        let name = key + 6 + 24;
        client[name] = 0x1B;
        client[name + 2] = 0x2E;
        client[name + 3] = 0x20;

        assert_eq!(parse(&client, &bytes(SELECTED_STANDARD)).unwrap().client_name.as_deref(), Some("S-ACCT-07"));
    }

    #[test]
    fn every_prefix_of_a_recorded_session_parses_without_panic() {
        for (client, server) in [(CREDSSP_CLIENT, SELECTED_CREDSSP), (STANDARD_SECURITY_CLIENT, SELECTED_STANDARD),
            (LOAD_BALANCED_CLIENT, FAILED_CREDSSP_REQUIRED), (STANDARD_SECURITY_CLIENT, WITHOUT_NEGOTIATION)] {
            let client = bytes(client);
            let server = bytes(server);

            for client_length in 0..=client.len() {
                for server_length in 0..=server.len() {
                    let _ = parse(&client[..client_length], &server[..server_length]);
                }
            }
        }
    }

}
