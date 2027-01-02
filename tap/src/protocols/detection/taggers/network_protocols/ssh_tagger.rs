use anyhow::{bail, Error};
use base64::Engine;
use byteorder::{BigEndian, ByteOrder};
use sha2::{Digest, Sha256};
use crate::wired::packets::{SshAlgorithms, SshHostKey, SshNegotiatedAlgorithms, SshSession, SshVersion};
use crate::state::tables::tcp_table::TcpSession;
use crate::protocols::parsers::tcp::tcp_tools::determine_tcp_session_state;
use crate::tracemark;
use crate::helpers::encoding::{bit_length, printable};
use crate::helpers::dh_groups;

const SSH_GREETING: &[u8] = b"SSH-2.0-";
const MAX_VERSION_STRING_LENGTH: usize = 255;

/*
 * We are parsing up to and including the key exchange init to get a strong level of confidence
 * that we are looking at a SSH handshake. The host key of the server follows in the clear and is read when it is
 * there. Everything after that is encrypted.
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

        let (Some((client_kex_init, _)), Some((server_kex_init, stc_cursor))) =
            (key_exchange_init(cts, cts_cursor), key_exchange_init(stc, stc_cursor)) else {
            tracemark!("SSH");
            return None;
        };

        let client_algorithms = match parse_kex_init(client_kex_init, client_kex_init.len()) {
            Ok(algorithms) => algorithms,
            Err(e) => {
                tracemark!("SSH: {}", e);
                return None;
            }
        };

        let server_algorithms = match parse_kex_init(server_kex_init, server_kex_init.len()) {
            Ok(algorithms) => algorithms,
            Err(e) => {
                tracemark!("SSH: {}", e);
                return None;
            }
        };

        let negotiated_algorithms = negotiate(&client_algorithms, &server_algorithms);
        let (host_key, exchanged_group) = key_exchange_reply(stc, stc_cursor, negotiated_algorithms.kex.as_deref());
        let kex_group = exchanged_group.or_else(|| named_group(negotiated_algorithms.kex.as_deref()));

        let (connection_status, terminated_at) = determine_tcp_session_state(session);

        return Some(SshSession {
            client_version,
            server_version,
            client_algorithms,
            server_algorithms,
            negotiated_algorithms,
            host_key,
            kex_group_bits: kex_group.map(|group| group.bits),
            kex_dh_group: kex_group.and_then(|group| group.name),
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

// The first packet that is no ignore or debug message, and where it ends. Both may come before the key exchange
// init, and are read past.
fn key_exchange_init(stream: &[u8], mut cursor: usize) -> Option<(&[u8], usize)> {
    for _ in 0..=MAX_MESSAGES_BEFORE_KEX_INIT {
        let length = BigEndian::read_u32(stream.get(cursor..cursor + 4)?) as usize;
        let packet = stream.get(cursor + 4..cursor + 4 + length)?;

        match packet.get(1) {
            Some(&IGNORE_MESSAGE_CODE) | Some(&DEBUG_MESSAGE_CODE) => cursor += 4 + length,
            _ => return Some((packet, cursor + 4 + length))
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

const MAX_ALGORITHMS_PER_LIST: usize = 64;
const MAX_ALGORITHM_NAME_LENGTH: usize = 64;

/*
 * Walks the key exchange init: the cookie, the ten lists of algorithm names, the flag for a guessed key exchange
 * packet and the reserved field have to fill the packet up to its padding. The values of the flag, the reserved
 * field and the padding are not looked at, because servers do not look at them. The two lists of languages are
 * not kept.
 */
fn parse_kex_init(data: &[u8], kexi_len: usize) -> Result<SshAlgorithms, Error> {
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

    let mut lists: Vec<Vec<String>> = Vec::with_capacity(KEX_INIT_NAME_LISTS);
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

        lists.push(algorithm_names(&payload[cursor..cursor+length]));
        cursor += length;
    }

    // What is left: one byte that tells if a guessed key exchange packet follows, and the reserved field.
    if payload.len() - cursor != 5 {
        bail!("Invalid end of key exchange init.");
    }

    let mut lists = lists.into_iter();
    let mut next = || lists.next().unwrap_or_default();

    Ok(SshAlgorithms {
        kex: next(),
        host_key: next(),
        encryption_client_to_server: next(),
        encryption_server_to_client: next(),
        mac_client_to_server: next(),
        mac_server_to_client: next(),
        compression_client_to_server: next(),
        compression_server_to_client: next()
    })
}

// A list is only read up to its limit: names behind it are neither reported nor negotiated.
fn algorithm_names(list: &[u8]) -> Vec<String> {
    list.split(|b| *b == b',')
        .filter(|name| !name.is_empty() && name.len() <= MAX_ALGORITHM_NAME_LENGTH)
        .take(MAX_ALGORITHMS_PER_LIST)
        .map(|name| String::from_utf8_lossy(name).into_owned())
        .collect()
}

// Sent in the list of key exchange methods, but no methods.
const KEX_PSEUDO_ALGORITHMS: [&str; 4] = [
    "ext-info-c", "ext-info-s", "kex-strict-c-v00@openssh.com", "kex-strict-s-v00@openssh.com"
];

// Both sides pick the first name of the client that the server lists as well (RFC 4253, 7.1).
fn negotiate(client: &SshAlgorithms, server: &SshAlgorithms) -> SshNegotiatedAlgorithms {
    let kex = client.kex.iter()
        .find(|name| !KEX_PSEUDO_ALGORITHMS.contains(&name.as_str()) && server.kex.contains(name))
        .cloned();

    let encryption_client_to_server =
        first_common(&client.encryption_client_to_server, &server.encryption_client_to_server);
    let encryption_server_to_client =
        first_common(&client.encryption_server_to_client, &server.encryption_server_to_client);

    let mac_client_to_server = match &encryption_client_to_server {
        Some(cipher) if authenticates_itself(cipher) => None,
        _ => first_common(&client.mac_client_to_server, &server.mac_client_to_server)
    };
    let mac_server_to_client = match &encryption_server_to_client {
        Some(cipher) if authenticates_itself(cipher) => None,
        _ => first_common(&client.mac_server_to_client, &server.mac_server_to_client)
    };

    SshNegotiatedAlgorithms {
        kex,
        host_key: first_common(&client.host_key, &server.host_key),
        encryption_client_to_server,
        encryption_server_to_client,
        mac_client_to_server,
        mac_server_to_client,
        compression_client_to_server:
            first_common(&client.compression_client_to_server, &server.compression_client_to_server),
        compression_server_to_client:
            first_common(&client.compression_server_to_client, &server.compression_server_to_client)
    }
}

fn first_common(client: &[String], server: &[String]) -> Option<String> {
    client.iter().find(|name| server.contains(name)).cloned()
}

fn authenticates_itself(cipher: &str) -> bool {
    let cipher = cipher.to_ascii_lowercase();

    cipher.contains("gcm") || cipher.contains("poly1305")
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
struct SshKexGroup {
    bits: u32,
    name: Option<&'static str>
}

fn named_group(kex: Option<&str>) -> Option<SshKexGroup> {
    let group = dh_groups::of_ssh_kex(kex?)?;

    Some(SshKexGroup { bits: group.bits, name: Some(group.name) })
}

const KEX_REPLY_MESSAGE_CODE: u8 = 31;
const KEX_DH_GEX_GROUP_MESSAGE_CODE: u8 = 31;
const KEX_DH_GEX_REPLY_MESSAGE_CODE: u8 = 33;
const KEX_RSA_PUBKEY_MESSAGE_CODE: u8 = 30;
const MAX_MESSAGES_BEFORE_KEX_REPLY: usize = 8;
const MAX_PACKET_LENGTH: usize = 262_144;
const MAX_HOST_KEY_LENGTH: usize = 16_384;
const CERTIFICATE_SUFFIX: &str = "-cert-v01@openssh.com";

// What the message numbers 30 to 49 mean depends on the key exchange method.
fn key_exchange_reply(stream: &[u8], mut cursor: usize, kex: Option<&str>) -> (Option<SshHostKey>, Option<SshKexGroup>) {
    let Some(kex) = kex else {
        return (None, None);
    };

    let group_exchange = kex.starts_with("diffie-hellman-group-exchange-");
    let host_key_message = if group_exchange {
        KEX_DH_GEX_REPLY_MESSAGE_CODE
    } else if kex.starts_with("rsa") {
        KEX_RSA_PUBKEY_MESSAGE_CODE
    } else if kex.starts_with("gss-") {
        return (None, None);
    } else {
        KEX_REPLY_MESSAGE_CODE
    };

    let mut group = None;
    let mut group_sent = false;
    for _ in 0..=MAX_MESSAGES_BEFORE_KEX_REPLY {
        let Some(length) = stream.get(cursor..cursor + 4).map(|length| BigEndian::read_u32(length) as usize) else {
            break;
        };

        if length > MAX_PACKET_LENGTH {
            break;
        }

        // The host key is at the start of its packet, so the end of that packet does not have to be here yet.
        let packet = &stream[cursor + 4..stream.len().min(cursor + 4 + length)];
        let complete = packet.len() == length;
        let Some(&message_code) = packet.get(1) else {
            break;
        };

        let payload_end = if complete { packet.len().saturating_sub(packet[0] as usize).max(2) } else { packet.len() };
        let payload = &packet[2..payload_end];

        if message_code == host_key_message {
            return (read_string(payload, 0).and_then(|(blob, _)| host_key(blob)), group);
        }

        match message_code {
            IGNORE_MESSAGE_CODE | DEBUG_MESSAGE_CODE if complete => {},
            // A client takes the first group. Any further one is not read.
            KEX_DH_GEX_GROUP_MESSAGE_CODE if group_exchange && complete && !group_sent => {
                group_sent = true;
                group = read_string(payload, 0)
                    .filter(|(prime, _)| bit_length(prime) > 0)
                    .map(|(prime, _)| SshKexGroup {
                        bits: bit_length(prime),
                        name: dh_groups::of_prime(prime).map(|group| group.name)
                    });
            },
            KEX_DH_GEX_GROUP_MESSAGE_CODE if group_exchange && complete => {},
            _ => break
        }

        cursor += 4 + length;
    }

    (None, group)
}

fn host_key(blob: &[u8]) -> Option<SshHostKey> {
    if blob.len() > MAX_HOST_KEY_LENGTH {
        return None;
    }

    let (type_name, cursor) = read_string(blob, 0)?;
    if type_name.is_empty() || type_name.len() > MAX_ALGORITHM_NAME_LENGTH
        || !type_name.iter().all(|b| b.is_ascii_graphic() && *b != b',') {
        return None;
    }
    let type_name = std::str::from_utf8(type_name).ok()?;

    let Some(certified_type) = type_name.strip_suffix(CERTIFICATE_SUFFIX) else {
        return Some(SshHostKey {
            key_type: type_name.to_string(),
            bits: key_bits(type_name, &blob[cursor..]),
            fingerprint: fingerprint(blob),
            certificate: false
        });
    };

    let key_type = if certified_type.starts_with("sk-") {
        format!("{}@openssh.com", certified_type)
    } else {
        certified_type.to_string()
    };

    /*
     * A certificate holds the fields of the key behind a nonce. Its fingerprint is the one of the key alone, which
     * is what OpenSSH prints for a certificate and what the same key has without one.
     */
    let (_, fields_start) = read_string(blob, cursor)?;
    let mut fields_end = fields_start;
    for _ in 0..key_field_count(&key_type)? {
        fields_end = read_string(blob, fields_end)?.1;
    }

    let mut key = Vec::with_capacity(4 + key_type.len() + fields_end - fields_start);
    key.extend_from_slice(&(key_type.len() as u32).to_be_bytes());
    key.extend_from_slice(key_type.as_bytes());
    key.extend_from_slice(&blob[fields_start..fields_end]);

    Some(SshHostKey {
        bits: key_bits(&key_type, &blob[fields_start..fields_end]),
        fingerprint: fingerprint(&key),
        key_type,
        certificate: true
    })
}

fn key_field_count(key_type: &str) -> Option<usize> {
    match key_type {
        "ssh-rsa" => Some(2),
        "ssh-dss" => Some(4),
        "ssh-ed25519" => Some(1),
        "sk-ssh-ed25519@openssh.com" => Some(2),
        _ if key_type.starts_with("ecdsa-sha2-") => Some(2),
        _ if key_type.starts_with("sk-ecdsa-sha2-") => Some(3),
        _ => None
    }
}

fn key_bits(key_type: &str, fields: &[u8]) -> Option<u32> {
    match key_type {
        "ssh-rsa" => {
            let (_, cursor) = read_string(fields, 0)?;
            Some(bit_length(read_string(fields, cursor)?.0))
        },
        "ssh-dss" => Some(bit_length(read_string(fields, 0)?.0)),
        "ssh-ed25519" | "sk-ssh-ed25519@openssh.com" => Some(256),
        "ssh-ed448" => Some(456),
        _ if key_type.starts_with("ecdsa-sha2-") || key_type.starts_with("sk-ecdsa-sha2-") => {
            match read_string(fields, 0)?.0 {
                b"nistp256" => Some(256),
                b"nistp384" => Some(384),
                b"nistp521" => Some(521),
                _ => None
            }
        },
        _ => None
    }
}

fn fingerprint(key: &[u8]) -> String {
    format!("SHA256:{}", base64::engine::general_purpose::STANDARD_NO_PAD.encode(Sha256::digest(key)))
}

fn read_string(data: &[u8], cursor: usize) -> Option<(&[u8], usize)> {
    let start = cursor.checked_add(4)?;
    let end = start.checked_add(BigEndian::read_u32(data.get(cursor..start)?) as usize)?;

    Some((data.get(start..end)?, end))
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

    fn kex_init_of(lists: [&str; 8]) -> Vec<u8> {
        let mut packet = vec![6, KEX_INIT_MESSAGE_CODE];
        packet.extend_from_slice(&[0xA7; KEX_INIT_COOKIE_LENGTH]);
        for list in lists.iter().chain(["", ""].iter()) {
            packet.extend_from_slice(&(list.len() as u32).to_be_bytes());
            packet.extend_from_slice(list.as_bytes());
        }
        packet.extend_from_slice(&[0; 5 + 6]);

        packet
    }

    fn algorithms_of(lists: [&str; 8]) -> SshAlgorithms {
        let packet = kex_init_of(lists);
        parse_kex_init(&packet, packet.len()).unwrap()
    }

    fn string(value: &[u8]) -> Vec<u8> {
        [&(value.len() as u32).to_be_bytes()[..], value].concat()
    }

    fn packet(message_code: u8, payload: &[u8]) -> Vec<u8> {
        let mut packet = ((payload.len() + 2 + 6) as u32).to_be_bytes().to_vec();
        packet.extend_from_slice(&[6, message_code]);
        packet.extend_from_slice(payload);
        packet.extend_from_slice(&[0x5a; 6]);

        packet
    }

    fn key(base64: &str) -> Vec<u8> {
        base64::engine::general_purpose::STANDARD.decode(base64).unwrap()
    }

    // Keys made for these tests. The fingerprints and sizes are what ssh-keygen -l prints for them.
    const ED25519_KEY: &str = "AAAAC3NzaC1lZDI1NTE5AAAAICEQUpRidqBD4XRufaP9yxYYUsHICW7q0PGItjkW1YRy";
    const ED25519_FINGERPRINT: &str = "SHA256:Paxdj4tAcERNlWan9iLUSavVr9vbH2DwhPISbwXveMo";
    const ED25519_CERTIFICATE: &str = concat!(
        "AAAAIHNzaC1lZDI1NTE5LWNlcnQtdjAxQG9wZW5zc2guY29tAAAAINCKu8jjhDUUGXEf31TikK5z8GurSG8pTt/1Ux9qB1DhAAAA",
        "ICEQUpRidqBD4XRufaP9yxYYUsHICW7q0PGItjkW1YRyAAAAAAAAAAAAAAACAAAABGhvc3QAAAANAAAACTEyNy4wLjAuMQAAAAAA",
        "AAAA//////////8AAAAAAAAAAAAAAAAAAAAzAAAAC3NzaC1lZDI1NTE5AAAAIGyPMCritqy4TalkvjFDIJ4b/y+spogMYZAXOzOQ",
        "IJLgAAAAUwAAAAtzc2gtZWQyNTUxOQAAAECxo0WUq2iTB175EBUcNxVOunPzGbaWuL2uEHvYOEfS5H4WHb2BsKc/fl85Rakd1qn+",
        "8DKFBd0f0hK5Ww7QAowF"
    );
    const RSA_1024_KEY: &str = concat!(
        "AAAAB3NzaC1yc2EAAAADAQABAAAAgQCStvfGSnK810HKpwkjHWxbkiSUBQu/tJecI1nhStVVtPXOpYN/djrdBe//RaLpPGw2SqTm",
        "mWcqHN23Gxzg7YbzlpYFCK2lLDyBlj9tFHsO2haJxk8xAy1QNwNwlzVFAYBeRLdPaw0A+tMC1hulO1bqEjsdR9FnGQiIgCMXTLFA",
        "jw=="
    );
    const RSA_1024_FINGERPRINT: &str = "SHA256:ws8ejfS251m/1gjSSUjIQRSDc0ql2eS7b52Z+xMSvo8";
    const ECDSA_521_KEY: &str = concat!(
        "AAAAE2VjZHNhLXNoYTItbmlzdHA1MjEAAAAIbmlzdHA1MjEAAACFBABPdai6KS8a7DnMjONCZVJaGkoROV2uXfyd9mJLntsjgoIl",
        "8mXSL45cKlJMfCLl+wE1qzHEHN8fpZozk0igy17tfgFkHaQ2NcMjEdbpKbcqa7uNy9qXsitrAdwvLiG832X2wYVmd92Kz2Y2MlfL",
        "JB/tjs+hlp2k2UR2tJtSfzlSGH5DNA=="
    );
    const ECDSA_521_FINGERPRINT: &str = "SHA256:jQSAG9o4FPAYlDYlQT0BoUO2C1j4BxgOTD/cU5Or2+U";

    #[test]
    fn keeps_the_algorithm_lists() {
        let algorithms = algorithms_of([
            "curve25519-sha256,ext-info-c", "ssh-ed25519,rsa-sha2-512", "aes256-ctr", "aes128-ctr", "hmac-sha2-256",
            "hmac-sha1", "none,zlib", "none"
        ]);

        assert_eq!(algorithms.kex, vec!["curve25519-sha256", "ext-info-c"]);
        assert_eq!(algorithms.host_key, vec!["ssh-ed25519", "rsa-sha2-512"]);
        assert_eq!(algorithms.encryption_client_to_server, vec!["aes256-ctr"]);
        assert_eq!(algorithms.encryption_server_to_client, vec!["aes128-ctr"]);
        assert_eq!(algorithms.mac_client_to_server, vec!["hmac-sha2-256"]);
        assert_eq!(algorithms.mac_server_to_client, vec!["hmac-sha1"]);
        assert_eq!(algorithms.compression_client_to_server, vec!["none", "zlib"]);
        assert_eq!(algorithms.compression_server_to_client, vec!["none"]);
    }

    #[test]
    fn algorithm_lists_have_limits() {
        let many = (0..200).map(|i| format!("name-{}", i)).collect::<Vec<_>>().join(",");
        let long = format!("{},short,,{}", "x".repeat(MAX_ALGORITHM_NAME_LENGTH + 1), "y".repeat(MAX_ALGORITHM_NAME_LENGTH));
        let algorithms = algorithms_of([&many, &long, "", "", "", "", "", ""]);

        assert_eq!(algorithms.kex.len(), MAX_ALGORITHMS_PER_LIST);
        assert_eq!(algorithms.kex[63], "name-63");
        assert_eq!(algorithms.host_key, vec!["short".to_string(), "y".repeat(MAX_ALGORITHM_NAME_LENGTH)]);
        assert!(algorithms.encryption_client_to_server.is_empty());
    }

    #[test]
    fn negotiates_the_first_name_of_the_client_that_the_server_has() {
        let client = algorithms_of([
            "kex-strict-c-v00@openssh.com,ext-info-c,mlkem768x25519-sha256,curve25519-sha256",
            "ssh-ed25519,rsa-sha2-512,ssh-rsa", "aes256-ctr,chacha20-poly1305@openssh.com",
            "chacha20-poly1305@openssh.com,aes256-ctr", "hmac-sha2-512,hmac-sha1", "hmac-sha2-512,hmac-sha1",
            "none,zlib@openssh.com", "zlib@openssh.com,none"
        ]);
        let server = algorithms_of([
            "curve25519-sha256,mlkem768x25519-sha256,ext-info-c,kex-strict-c-v00@openssh.com",
            "ssh-rsa,rsa-sha2-512", "chacha20-poly1305@openssh.com,aes256-ctr",
            "chacha20-poly1305@openssh.com,aes256-ctr", "hmac-sha1,hmac-sha2-512", "hmac-sha1,hmac-sha2-512",
            "none,zlib@openssh.com", "none,zlib@openssh.com"
        ]);

        let negotiated = negotiate(&client, &server);
        assert_eq!(negotiated.kex.as_deref(), Some("mlkem768x25519-sha256"));
        assert_eq!(negotiated.host_key.as_deref(), Some("rsa-sha2-512"));
        assert_eq!(negotiated.encryption_client_to_server.as_deref(), Some("aes256-ctr"));
        assert_eq!(negotiated.encryption_server_to_client.as_deref(), Some("chacha20-poly1305@openssh.com"));
        assert_eq!(negotiated.mac_client_to_server.as_deref(), Some("hmac-sha2-512"));
        assert_eq!(negotiated.mac_server_to_client, None);
        assert_eq!(negotiated.compression_client_to_server.as_deref(), Some("none"));
        assert_eq!(negotiated.compression_server_to_client.as_deref(), Some("zlib@openssh.com"));
    }

    #[test]
    fn negotiates_nothing_without_a_common_name() {
        let client = algorithms_of(["curve25519-sha256", "ssh-ed25519", "aes256-ctr", "aes256-ctr", "", "", "none", "none"]);
        let server = algorithms_of([
            "diffie-hellman-group1-sha1", "ssh-rsa", "3des-cbc", "3des-cbc", "hmac-sha1", "hmac-sha1", "none", "none"
        ]);

        let negotiated = negotiate(&client, &server);
        assert_eq!(negotiated.kex, None);
        assert_eq!(negotiated.host_key, None);
        assert_eq!(negotiated.encryption_client_to_server, None);
        assert_eq!(negotiated.mac_client_to_server, None);
        assert_eq!(negotiated.compression_client_to_server.as_deref(), Some("none"));
    }

    #[test]
    fn ciphers_that_authenticate_themselves() {
        for cipher in ["chacha20-poly1305@openssh.com", "aes128-gcm@openssh.com", "aes256-gcm@openssh.com", "AEAD_AES_256_GCM"] {
            assert!(authenticates_itself(cipher), "{}", cipher);
        }

        for cipher in ["aes256-ctr", "aes128-cbc", "3des-cbc", "arcfour256", "none"] {
            assert!(!authenticates_itself(cipher), "{}", cipher);
        }
    }

    #[test]
    fn reads_the_host_key_of_the_key_exchange_reply() {
        let reply = [string(&key(ED25519_KEY)), string(&[0x42; 32]), string(&[0x43; 83])].concat();
        let stream = [packet(IGNORE_MESSAGE_CODE, &string(b"")), packet(KEX_REPLY_MESSAGE_CODE, &reply), packet(21, &[])].concat();

        let (host_key, group) = key_exchange_reply(&stream, 0, Some("mlkem768x25519-sha256"));
        assert_eq!(host_key, Some(SshHostKey {
            key_type: "ssh-ed25519".to_string(),
            bits: Some(256),
            fingerprint: ED25519_FINGERPRINT.to_string(),
            certificate: false
        }));
        assert_eq!(group, None);

        assert_eq!(key_exchange_reply(&stream, 0, None), (None, None));
        assert_eq!(key_exchange_reply(&stream, 0, Some("gss-group14-sha256-toWM5Slw5Ew8Mqkay+al2g==")), (None, None));
        // Message 31 of a group exchange is the group, and what follows here is no number.
        assert_eq!(key_exchange_reply(&stream, 0, Some("diffie-hellman-group-exchange-sha256")).0, None);
    }

    #[test]
    fn reads_the_host_key_of_a_packet_that_is_not_complete() {
        let host_key = string(&key(ED25519_KEY));
        let reply = [host_key.clone(), string(&[0x42; 1120]), string(&[0x43; 83])].concat();
        let stream = packet(KEX_REPLY_MESSAGE_CODE, &reply);
        let key_end = 4 + 2 + host_key.len();

        for length in 0..stream.len() {
            let (read, _) = key_exchange_reply(&stream[..length], 0, Some("mlkem768x25519-sha256"));
            assert_eq!(read.is_some(), length >= key_end, "{}", length);
        }
    }

    #[test]
    fn reads_group_and_host_key_of_a_group_exchange() {
        let mut prime = vec![0x00, 0x9f];
        prime.extend_from_slice(&[0x11; 255]);
        let group = [string(&prime), string(&[0x02])].concat();
        let reply = [string(&key(ECDSA_521_KEY)), string(&[0x42; 257]), string(&[0x43; 139])].concat();
        let group_packet = packet(KEX_DH_GEX_GROUP_MESSAGE_CODE, &group);
        let stream = [group_packet.clone(), packet(KEX_DH_GEX_REPLY_MESSAGE_CODE, &reply)].concat();

        let unnamed = Some(SshKexGroup { bits: 2048, name: None });
        let (host_key, group) = key_exchange_reply(&stream, 0, Some("diffie-hellman-group-exchange-sha256"));
        assert_eq!(group, unnamed);
        assert_eq!(host_key, Some(SshHostKey {
            key_type: "ecdsa-sha2-nistp521".to_string(),
            bits: Some(521),
            fingerprint: ECDSA_521_FINGERPRINT.to_string(),
            certificate: false
        }));

        // The group alone, while the reply is on its way.
        let (host_key, group) = key_exchange_reply(&stream[..group_packet.len() + 20], 0, Some("diffie-hellman-group-exchange-sha1"));
        assert_eq!((host_key, group), (None, unnamed));
        assert_eq!(key_exchange_reply(&stream[..group_packet.len() - 1], 0, Some("diffie-hellman-group-exchange-sha1")), (None, None));
    }

    #[test]
    fn recognizes_a_well_known_group_of_a_group_exchange() {
        use crate::helpers::dh_groups::tests::{bytes, FFDHE2048_PRIME, MODP2048S256_PRIME};

        // A number with the highest bit set is sent with a leading zero.
        for (prime, name) in [(MODP2048S256_PRIME, "modp2048s256"), (FFDHE2048_PRIME, "ffdhe2048")] {
            let group = [string(&[&[0x00][..], &bytes(prime)].concat()), string(&[0x02])].concat();
            let stream = packet(KEX_DH_GEX_GROUP_MESSAGE_CODE, &group);

            let (_, group) = key_exchange_reply(&stream, 0, Some("diffie-hellman-group-exchange-sha256"));
            assert_eq!(group, Some(SshKexGroup { bits: 2048, name: Some(name) }));
        }
    }

    #[test]
    fn reads_the_first_group_of_a_group_exchange() {
        use crate::helpers::dh_groups::tests::{bytes, FFDHE2048_PRIME, MODP2048S256_PRIME};

        let group = |prime: &[u8]| packet(KEX_DH_GEX_GROUP_MESSAGE_CODE, &[string(prime), string(&[0x02])].concat());
        let read = |stream: &[u8]| key_exchange_reply(stream, 0, Some("diffie-hellman-group-exchange-sha256")).1;

        let stream = [group(&bytes(MODP2048S256_PRIME)), group(&bytes(FFDHE2048_PRIME))].concat();
        assert_eq!(read(&stream), Some(SshKexGroup { bits: 2048, name: Some("modp2048s256") }));

        let stream = [group(&bytes(FFDHE2048_PRIME)), packet(KEX_DH_GEX_GROUP_MESSAGE_CODE, &[0xFF; 3])].concat();
        assert_eq!(read(&stream), Some(SshKexGroup { bits: 2048, name: Some("ffdhe2048") }));

        assert_eq!(read(&group(&[0x00, 0x00])), None);
    }

    #[test]
    fn key_exchange_methods_that_name_their_group() {
        assert_eq!(named_group(Some("diffie-hellman-group1-sha1")), Some(SshKexGroup { bits: 1024, name: Some("modp1024") }));
        assert_eq!(named_group(Some("diffie-hellman-group14-sha256")), Some(SshKexGroup { bits: 2048, name: Some("modp2048") }));
        assert_eq!(named_group(Some("diffie-hellman-group-exchange-sha256")), None);
        assert_eq!(named_group(Some("curve25519-sha256")), None);
        assert_eq!(named_group(None), None);
    }

    #[test]
    fn reads_key_sizes() {
        let rsa = host_key(&key(RSA_1024_KEY)).unwrap();
        assert_eq!((rsa.key_type.as_str(), rsa.bits, rsa.fingerprint.as_str()), ("ssh-rsa", Some(1024), RSA_1024_FINGERPRINT));

        let unknown = host_key(&[string(b"ssh-new@example.org"), string(&[1, 2, 3])].concat()).unwrap();
        assert_eq!((unknown.key_type.as_str(), unknown.bits, unknown.certificate), ("ssh-new@example.org", None, false));
    }

    #[test]
    fn fingerprint_of_a_certificate_is_the_one_of_its_key() {
        let certificate = host_key(&key(ED25519_CERTIFICATE)).unwrap();

        assert_eq!(certificate, SshHostKey {
            key_type: "ssh-ed25519".to_string(),
            bits: Some(256),
            fingerprint: ED25519_FINGERPRINT.to_string(),
            certificate: true
        });
    }

    #[test]
    fn rejects_host_keys_that_cannot_be_read() {
        assert_eq!(host_key(&[]), None);
        assert_eq!(host_key(&string(b"")), None);
        assert_eq!(host_key(&string(b"ssh,rsa")), None);
        assert_eq!(host_key(&string(&[b'x'; MAX_ALGORITHM_NAME_LENGTH + 1])), None);
        assert_eq!(host_key(&[0xff, 0xff, 0xff, 0xff, b's']), None);
        assert_eq!(host_key(&vec![0; MAX_HOST_KEY_LENGTH + 1]), None);
        assert_eq!(host_key(&[string(b"ssh-unknown-cert-v01@openssh.com"), string(&[0; 32])].concat()), None);

        let certificate = key(ED25519_CERTIFICATE);
        for length in 0..certificate.len() {
            let _ = host_key(&certificate[..length]);
        }
        assert_eq!(host_key(&certificate[..80]), None);

        let oversized = (MAX_PACKET_LENGTH as u32 + 1).to_be_bytes();
        assert_eq!(key_exchange_reply(&[&oversized[..], &[6, KEX_REPLY_MESSAGE_CODE]].concat(), 0, Some("curve25519-sha256")), (None, None));
    }

    #[test]
    fn key_exchange_init_with_zero_padding() {
        let packet = kex_init(&[0; 6], 0, 0);
        assert!(parse_kex_init(&packet, packet.len()).is_ok());
    }

    // PuTTY and others fill the padding with random bytes.
    #[test]
    fn key_exchange_init_with_random_padding() {
        let packet = kex_init(&[0x67, 0xa9, 0xf6, 0x4e, 0x11, 0xe0, 0xf7, 0xbb, 0x08], 0, 0);
        assert!(parse_kex_init(&packet, packet.len()).is_ok());

        let packet = kex_init(&[0xff; 255], 1, 0);
        assert!(parse_kex_init(&packet, packet.len()).is_ok());
    }

    #[test]
    fn key_exchange_init_followed_by_more_of_the_stream() {
        let packet = kex_init(&[0x31; 8], 0, 0);
        let mut stream = packet.clone();
        stream.extend_from_slice(&[0x00, 0x00, 0x00, 0x2c, 0x06, 0x1e, 0x42]);

        assert!(parse_kex_init(&stream, packet.len()).is_ok());
    }

    #[test]
    fn reads_past_ignore_and_debug_messages() {
        let init = kex_init(&[0x31; 8], 0, 0);
        let framed = |packet: &[u8]| [&(packet.len() as u32).to_be_bytes()[..], packet].concat();

        let ignore = [0x04, IGNORE_MESSAGE_CODE, 0, 0, 0, 0, 1, 2, 3, 4];
        let debug = [0x04, DEBUG_MESSAGE_CODE, 0, 1, 2, 3, 4];
        let stream = [framed(&ignore), framed(&debug), framed(&init)].concat();

        assert_eq!(key_exchange_init(&stream, 0), Some((&init[..], stream.len())));
        assert_eq!(key_exchange_init(&framed(&init), 0), Some((&init[..], init.len() + 4)));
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
        assert!(parse_kex_init(&other_message, other_message.len()).is_err());

        // Servers take any value of the reserved field and of the flag.
        let reserved = kex_init(&[0x31; 8], 0, 7);
        assert!(parse_kex_init(&reserved, reserved.len()).is_ok());

        let flag = kex_init(&[0x31; 8], 2, 0);
        assert!(parse_kex_init(&flag, flag.len()).is_ok());

        let short_padding = kex_init(&[0x31; 3], 0, 0);
        assert!(parse_kex_init(&short_padding, short_padding.len()).is_err());

        let mut padding_longer_than_packet = good.clone();
        padding_longer_than_packet[0] = 255;
        assert!(parse_kex_init(&padding_longer_than_packet, padding_longer_than_packet.len()).is_err());

        let mut list_longer_than_packet = good.clone();
        list_longer_than_packet[2 + KEX_INIT_COOKIE_LENGTH..2 + KEX_INIT_COOKIE_LENGTH + 4]
            .copy_from_slice(&u32::MAX.to_be_bytes());
        assert!(parse_kex_init(&list_longer_than_packet, list_longer_than_packet.len()).is_err());

        let mut binary_name = good.clone();
        binary_name[2 + KEX_INIT_COOKIE_LENGTH + 4] = 0x00;
        assert!(parse_kex_init(&binary_name, binary_name.len()).is_err());

        assert!(parse_kex_init(&good, good.len() + 1).is_err());
        assert!(parse_kex_init(&good, good.len() - 1).is_err());
        assert!(parse_kex_init(&[], 0).is_err());

        for length in 0..good.len() {
            let _ = parse_kex_init(&good[..length], length);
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
