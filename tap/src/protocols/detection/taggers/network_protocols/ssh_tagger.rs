use anyhow::{bail, Error};
use byteorder::{BigEndian, ByteOrder};
use crate::wired::packets::{SshSession, SshVersion};
use crate::state::tables::tcp_table::TcpSession;
use crate::protocols::parsers::tcp::tcp_tools::determine_tcp_session_state;
use crate::tracemark;
use crate::helpers::encoding::printable;

const SSH_GREETING: &[u8] = b"SSH-2.0-";
const MAX_VERSION_STRING_LENGTH: usize = 255;

/*
 * We are parsing up to and including the key exchange init to get a strong level of confidence
 * that we are looking at a SSH handshake. Everything after that is not of interest, does not add
 * to such confidence and is also very complex to parse because it's different, depending on
 * authentication method.
 */
pub fn tag(cts: &[u8], stc: &[u8], session: &TcpSession) -> Option<SshSession> {
    if cts.len() < 11 || stc.len() < 11 {
        return None;
    }

    if cts.starts_with(SSH_GREETING) && stc.starts_with(SSH_GREETING) {
        let (cts_cursor, client_version) = match parse_version_string(cts) {
            Ok(version) => version,
            Err(e) => {
                tracemark!("SSH: {}", e);
                return None;
            }
        };

        let (stc_cursor, server_version) = match parse_version_string(stc) {
            Ok(version) => version,
            Err(e) => {
                tracemark!("SSH: {}", e);
                return None;
            }
        };

        let (Some(client_kex_init), Some(server_kex_init)) =
            (key_exchange_init(cts, cts_cursor), key_exchange_init(stc, stc_cursor)) else {
            tracemark!("SSH");
            return None;
        };

        if let Err(e) = identify_kex_init(client_kex_init, client_kex_init.len()) {
            tracemark!("SSH: {}", e);
            return None;
        }

        if let Err(e) = identify_kex_init(server_kex_init, server_kex_init.len()) {
            tracemark!("SSH: {}", e);
            return None;
        }

        let (connection_status, terminated_at) = determine_tcp_session_state(session);

        return Some(SshSession {
            client_version,
            server_version,
            connection_status,
            tcp_session_key: session.session_key.clone(),
            tunneled_bytes: session.bytes_count(),
            source_mac: session.source_mac.clone(),
            destination_mac: session.destination_mac.clone(),
            source_address: session.source_address,
            destination_address: session.destination_address,
            source_port: session.source_port,
            destination_port: session.destination_port,
            established_at: session.start_time,
            terminated_at,
            most_recent_segment_time: session.most_recent_segment_time
        });
    }

    tracemark!("SSH");
    None
}

// The first packet that is no ignore or debug message. Both may come before the key exchange init, and are read past.
fn key_exchange_init(stream: &[u8], mut cursor: usize) -> Option<&[u8]> {
    for _ in 0..=MAX_MESSAGES_BEFORE_KEX_INIT {
        let length = BigEndian::read_u32(stream.get(cursor..cursor + 4)?) as usize;
        let packet = stream.get(cursor + 4..cursor + 4 + length)?;

        match packet.get(1) {
            Some(&IGNORE_MESSAGE_CODE) | Some(&DEBUG_MESSAGE_CODE) => cursor += 4 + length,
            _ => return Some(packet)
        }
    }

    None
}

fn parse_version_string(data: &[u8]) -> Result<(usize, SshVersion), Error> {
    /*
     * Find EOL. The standard asks for \CRLF but there may also only be a \LF. We will also
     * take the safe route and expect just a \CR as well.
     */
    let eol_pos = match data.iter().take(MAX_VERSION_STRING_LENGTH).position(|&b| b == 0x0D || b == 0x0A) {
        Some(pos) => pos,
        None => bail!("No CR or LF control characters. No EOL.")
    };

    let next = if data[eol_pos] == 0x0D {
        // The \LF of a \CRLF may not have arrived yet.
        match data.get(eol_pos+1) {
            Some(0x0A) => eol_pos+2,
            Some(_) => eol_pos+1,
            None => bail!("Payload too short.")
        }
    } else {
        eol_pos+1
    };

    let mut cursor = 4;
    let dash2_pos = match data[cursor..].iter().position(|&b| b == b'-') {
        Some(pos) => pos,
        None => bail!("No second dash character.")
    };

    // At least one char and \CRLF.
    if data.len() < dash2_pos+3 {
        bail!("Payload too short.")
    }

    let version = printable(&data[cursor..cursor+dash2_pos]).trim().to_string();
    cursor += dash2_pos+1;

    let space_pos = data[cursor..eol_pos].iter()
        .position(|&b| b == 0x20)
        .unwrap_or(0);

    let (software, comments) = if space_pos == 0 {
        // No comments. Everything up to \CRLF is the software version.
        (printable(&data[cursor..eol_pos]).trim().to_string(), None)
    } else {
        // We have comments following the software version.
        (printable(&data[cursor..cursor+space_pos+1]).trim().to_string(),
         Some(printable(&data[cursor+space_pos..eol_pos]).trim().to_string()))
    };

    Ok((next, SshVersion {
        version,
        software,
        comments
    }))
}

const KEX_INIT_MESSAGE_CODE: u8 = 0x14;
const IGNORE_MESSAGE_CODE: u8 = 0x02;
const DEBUG_MESSAGE_CODE: u8 = 0x04;
const MAX_MESSAGES_BEFORE_KEX_INIT: usize = 8;
const KEX_INIT_COOKIE_LENGTH: usize = 16;
const KEX_INIT_NAME_LISTS: usize = 10;
const MIN_PADDING_LENGTH: usize = 4;

/*
 * Walks the key exchange init without keeping anything of it: the cookie, the ten lists of algorithm names, the
 * flag for a guessed key exchange packet and the reserved field have to fill the packet up to its padding. The
 * values of the flag, the reserved field and the padding are not looked at, because servers do not look at them.
 */
fn identify_kex_init(data: &[u8], kexi_len: usize) -> Result<(), Error> {
    if data.len() < kexi_len || kexi_len < 2 {
        bail!("Payload too short.");
    }

    let packet = &data[..kexi_len];
    let padding = packet[0] as usize;
    let message_code = packet[1];

    if message_code != KEX_INIT_MESSAGE_CODE {
        bail!("Invalid key exchange init message code. Expected <20>, got <{}>.", message_code);
    }

    if padding < MIN_PADDING_LENGTH || packet.len() < 2 + padding {
        bail!("Invalid padding length.");
    }

    let payload = &packet[2..packet.len()-padding];
    if payload.len() < KEX_INIT_COOKIE_LENGTH {
        bail!("Payload too short for cookie.");
    }

    let mut cursor = KEX_INIT_COOKIE_LENGTH;
    for _ in 0..KEX_INIT_NAME_LISTS {
        if payload.len() - cursor < 4 {
            bail!("Payload too short for name list.");
        }

        let length = BigEndian::read_u32(&payload[cursor..cursor+4]) as usize;
        cursor += 4;

        if payload.len() - cursor < length {
            bail!("Name list longer than payload.");
        }

        if !payload[cursor..cursor+length].iter().all(|b| b.is_ascii_graphic()) {
            bail!("Invalid character in name list.");
        }

        cursor += length;
    }

    // What is left: one byte that tells if a guessed key exchange packet follows, and the reserved field.
    if payload.len() - cursor != 5 {
        bail!("Invalid end of key exchange init.");
    }

    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn kex_init(padding: &[u8], guessed_packet_follows: u8, reserved: u32) -> Vec<u8> {
        let lists: [&str; 10] = [
            "curve25519-sha256,ecdh-sha2-nistp256", "ssh-ed25519,rsa-sha2-512", "aes256-ctr,aes128-ctr",
            "aes256-ctr,aes128-ctr", "hmac-sha2-256", "hmac-sha2-256", "none,zlib", "none,zlib", "", ""
        ];

        let mut packet = vec![padding.len() as u8, KEX_INIT_MESSAGE_CODE];
        packet.extend_from_slice(&[0xA7; KEX_INIT_COOKIE_LENGTH]);
        for list in lists {
            packet.extend_from_slice(&(list.len() as u32).to_be_bytes());
            packet.extend_from_slice(list.as_bytes());
        }
        packet.push(guessed_packet_follows);
        packet.extend_from_slice(&reserved.to_be_bytes());
        packet.extend_from_slice(padding);

        packet
    }

    fn with_version(version: &[u8], packet: &[u8]) -> Vec<u8> {
        let mut stream = version.to_vec();
        stream.extend_from_slice(&(packet.len() as u32).to_be_bytes());
        stream.extend_from_slice(packet);

        stream
    }

    #[test]
    fn key_exchange_init_with_zero_padding() {
        let packet = kex_init(&[0; 6], 0, 0);
        assert!(identify_kex_init(&packet, packet.len()).is_ok());
    }

    // PuTTY and others fill the padding with random bytes.
    #[test]
    fn key_exchange_init_with_random_padding() {
        let packet = kex_init(&[0x67, 0xa9, 0xf6, 0x4e, 0x11, 0xe0, 0xf7, 0xbb, 0x08], 0, 0);
        assert!(identify_kex_init(&packet, packet.len()).is_ok());

        let packet = kex_init(&[0xff; 255], 1, 0);
        assert!(identify_kex_init(&packet, packet.len()).is_ok());
    }

    #[test]
    fn key_exchange_init_followed_by_more_of_the_stream() {
        let packet = kex_init(&[0x31; 8], 0, 0);
        let mut stream = packet.clone();
        stream.extend_from_slice(&[0x00, 0x00, 0x00, 0x2c, 0x06, 0x1e, 0x42]);

        assert!(identify_kex_init(&stream, packet.len()).is_ok());
    }

    #[test]
    fn reads_past_ignore_and_debug_messages() {
        let init = kex_init(&[0x31; 8], 0, 0);
        let framed = |packet: &[u8]| [&(packet.len() as u32).to_be_bytes()[..], packet].concat();

        let ignore = [0x04, IGNORE_MESSAGE_CODE, 0, 0, 0, 0, 1, 2, 3, 4];
        let debug = [0x04, DEBUG_MESSAGE_CODE, 0, 1, 2, 3, 4];
        let stream = [framed(&ignore), framed(&debug), framed(&init)].concat();

        assert_eq!(key_exchange_init(&stream, 0), Some(&init[..]));
        assert_eq!(key_exchange_init(&framed(&init), 0), Some(&init[..]));
        assert_eq!(key_exchange_init(&framed(&ignore).repeat(20), 0), None);
        assert_eq!(key_exchange_init(&stream[..stream.len() - 1], 0), None);
        assert_eq!(key_exchange_init(&[0xff, 0xff, 0xff, 0xff, 0x04], 0), None);
    }

    #[test]
    fn version_strings_are_cleaned() {
        let (_, version) = parse_version_string(b"SSH-2.0-Evil\0_1.0 \x1b[31mred\r\n").unwrap();

        assert_eq!(version.software, "Evil_1.0");
        assert_eq!(version.comments, Some("[31mred".to_string()));
    }

    #[test]
    fn rejects_what_is_not_a_key_exchange_init() {
        let good = kex_init(&[0x31; 8], 0, 0);

        let mut other_message = good.clone();
        other_message[1] = 0x15;
        assert!(identify_kex_init(&other_message, other_message.len()).is_err());

        // Servers take any value of the reserved field and of the flag.
        let reserved = kex_init(&[0x31; 8], 0, 7);
        assert!(identify_kex_init(&reserved, reserved.len()).is_ok());

        let flag = kex_init(&[0x31; 8], 2, 0);
        assert!(identify_kex_init(&flag, flag.len()).is_ok());

        let short_padding = kex_init(&[0x31; 3], 0, 0);
        assert!(identify_kex_init(&short_padding, short_padding.len()).is_err());

        let mut padding_longer_than_packet = good.clone();
        padding_longer_than_packet[0] = 255;
        assert!(identify_kex_init(&padding_longer_than_packet, padding_longer_than_packet.len()).is_err());

        let mut list_longer_than_packet = good.clone();
        list_longer_than_packet[2 + KEX_INIT_COOKIE_LENGTH..2 + KEX_INIT_COOKIE_LENGTH + 4]
            .copy_from_slice(&u32::MAX.to_be_bytes());
        assert!(identify_kex_init(&list_longer_than_packet, list_longer_than_packet.len()).is_err());

        let mut binary_name = good.clone();
        binary_name[2 + KEX_INIT_COOKIE_LENGTH + 4] = 0x00;
        assert!(identify_kex_init(&binary_name, binary_name.len()).is_err());

        assert!(identify_kex_init(&good, good.len() + 1).is_err());
        assert!(identify_kex_init(&good, good.len() - 1).is_err());
        assert!(identify_kex_init(&[], 0).is_err());

        for length in 0..good.len() {
            let _ = identify_kex_init(&good[..length], length);
        }
    }

    #[test]
    fn version_string_ends_where_the_first_packet_starts() {
        let packet = kex_init(&[0x31; 8], 0, 0);

        for version in [&b"SSH-2.0-PuTTY_Release_0.85\r\n"[..], b"SSH-2.0-OpenSSH_9.9\n", b"SSH-2.0-Old\r"] {
            let stream = with_version(version, &packet);
            let (cursor, _) = parse_version_string(&stream).unwrap();

            assert_eq!(cursor, version.len());
            assert_eq!(BigEndian::read_u32(&stream[cursor..cursor+4]) as usize, packet.len());
        }
    }

    #[test]
    fn reads_the_version_string() {
        let (_, version) = parse_version_string(b"SSH-2.0-cryptlib(SBBS)\r\n\x00").unwrap();
        assert_eq!((version.version.as_str(), version.software.as_str(), version.comments), ("2.0", "cryptlib(SBBS)", None));

        let (_, version) = parse_version_string(b"SSH-2.0-OpenSSH_9.6p1 Ubuntu-3ubuntu13.5\r\n\x00").unwrap();
        assert_eq!(version.software, "OpenSSH_9.6p1");
        assert_eq!(version.comments, Some("Ubuntu-3ubuntu13.5".to_string()));
    }

    // The stream may end right behind the carriage return while the line feed is still on its way.
    #[test]
    fn version_string_that_ends_with_the_carriage_return() {
        assert!(parse_version_string(b"SSH-2.0-PuTTY_Release_0.85\r").is_err());
        assert!(parse_version_string(b"SSH-2.0-PuTTY_Release_0.85").is_err());
    }
}
