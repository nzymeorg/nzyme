use byteorder::{BigEndian, ByteOrder};
use crate::helpers::buffer_cursor::BufferCursor;
use crate::helpers::encoding::{printable, MAX_TEXT_CHARACTERS};
use crate::protocols::detection::taggers::tunnel_payload::TunnelPayload;
use crate::protocols::parsers::tcp::tcp_tools::determine_tcp_session_state;
use crate::state::tables::tcp_table::TcpSession;
use crate::wired::packets::{VncAuthentication, VncSession};

const VERSION_LENGTH: usize = 12;

const SECURITY_NONE: u32 = 1;
const SECURITY_VNC_AUTHENTICATION: u32 = 2;
const SECURITY_VENCRYPT: u32 = 19;

const VENCRYPT_PLAIN: u32 = 256;

const MAX_DECLARED_TEXT_LENGTH: usize = 65_535;
const MAX_TEXT_BYTES: usize = 1024;

#[derive(Debug, PartialEq)]
pub struct VncHandshake {
    pub client_version: String,
    pub server_version: String,
    pub security_types_offered: Vec<String>,
    pub security_type: Option<String>,
    pub authentication: VncAuthentication,
    pub failure_reason: Option<String>,
    pub desktop_name: Option<String>,
    pub framebuffer_width: Option<u16>,
    pub framebuffer_height: Option<u16>,
    pub reverse_connection: bool,
    // Where a TLS handshake starts in both directions, if the security type wraps the session in TLS.
    pub tls_payload: Option<TunnelPayload>
}

#[derive(Debug, Clone, Copy, PartialEq)]
struct Version {
    major: u16,
    minor: u16
}

#[derive(Debug, Clone, Copy, PartialEq)]
enum Flavor {
    V33,
    V37,
    V38
}

pub fn tag(cts: &[u8], stc: &[u8], session: &TcpSession) -> Option<(VncSession, Option<TunnelPayload>)> {
    let handshake = parse(cts, stc)?;

    let (connection_status, terminated_at) = determine_tcp_session_state(session);

    Some((VncSession {
        client_version: handshake.client_version,
        server_version: handshake.server_version,
        security_types_offered: handshake.security_types_offered,
        security_type: handshake.security_type,
        authentication: handshake.authentication,
        failure_reason: handshake.failure_reason,
        desktop_name: handshake.desktop_name,
        framebuffer_width: handshake.framebuffer_width,
        framebuffer_height: handshake.framebuffer_height,
        reverse_connection: handshake.reverse_connection,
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
 * A session is VNC when both sides sent an RFB protocol version. Everything after that is read as far as it is
 * there and readable, and left out otherwise: the streams grow between two runs, and several security types
 * encrypt or use messages of their own.
 *
 * A server can connect out to a viewer that listens ("reverse connection"). The handshake is the same with the
 * sides of the TCP session swapped, and is read that way when it only makes sense that way.
 */
pub fn parse(cts: &[u8], stc: &[u8]) -> Option<VncHandshake> {
    let client_version = parse_version(cts)?;
    let server_version = parse_version(stc)?;

    let mut handshake = read_handshake(cts, stc, client_version)?;

    if handshake.security_type.is_none() && handshake.authentication == VncAuthentication::NotObserved
        && let Some(reversed) = read_handshake(stc, cts, server_version)
        && reversed.security_type.is_some() {
        // The TLS tagger expects the client of the TCP session to start the handshake.
        handshake = VncHandshake { reverse_connection: true, tls_payload: None, ..reversed };
    }

    handshake.client_version = client_version.to_string();
    handshake.server_version = server_version.to_string();

    Some(handshake)
}

// With the streams of the viewer and of the side that shows its desktop, and the version the viewer speaks.
fn read_handshake(viewer: &[u8], desktop: &[u8], viewer_version: Version) -> Option<VncHandshake> {
    let mut handshake = VncHandshake {
        client_version: String::new(),
        server_version: String::new(),
        security_types_offered: Vec::new(),
        security_type: None,
        authentication: VncAuthentication::NotObserved,
        failure_reason: None,
        desktop_name: None,
        framebuffer_width: None,
        framebuffer_height: None,
        reverse_connection: false,
        tls_payload: None
    };

    if let Some(flavor) = viewer_version.flavor() {
        let mut client = BufferCursor::new(viewer);
        let mut server = BufferCursor::new(desktop);
        client.take(VERSION_LENGTH)?;
        server.take(VERSION_LENGTH)?;

        // None only means that the streams end here for now.
        let _ = read_security(&mut handshake, flavor, &mut client, &mut server);
    }

    Some(handshake)
}

impl Version {

    // The client answers with the version that is spoken, and it decides how the security types are negotiated.
    fn flavor(&self) -> Option<Flavor> {
        match (self.major, self.minor) {
            (3, minor) if minor >= 8 => Some(Flavor::V38),
            (3, 7) => Some(Flavor::V37),
            (3, _) => Some(Flavor::V33),
            _ => None
        }
    }

}

impl std::fmt::Display for Version {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{}.{}", self.major, self.minor)
    }
}

// "RFB xxx.yyy\n"
fn parse_version(data: &[u8]) -> Option<Version> {
    if data.len() < VERSION_LENGTH || !data.starts_with(b"RFB ") || data[7] != b'.' || data[11] != b'\n' {
        return None;
    }

    Some(Version {
        major: parse_digits(&data[4..7])?,
        minor: parse_digits(&data[8..11])?
    })
}

fn parse_digits(digits: &[u8]) -> Option<u16> {
    let mut number: u16 = 0;
    for digit in digits {
        if !digit.is_ascii_digit() {
            return None;
        }

        number = number * 10 + (digit - b'0') as u16;
    }

    Some(number)
}

fn read_security(handshake: &mut VncHandshake,
                 flavor: Flavor,
                 client: &mut BufferCursor,
                 server: &mut BufferCursor) -> Option<()> {
    let security_type = match flavor {
        Flavor::V33 => {
            // The server decides, and says so in four bytes.
            let security_type = read_u32(server)?;
            if security_type == 0 {
                return read_refusal(handshake, server);
            }

            handshake.security_types_offered = vec![security_type_name(security_type)];
            security_type
        },
        Flavor::V37 | Flavor::V38 => {
            let count = read_u8(server)? as usize;
            if count == 0 {
                return read_refusal(handshake, server);
            }

            let offered = server.take(count)?;
            // No server offers the type that stands for a refusal. This is another message, or the other side.
            if offered.contains(&0) {
                return None;
            }

            handshake.security_types_offered = offered.iter()
                .map(|security_type| security_type_name(*security_type as u32))
                .collect();

            let selected = read_u8(client)?;
            if selected == 0 || !offered.contains(&selected) {
                return None;
            }

            selected as u32
        }
    };

    handshake.security_type = Some(security_type_name(security_type));

    match security_type {
        SECURITY_NONE => read_after_no_authentication(handshake, flavor, client, server),
        SECURITY_VNC_AUTHENTICATION => read_vnc_authentication(handshake, flavor, client, server),
        SECURITY_VENCRYPT => read_vencrypt(handshake, flavor, client, server),
        _ => None
    }
}

fn read_after_no_authentication(handshake: &mut VncHandshake,
                                flavor: Flavor,
                                client: &mut BufferCursor,
                                server: &mut BufferCursor) -> Option<()> {
    if flavor == Flavor::V38 {
        return read_result(handshake, flavor, client, server);
    }

    // Before 3.8 the server sends no result when there is no authentication. Its initialization message is the sign.
    read_initialization(handshake, client, server)?;
    handshake.authentication = VncAuthentication::Succeeded;

    Some(())
}

fn read_vnc_authentication(handshake: &mut VncHandshake,
                           flavor: Flavor,
                           client: &mut BufferCursor,
                           server: &mut BufferCursor) -> Option<()> {
    server.take(16)?;
    client.take(16)?;

    read_result(handshake, flavor, client, server)
}

fn read_vencrypt(handshake: &mut VncHandshake,
                 flavor: Flavor,
                 client: &mut BufferCursor,
                 server: &mut BufferCursor) -> Option<()> {
    server.take(2)?;
    let client_version = client.take(2)?;

    // Version 0.1 lists its types in another format.
    if client_version != [0, 2] {
        return None;
    }

    if read_u8(server)? != 0 {
        return None;
    }

    let count = read_u8(server)? as usize;
    let offered: Vec<u32> = server.take(count * 4)?
        .chunks_exact(4)
        .map(BigEndian::read_u32)
        .collect();

    let selected = read_u32(client)?;
    if !offered.contains(&selected) {
        return None;
    }

    handshake.security_type = Some(format!("VeNCrypt ({})", vencrypt_type_name(selected)));

    if read_u8(server)? != 1 {
        return None;
    }

    match selected {
        SECURITY_NONE => read_after_no_authentication(handshake, flavor, client, server),
        SECURITY_VNC_AUTHENTICATION => read_vnc_authentication(handshake, flavor, client, server),
        VENCRYPT_PLAIN => {
            let username_length = read_u32(client)? as usize;
            let password_length = read_u32(client)? as usize;
            if username_length > MAX_TEXT_BYTES || password_length > MAX_TEXT_BYTES {
                return None;
            }

            client.take(username_length + password_length)?;

            read_result(handshake, flavor, client, server)
        },
        257..=264 => {
            handshake.tls_payload = Some(TunnelPayload::new(client.position(), server.position()));
            None
        },
        _ => None
    }
}

fn read_result(handshake: &mut VncHandshake,
               flavor: Flavor,
               client: &mut BufferCursor,
               server: &mut BufferCursor) -> Option<()> {
    match read_u32(server)? {
        0 => {
            handshake.authentication = VncAuthentication::Succeeded;
            read_initialization(handshake, client, server)
        },
        1 => {
            handshake.authentication = VncAuthentication::Failed;
            if flavor == Flavor::V38 {
                handshake.failure_reason = read_text(server);
            }

            Some(())
        },
        2 => {
            handshake.authentication = VncAuthentication::Failed;
            handshake.failure_reason = match flavor {
                Flavor::V38 => read_text(server),
                _ => None
            }.or(Some("Too many attempts".to_string()));

            Some(())
        },
        _ => None
    }
}

fn read_refusal(handshake: &mut VncHandshake, server: &mut BufferCursor) -> Option<()> {
    handshake.authentication = VncAuthentication::Refused;
    handshake.failure_reason = read_text(server);

    Some(())
}

// ClientInit is one byte. ServerInit: width, height, 16 bytes of pixel format, then the desktop name.
fn read_initialization(handshake: &mut VncHandshake,
                       client: &mut BufferCursor,
                       server: &mut BufferCursor) -> Option<()> {
    client.take(1)?;

    let width = read_u16(server)?;
    let height = read_u16(server)?;
    let pixel_format = server.take(16)?;

    if !matches!(pixel_format[0], 8 | 16 | 32) {
        return None;
    }

    let name = read_text(server)?;

    handshake.framebuffer_width = Some(width);
    handshake.framebuffer_height = Some(height);
    handshake.desktop_name = Some(name);

    Some(())
}

// A length of four bytes and the text. None unless all of it is there, so that a text is not reported in parts.
fn read_text(cursor: &mut BufferCursor) -> Option<String> {
    let length = read_u32(cursor)? as usize;
    if length > MAX_DECLARED_TEXT_LENGTH {
        return None;
    }

    let text = cursor.take(length)?;

    Some(printable(&text[..length.min(MAX_TEXT_BYTES)]).chars().take(MAX_TEXT_CHARACTERS).collect())
}

fn read_u8(cursor: &mut BufferCursor) -> Option<u8> {
    cursor.take(1).map(|bytes| bytes[0])
}

fn read_u16(cursor: &mut BufferCursor) -> Option<u16> {
    cursor.take(2).map(BigEndian::read_u16)
}

fn read_u32(cursor: &mut BufferCursor) -> Option<u32> {
    cursor.take(4).map(BigEndian::read_u32)
}

fn security_type_name(security_type: u32) -> String {
    match security_type {
        0 => "Invalid",
        1 => "None",
        2 => "VNC Authentication",
        5 => "RA2",
        6 => "RA2ne",
        16 => "Tight",
        17 => "Ultra",
        18 => "TLS",
        19 => "VeNCrypt",
        20 => "SASL",
        21 => "MD5 Hash",
        22 => "xvp",
        30 => "Apple Remote Desktop",
        113 => "MS-Logon II",
        129 => "RA2-256",
        130 => "RA2ne-256",
        _ => return format!("Type {}", security_type)
    }.to_string()
}

fn vencrypt_type_name(vencrypt_type: u32) -> String {
    match vencrypt_type {
        1 => "None",
        2 => "VNC Authentication",
        256 => "Plain",
        257 => "TLSNone",
        258 => "TLSVnc",
        259 => "TLSPlain",
        260 => "X509None",
        261 => "X509Vnc",
        262 => "X509Plain",
        263 => "TLSSASL",
        264 => "X509SASL",
        _ => return format!("Type {}", vencrypt_type)
    }.to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn bytes(hex: &str) -> Vec<u8> {
        let hex: String = hex.chars().filter(|c| !c.is_whitespace()).collect();
        (0..hex.len()).step_by(2).map(|i| u8::from_str_radix(&hex[i..i + 2], 16).unwrap()).collect()
    }

    const VERSION_38: &str = "524642203030332e3030380a";

    // Recorded between TigerVNC's vncviewer and Xvnc 1.15, security type None.
    const NONE_CLIENT: &str = "524642203030332e3030380a 01 00 0200001b";
    const NONE_SERVER: &str = "524642203030332e3030380a 0101 00000000 0500 02d0 2018000100ff00ff00ff100800000000 \
        00000012 6e7a796d652074657374206465736b746f70 f800000080";

    // Same pair, VNC Authentication with the right password.
    const AUTH_OK_CLIENT: &str = "524642203030332e3030380a 02 4dd5908e3353cbbf169e42a37f981bc3 00 0200001b";
    const AUTH_OK_SERVER: &str = "524642203030332e3030380a 0102 5101457494b0de2e8eb116154b802b7a 00000000 0500 02d0 \
        2018000100ff00ff00ff100800000000 00000012 6e7a796d652074657374206465736b746f70 f8";

    // Same pair, wrong password.
    const AUTH_BAD_CLIENT: &str = "524642203030332e3030380a 02 959c43763c1425684b011b63d9f5dfab";
    const AUTH_BAD_SERVER: &str = "524642203030332e3030380a 0102 e1b23d27ed9e487eaa578298b1942954 00000001 00000015 \
        41757468656e7469636174696f6e206661696c6564";

    // Same pair, VeNCrypt with TLSVnc. The TLS records are cut short.
    const VENCRYPT_CLIENT: &str = "524642203030332e3030380a 13 0002 00000102 16030300cb010000c70303";
    const VENCRYPT_SERVER: &str = "524642203030332e3030380a 021302 0002 00 02 00000102 00000002 01 1603030065020000610303";

    #[test]
    fn session_without_authentication() {
        let handshake = parse(&bytes(NONE_CLIENT), &bytes(NONE_SERVER)).unwrap();

        assert_eq!(handshake.client_version, "3.8");
        assert_eq!(handshake.server_version, "3.8");
        assert_eq!(handshake.security_types_offered, vec!["None"]);
        assert_eq!(handshake.security_type.as_deref(), Some("None"));
        assert_eq!(handshake.authentication, VncAuthentication::Succeeded);
        assert_eq!(handshake.failure_reason, None);
        assert_eq!(handshake.desktop_name.as_deref(), Some("nzyme test desktop"));
        assert_eq!(handshake.framebuffer_width, Some(1280));
        assert_eq!(handshake.framebuffer_height, Some(720));
        assert_eq!(handshake.tls_payload, None);
    }

    #[test]
    fn password_accepted() {
        let handshake = parse(&bytes(AUTH_OK_CLIENT), &bytes(AUTH_OK_SERVER)).unwrap();

        assert_eq!(handshake.security_types_offered, vec!["VNC Authentication"]);
        assert_eq!(handshake.security_type.as_deref(), Some("VNC Authentication"));
        assert_eq!(handshake.authentication, VncAuthentication::Succeeded);
        assert_eq!(handshake.desktop_name.as_deref(), Some("nzyme test desktop"));
    }

    #[test]
    fn password_refused() {
        let handshake = parse(&bytes(AUTH_BAD_CLIENT), &bytes(AUTH_BAD_SERVER)).unwrap();

        assert_eq!(handshake.security_type.as_deref(), Some("VNC Authentication"));
        assert_eq!(handshake.authentication, VncAuthentication::Failed);
        assert_eq!(handshake.failure_reason.as_deref(), Some("Authentication failed"));
        assert_eq!(handshake.desktop_name, None);
    }

    #[test]
    fn several_types_offered() {
        let server = AUTH_OK_SERVER.replacen("0102", "03130201", 1);
        let handshake = parse(&bytes(AUTH_OK_CLIENT), &bytes(&server)).unwrap();

        assert_eq!(handshake.security_types_offered, vec!["VeNCrypt", "VNC Authentication", "None"]);
        assert_eq!(handshake.security_type.as_deref(), Some("VNC Authentication"));
        assert_eq!(handshake.authentication, VncAuthentication::Succeeded);
    }

    #[test]
    fn vencrypt_with_tls() {
        let client = bytes(VENCRYPT_CLIENT);
        let server = bytes(VENCRYPT_SERVER);
        let handshake = parse(&client, &server).unwrap();

        assert_eq!(handshake.security_types_offered, vec!["VeNCrypt", "VNC Authentication"]);
        assert_eq!(handshake.security_type.as_deref(), Some("VeNCrypt (TLSVnc)"));
        assert_eq!(handshake.authentication, VncAuthentication::NotObserved);

        let (client_tls, server_tls) = handshake.tls_payload.unwrap().slice(&client, &server);
        assert_eq!(&client_tls[..3], &[0x16, 0x03, 0x03]);
        assert_eq!(&server_tls[..3], &[0x16, 0x03, 0x03]);
    }

    #[test]
    fn vencrypt_plain_skips_the_credentials() {
        let client = format!("{} 13 0002 00000100 00000003 00000002 626f62 7077 00", VERSION_38);
        let server = format!("{} 0113 0002 00 01 00000100 01 00000001 00000003 6e6f21", VERSION_38);
        let handshake = parse(&bytes(&client), &bytes(&server)).unwrap();

        assert_eq!(handshake.security_type.as_deref(), Some("VeNCrypt (Plain)"));
        assert_eq!(handshake.authentication, VncAuthentication::Failed);
        assert_eq!(handshake.failure_reason.as_deref(), Some("no!"));
        assert_eq!(handshake.tls_payload, None);
    }

    #[test]
    fn version_3_3_server_decides() {
        let client = "524642203030332e3030330a 00112233445566778899aabbccddeeff 01";
        let server = "524642203030332e3030330a 00000002 00112233445566778899aabbccddeeff 00000000 0320 0258 \
            1008000100ff00ff00ff100800000000 00000003 786464";
        let handshake = parse(&bytes(client), &bytes(server)).unwrap();

        assert_eq!(handshake.client_version, "3.3");
        assert_eq!(handshake.security_types_offered, vec!["VNC Authentication"]);
        assert_eq!(handshake.security_type.as_deref(), Some("VNC Authentication"));
        assert_eq!(handshake.authentication, VncAuthentication::Succeeded);
        assert_eq!(handshake.desktop_name.as_deref(), Some("xdd"));
        assert_eq!(handshake.framebuffer_width, Some(800));
        assert_eq!(handshake.framebuffer_height, Some(600));
    }

    #[test]
    fn version_3_3_too_many_attempts_has_no_reason_on_the_wire() {
        let client = "524642203030332e3030330a 00112233445566778899aabbccddeeff";
        let server = "524642203030332e3030330a 00000002 00112233445566778899aabbccddeeff 00000002";
        let handshake = parse(&bytes(client), &bytes(server)).unwrap();

        assert_eq!(handshake.authentication, VncAuthentication::Failed);
        assert_eq!(handshake.failure_reason.as_deref(), Some("Too many attempts"));
    }

    #[test]
    fn version_3_7_without_authentication_succeeds_with_the_server_initialization() {
        let client = "524642203030332e3030370a 01 01";
        let server_waiting = "524642203030332e3030370a 0101";
        let server_done = "524642203030332e3030370a 0101 0320 0258 2018000100ff00ff00ff100800000000 00000002 6869";

        let waiting = parse(&bytes(client), &bytes(server_waiting)).unwrap();
        assert_eq!(waiting.security_type.as_deref(), Some("None"));
        assert_eq!(waiting.authentication, VncAuthentication::NotObserved);

        let done = parse(&bytes(client), &bytes(server_done)).unwrap();
        assert_eq!(done.authentication, VncAuthentication::Succeeded);
        assert_eq!(done.desktop_name.as_deref(), Some("hi"));
    }

    #[test]
    fn refused_before_authentication() {
        let server = format!("{} 00 0000001a 546f6f206d616e79207365637572697479206661696c75726573", VERSION_38);
        let handshake = parse(&bytes(VERSION_38), &bytes(&server)).unwrap();

        assert_eq!(handshake.authentication, VncAuthentication::Refused);
        assert_eq!(handshake.failure_reason.as_deref(), Some("Too many security failures"));
        assert_eq!(handshake.security_type, None);
        assert!(handshake.security_types_offered.is_empty());
    }

    #[test]
    fn refused_by_a_3_3_server() {
        let version = "524642203030332e3030330a";
        let server = format!("{} 00000000 00000004 6e6f7065", version);
        let handshake = parse(&bytes(version), &bytes(&server)).unwrap();

        assert_eq!(handshake.authentication, VncAuthentication::Refused);
        assert_eq!(handshake.failure_reason.as_deref(), Some("nope"));
    }

    #[test]
    fn reverse_connection_is_read_with_the_sides_swapped() {
        // The side that shows its desktop connected to the viewer.
        let reversed = parse(&bytes(AUTH_OK_SERVER), &bytes(AUTH_OK_CLIENT)).unwrap();

        assert!(reversed.reverse_connection);
        assert_eq!(reversed.security_types_offered, vec!["VNC Authentication".to_string()]);
        assert_eq!(reversed.security_type, Some("VNC Authentication".to_string()));
        assert_eq!(reversed.authentication, VncAuthentication::Succeeded);
        assert_eq!(reversed.desktop_name, Some("nzyme test desktop".to_string()));

        let none = parse(&bytes(NONE_SERVER), &bytes(NONE_CLIENT)).unwrap();
        assert!(none.reverse_connection);
        assert_eq!(none.authentication, VncAuthentication::Succeeded);

        // TLS inside is not handed on, the handshake starts at the other side.
        let vencrypt = parse(&bytes(VENCRYPT_SERVER), &bytes(VENCRYPT_CLIENT)).unwrap();
        assert!(vencrypt.reverse_connection);
        assert!(vencrypt.tls_payload.is_none());

        for (client, server) in [(NONE_CLIENT, NONE_SERVER), (AUTH_OK_CLIENT, AUTH_OK_SERVER),
                                 (AUTH_BAD_CLIENT, AUTH_BAD_SERVER), (VENCRYPT_CLIENT, VENCRYPT_SERVER)] {
            assert!(!parse(&bytes(client), &bytes(server)).unwrap().reverse_connection);
        }

        // Nothing is stored of a reverse connection before it can be told to be one.
        let early = parse(&bytes("524642203030332e3030380a 0102"), &bytes("524642203030332e3030380a")).unwrap();
        assert!(!early.reverse_connection);
        assert!(early.security_types_offered.is_empty());
    }

    #[test]
    fn versions_alone_are_a_session() {
        let handshake = parse(&bytes(VERSION_38), &bytes(VERSION_38)).unwrap();

        assert_eq!(handshake.client_version, "3.8");
        assert_eq!(handshake.security_type, None);
        assert_eq!(handshake.authentication, VncAuthentication::NotObserved);
    }

    #[test]
    fn needs_a_version_from_both_sides() {
        assert!(parse(&bytes(VERSION_38), b"").is_none());
        assert!(parse(b"", &bytes(VERSION_38)).is_none());
        assert!(parse(&bytes(VERSION_38), b"RFB 003.00").is_none());
        assert!(parse(&bytes(VERSION_38), b"RFB 003,008\n").is_none());
        assert!(parse(&bytes(VERSION_38), b"RFB 00a.008\n").is_none());
        assert!(parse(&bytes(VERSION_38), b"RFB 003.008\r").is_none());
        assert!(parse(b"SSH-2.0-OpenSSH_9.6\r\n", b"SSH-2.0-OpenSSH_9.6\r\n").is_none());
    }

    #[test]
    fn unusual_versions() {
        let apple = parse(b"RFB 003.889\n\x1e", b"RFB 003.889\n\x02\x1e\x02").unwrap();
        assert_eq!(apple.client_version, "3.889");
        assert_eq!(apple.security_types_offered, vec!["Apple Remote Desktop", "VNC Authentication"]);
        assert_eq!(apple.security_type.as_deref(), Some("Apple Remote Desktop"));
        assert_eq!(apple.authentication, VncAuthentication::NotObserved);

        // RealVNC 4 and later negotiate in a format of their own. A repeater announces 0.0.
        let proprietary = parse(b"RFB 004.001\n\x01\x01", b"RFB 004.001\n\x01\x01\x00\x00\x00\x00").unwrap();
        assert_eq!(proprietary.client_version, "4.1");
        assert_eq!(proprietary.security_type, None);
        assert!(proprietary.security_types_offered.is_empty());

        let repeater = parse(b"RFB 000.000\n", b"RFB 000.000\n").unwrap();
        assert_eq!(repeater.server_version, "0.0");
    }

    #[test]
    fn client_picks_a_type_that_was_not_offered() {
        let client = format!("{} 02 00112233445566778899aabbccddeeff", VERSION_38);
        let server = format!("{} 0101 00000000", VERSION_38);
        let handshake = parse(&bytes(&client), &bytes(&server)).unwrap();

        assert_eq!(handshake.security_types_offered, vec!["None"]);
        assert_eq!(handshake.security_type, None);
        assert_eq!(handshake.authentication, VncAuthentication::NotObserved);
    }

    #[test]
    fn unknown_security_type_is_named_by_number() {
        let handshake = parse(b"RFB 003.008\n\x63", b"RFB 003.008\n\x01\x63").unwrap();

        assert_eq!(handshake.security_type.as_deref(), Some("Type 99"));
        assert_eq!(handshake.authentication, VncAuthentication::NotObserved);
    }

    #[test]
    fn result_that_is_no_result_is_ignored() {
        let client = format!("{} 01 00", VERSION_38);
        let server = format!("{} 0101 deadbeef", VERSION_38);
        let handshake = parse(&bytes(&client), &bytes(&server)).unwrap();

        assert_eq!(handshake.authentication, VncAuthentication::NotObserved);
    }

    #[test]
    fn desktop_name_is_cleaned_and_cut() {
        let mut server = bytes(&format!("{} 0101 00000000 0500 02d0 2018000100ff00ff00ff100800000000", VERSION_38));
        let mut name = b"evil\x00\x1b[31m\r\nname\xff".to_vec();
        name.extend(std::iter::repeat(b'x').take(2000));
        server.extend((name.len() as u32).to_be_bytes());
        server.extend(&name);

        let handshake = parse(&bytes(&format!("{} 01 00", VERSION_38)), &server).unwrap();
        let desktop_name = handshake.desktop_name.unwrap();

        assert!(desktop_name.starts_with("evil[31mname?xxx"));
        assert_eq!(desktop_name.chars().count(), 255);
    }

    #[test]
    fn declared_lengths_beyond_the_stream_or_the_limit_yield_nothing() {
        let init = format!("{} 0101 00000000 0500 02d0 2018000100ff00ff00ff100800000000", VERSION_38);
        let client = bytes(&format!("{} 01 00", VERSION_38));

        let beyond_stream = parse(&client, &bytes(&format!("{} 00000010 6162", init))).unwrap();
        assert_eq!(beyond_stream.authentication, VncAuthentication::Succeeded);
        assert_eq!(beyond_stream.desktop_name, None);
        assert_eq!(beyond_stream.framebuffer_width, None);

        let beyond_limit = parse(&client, &bytes(&format!("{} ffffffff 6162", init))).unwrap();
        assert_eq!(beyond_limit.desktop_name, None);

        let no_types = parse(&client, &bytes(&format!("{} ff 0102", VERSION_38))).unwrap();
        assert!(no_types.security_types_offered.is_empty());
    }

    #[test]
    fn pixel_format_that_is_none_yields_no_desktop() {
        let client = bytes(&format!("{} 01 00", VERSION_38));
        let server = format!("{} 0101 00000000 0500 02d0 0718000100ff00ff00ff100800000000 00000002 6869", VERSION_38);
        let handshake = parse(&client, &bytes(&server)).unwrap();

        assert_eq!(handshake.authentication, VncAuthentication::Succeeded);
        assert_eq!(handshake.desktop_name, None);
    }

    #[test]
    fn every_prefix_of_a_recorded_session_parses_without_panic() {
        for (client, server) in [(NONE_CLIENT, NONE_SERVER), (AUTH_OK_CLIENT, AUTH_OK_SERVER),
            (AUTH_BAD_CLIENT, AUTH_BAD_SERVER), (VENCRYPT_CLIENT, VENCRYPT_SERVER)] {
            let client = bytes(client);
            let server = bytes(server);

            for client_length in 0..=client.len() {
                for server_length in 0..=server.len() {
                    let handshake = parse(&client[..client_length], &server[..server_length]);
                    assert_eq!(handshake.is_some(), client_length >= 12 && server_length >= 12);
                }
            }
        }
    }

    #[test]
    fn a_session_never_loses_what_it_had() {
        let client = bytes(AUTH_OK_CLIENT);
        let server = bytes(AUTH_OK_SERVER);

        let mut had_type = false;
        let mut had_result = false;
        for server_length in 12..=server.len() {
            let handshake = parse(&client, &server[..server_length]).unwrap();

            assert!(!had_type || handshake.security_type.is_some());
            assert!(!had_result || handshake.authentication == VncAuthentication::Succeeded);
            had_type = handshake.security_type.is_some();
            had_result = handshake.authentication == VncAuthentication::Succeeded;
        }

        assert!(had_type && had_result);
    }

}
