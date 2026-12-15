use std::collections::HashMap;
use byteorder::{BigEndian, ByteOrder};
use crate::wired::packets::{Datagram, MdnsServiceRecord};

const TYPE_PTR: u16 = 12;
const TYPE_TXT: u16 = 16;
const TYPE_SRV: u16 = 33;
const CLASS_IN: u16 = 1;

const HEADER_BYTES: usize = 12;
const MAX_RECORDS: usize = 512;
const MAX_NAME_BYTES: usize = 255;
const MAX_NAME_LABELS: usize = 16;
const MAX_NAME_POINTERS: usize = 32;
const MAX_SERVICES_PER_PACKET: usize = 128;

pub const MAX_TXT_STRINGS: usize = 64;
pub const MAX_TXT_BYTES: usize = 4096;

/*
 * Not read with the DNS parser: that one keeps the answer section only, lowercases names, joins TXT strings into
 * one name and gives up on the whole packet at a record type it does not know.
 *
 * Queries are ignored: they list records of other devices the sender already knows.
 *
 * Where resolvers read a packet differently, it is read like the most lenient of them. A device must not be able
 * to announce a service to its clients in a way that is not recorded here.
 */
pub fn parse(udp: &Datagram) -> Option<Vec<MdnsServiceRecord>> {
    let packet = &udp.payload;
    if packet.len() < HEADER_BYTES {
        return None;
    }

    // Resolvers ignore a response with a response code.
    if packet[2] & 0x80 == 0 || packet[2] & 0x78 != 0 || packet[3] & 0x0F != 0 {
        return None;
    }

    let questions = BigEndian::read_u16(&packet[4..6]) as usize;
    let records = BigEndian::read_u16(&packet[6..8]) as usize
        + BigEndian::read_u16(&packet[8..10]) as usize
        + BigEndian::read_u16(&packet[10..12]) as usize;

    let mut cursor = HEADER_BYTES;
    for _ in 0..questions {
        cursor = skip_name(packet, cursor)?.checked_add(4)?;
        if cursor > packet.len() {
            return None;
        }
    }

    let mut services: HashMap<(String, Option<String>), MdnsServiceRecord> = HashMap::new();

    // A packet that was cut off, or that counts more records than it holds, still counts for the records it has.
    for _ in 0..records.min(MAX_RECORDS) {
        let owner_start = cursor;
        let Some(next) = skip_name(packet, owner_start) else { break };
        if next + 10 > packet.len() {
            break;
        }

        let record_type = BigEndian::read_u16(&packet[next..next + 2]);
        // The top bit of the class is the cache flush flag.
        let class = BigEndian::read_u16(&packet[next + 2..next + 4]) & 0x7FFF;
        let data_length = BigEndian::read_u16(&packet[next + 8..next + 10]) as usize;
        let data_start = next + 10;
        let data_end = data_start + data_length;
        if data_end > packet.len() {
            break;
        }
        cursor = data_end;

        if class != CLASS_IN || !matches!(record_type, TYPE_PTR | TYPE_SRV | TYPE_TXT) {
            continue;
        }

        let Some((owner, _)) = read_name(packet, owner_start) else { continue };

        match record_type {
            TYPE_PTR => {
                // Resolvers drop a record with a name that does not fill its data.
                let Some((target, target_end)) = read_name(packet, data_start) else { continue };
                if target_end != data_end {
                    continue;
                }

                if is_service_enumeration(&owner) {
                    if let Some((service_type, None)) = service_of(&target) {
                        entry(&mut services, service_type, None);
                    }
                } else if let (Some((_, None)), Some((service_type, Some(instance)))) = (service_of(&owner), service_of(&target)) {
                    entry(&mut services, service_type, Some(instance));
                }
            },
            TYPE_SRV => {
                let Some((service_type, Some(instance))) = service_of(&owner) else { continue };
                if data_length < 7 {
                    continue;
                }

                let port = BigEndian::read_u16(&packet[data_start + 4..data_start + 6]);
                let host = read_name(packet, data_start + 6)
                    .filter(|(_, end)| *end == data_end)
                    .map(|(labels, _)| labels.iter().map(|label| printable(label)).collect::<Vec<String>>().join("."))
                    .filter(|host| !host.is_empty());

                if let Some(service) = entry(&mut services, service_type, Some(instance)) {
                    service.port = Some(port);
                    if host.is_some() {
                        service.host = host;
                    }
                }
            },
            _ => {
                let Some((service_type, Some(instance))) = service_of(&owner) else { continue };
                let txt = read_txt(&packet[data_start..data_end]);

                if let Some(service) = entry(&mut services, service_type, Some(instance)) {
                    service.txt = Some(txt);
                }
            }
        }
    }

    if services.is_empty() {
        None
    } else {
        Some(services.into_values().collect())
    }
}

fn entry(services: &mut HashMap<(String, Option<String>), MdnsServiceRecord>,
         service_type: String,
         instance: Option<String>) -> Option<&mut MdnsServiceRecord> {
    let key = (service_type, instance);
    if !services.contains_key(&key) && services.len() >= MAX_SERVICES_PER_PACKET {
        return None;
    }

    Some(services.entry(key.clone()).or_insert_with(|| MdnsServiceRecord {
        service_type: key.0,
        instance: key.1,
        host: None,
        port: None,
        txt: None
    }))
}

fn is_service_enumeration(labels: &[&[u8]]) -> bool {
    labels.len() == 4
        && labels[0].eq_ignore_ascii_case(b"_services")
        && labels[1].eq_ignore_ascii_case(b"_dns-sd")
        && labels[2].eq_ignore_ascii_case(b"_udp")
        && labels[3].eq_ignore_ascii_case(b"local")
}

/*
 * An instance name is one label by the specification. More labels in front of the service type are taken as one
 * name with dots. The labels are judged as they were sent: cleaned first, "_i\x01pp" would pass as "_ipp".
 */
fn service_of(labels: &[&[u8]]) -> Option<(String, Option<String>)> {
    let n = labels.len();
    if n < 3 || !labels[n - 1].eq_ignore_ascii_case(b"local") {
        return None;
    }

    let protocol = labels[n - 2].to_ascii_lowercase();
    if protocol != b"_tcp" && protocol != b"_udp" {
        return None;
    }

    let service = labels[n - 3].to_ascii_lowercase();
    if service.len() < 2 || service[0] != b'_'
        || !service[1..].iter().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || *b == b'-' || *b == b'_') {
        return None;
    }

    // Names for browsing domains and for the enumeration of service types.
    if service == b"_dns-sd" {
        return None;
    }

    let service_type = format!("{}.{}", String::from_utf8_lossy(&service), String::from_utf8_lossy(&protocol));

    let front = &labels[..n - 3];
    if front.is_empty() || (front.len() > 1 && front[front.len() - 1].eq_ignore_ascii_case(b"_sub")) {
        return Some((service_type, None));
    }

    Some((service_type, Some(instance_name(front))))
}

// A name of nothing but bytes that are not shown is still a name to resolvers. It is kept with its bytes written out.
fn instance_name(labels: &[&[u8]]) -> String {
    let name = labels.iter().map(|label| printable(label)).collect::<Vec<String>>().join(".");
    if !name.trim().is_empty() {
        return name;
    }

    labels.iter()
        .map(|label| label.iter().map(|b| format!("\\{:03}", b)).collect::<String>())
        .collect::<Vec<String>>()
        .join(".")
}

fn skip_name(packet: &[u8], offset: usize) -> Option<usize> {
    let mut position = offset;

    loop {
        let length = *packet.get(position)? as usize;

        if length == 0 {
            return Some(position + 1);
        }

        if length & 0xC0 == 0xC0 {
            packet.get(position + 1)?;
            return Some(position + 2);
        }

        if length & 0xC0 != 0 {
            return None;
        }

        position += 1 + length;
    }
}

// A compression pointer may point forwards, which one of the common resolvers follows. The limits on pointers,
// labels and bytes end a name that loops.
fn read_name(packet: &[u8], offset: usize) -> Option<(Vec<&[u8]>, usize)> {
    let mut labels = Vec::new();
    let mut position = offset;
    let mut next: Option<usize> = None;
    let mut pointers = 0;
    let mut bytes = 0;

    loop {
        let length = *packet.get(position)? as usize;

        if length == 0 {
            return Some((labels, next.unwrap_or(position + 1)));
        }

        if length & 0xC0 == 0xC0 {
            let low = *packet.get(position + 1)? as usize;
            let target = ((length & 0x3F) << 8) | low;
            pointers += 1;
            if target < HEADER_BYTES || pointers > MAX_NAME_POINTERS {
                return None;
            }

            if next.is_none() {
                next = Some(position + 2);
            }
            position = target;
            continue;
        }

        // The other two label types are not used.
        if length & 0xC0 != 0 {
            return None;
        }

        let label = packet.get(position + 1..position + 1 + length)?;
        bytes += length + 1;
        if bytes > MAX_NAME_BYTES || labels.len() >= MAX_NAME_LABELS {
            return None;
        }

        labels.push(label);
        position += 1 + length;
    }
}

fn read_txt(data: &[u8]) -> Vec<String> {
    let mut strings = Vec::new();
    let mut cursor = 0;
    let mut bytes = 0;

    while cursor < data.len() && strings.len() < MAX_TXT_STRINGS {
        let length = data[cursor] as usize;
        cursor += 1;

        let Some(raw) = data.get(cursor..cursor + length) else { break };
        cursor += length;

        bytes += length;
        if bytes > MAX_TXT_BYTES {
            break;
        }

        let string = printable(raw);
        if !string.is_empty() {
            strings.push(string);
        }
    }

    strings
}

// Names and TXT strings come from the network and are stored and shown as text. A byte that is no text becomes one
// character of one byte, so that text never gets longer than it was sent.
fn printable(raw: &[u8]) -> String {
    String::from_utf8_lossy(raw).chars()
        .filter(|c| !c.is_control() && !changes_how_text_is_shown(*c))
        .map(|c| if c == char::REPLACEMENT_CHARACTER { '?' } else { c })
        .collect()
}

fn changes_how_text_is_shown(c: char) -> bool {
    matches!(c, '\u{061C}' | '\u{200B}' | '\u{200E}' | '\u{200F}' | '\u{2028}'..='\u{202E}' | '\u{2066}'..='\u{2069}' | '\u{FEFF}')
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashSet;
    use std::net::IpAddr;
    use std::sync::Mutex;
    use chrono::Utc;
    use crate::protocols::parsers::l4_key::L4Key;

    fn datagram(payload: Vec<u8>) -> Datagram {
        let source: IpAddr = "192.168.0.131".parse().unwrap();
        let destination: IpAddr = "224.0.0.251".parse().unwrap();

        Datagram {
            session_key: L4Key::new(source, 5353, destination, 5353),
            source_mac: Some("94:83:C4:CE:D3:B0".to_string()),
            destination_mac: Some("01:00:5E:00:00:FB".to_string()),
            source_address: source,
            destination_address: destination,
            source_port: 5353,
            destination_port: 5353,
            size: payload.len() as u32,
            payload,
            timestamp: Utc::now(),
            tags: Mutex::new(HashSet::new())
        }
    }

    fn name(labels: &[&str]) -> Vec<u8> {
        let mut out = Vec::new();
        for label in labels {
            out.push(label.len() as u8);
            out.extend_from_slice(label.as_bytes());
        }
        out.push(0);
        out
    }

    fn record(owner: &[u8], record_type: u16, data: &[u8]) -> Vec<u8> {
        let mut out = owner.to_vec();
        out.extend_from_slice(&record_type.to_be_bytes());
        out.extend_from_slice(&0x8001u16.to_be_bytes());
        out.extend_from_slice(&120u32.to_be_bytes());
        out.extend_from_slice(&(data.len() as u16).to_be_bytes());
        out.extend_from_slice(data);
        out
    }

    fn txt(strings: &[&str]) -> Vec<u8> {
        let mut out = Vec::new();
        for s in strings {
            out.push(s.len() as u8);
            out.extend_from_slice(s.as_bytes());
        }
        out
    }

    fn srv(port: u16, host: &[u8]) -> Vec<u8> {
        let mut out = vec![0, 0, 0, 0];
        out.extend_from_slice(&port.to_be_bytes());
        out.extend_from_slice(host);
        out
    }

    fn packet(flags: u16, answers: &[Vec<u8>], authorities: &[Vec<u8>], additionals: &[Vec<u8>]) -> Vec<u8> {
        let mut out = vec![0, 0];
        out.extend_from_slice(&flags.to_be_bytes());
        out.extend_from_slice(&0u16.to_be_bytes());
        out.extend_from_slice(&(answers.len() as u16).to_be_bytes());
        out.extend_from_slice(&(authorities.len() as u16).to_be_bytes());
        out.extend_from_slice(&(additionals.len() as u16).to_be_bytes());
        for r in answers.iter().chain(authorities).chain(additionals) {
            out.extend_from_slice(r);
        }
        out
    }

    fn only(services: Option<Vec<MdnsServiceRecord>>) -> MdnsServiceRecord {
        let mut services = services.expect("no services");
        assert_eq!(services.len(), 1);
        services.remove(0)
    }

    #[test]
    fn service_type_from_enumeration() {
        let payload = packet(0x8400, &[
            record(&name(&["_services", "_dns-sd", "_udp", "local"]), TYPE_PTR, &name(&["_glinet", "_tcp", "local"]))
        ], &[], &[]);

        let service = only(parse(&datagram(payload)));
        assert_eq!(service.service_type, "_glinet._tcp");
        assert_eq!(service.instance, None);
        assert_eq!(service.txt, None);
    }

    #[test]
    fn instance_with_srv_and_txt_in_additional_section() {
        let instance = name(&["GL-RM10-3b0", "_glinet", "_tcp", "local"]);
        let payload = packet(0x8400, &[
            record(&name(&["_glinet", "_tcp", "local"]), TYPE_PTR, &instance)
        ], &[], &[
            record(&instance, TYPE_SRV, &srv(443, &name(&["glkvm", "local"]))),
            record(&instance, TYPE_TXT, &txt(&["model=GL-RM10", "fw=1.5.0", "flag"]))
        ]);

        let service = only(parse(&datagram(payload)));
        assert_eq!(service.service_type, "_glinet._tcp");
        assert_eq!(service.instance, Some("GL-RM10-3b0".to_string()));
        assert_eq!(service.host, Some("glkvm.local".to_string()));
        assert_eq!(service.port, Some(443));
        assert_eq!(service.txt, Some(vec!["model=GL-RM10".to_string(), "fw=1.5.0".to_string(), "flag".to_string()]));
    }

    #[test]
    fn compressed_names() {
        // The answer starts at offset 12. Its owner "_ipp._tcp.local" is pointed to by the target and by the TXT owner.
        let owner = name(&["_ipp", "_tcp", "local"]);
        let mut target = vec![14];
        target.extend_from_slice(b"Office Printer");
        target.extend_from_slice(&[0xC0, 12]);
        let answer = record(&owner, TYPE_PTR, &target);
        let target_offset = 12 + owner.len() + 10;
        let txt_owner = vec![0xC0, target_offset as u8];
        let payload = packet(0x8400, &[answer], &[], &[
            record(&txt_owner, TYPE_TXT, &txt(&["ty=Brother HL-L2340D series"]))
        ]);

        let service = only(parse(&datagram(payload)));
        assert_eq!(service.service_type, "_ipp._tcp");
        assert_eq!(service.instance, Some("Office Printer".to_string()));
        assert_eq!(service.txt, Some(vec!["ty=Brother HL-L2340D series".to_string()]));
    }

    #[test]
    fn subtype_and_dotted_instance() {
        let payload = packet(0x8400, &[
            record(&name(&["_universal", "_sub", "_ipp", "_tcp", "local"]), TYPE_PTR, &name(&["Printer", "_ipp", "_tcp", "local"])),
            record(&name(&["_sleep-proxy", "_udp", "local"]), TYPE_PTR,
                   &name(&["70-35-60-63.1 Living Room", "_sleep-proxy", "_udp", "local"]))
        ], &[], &[]);

        let mut services = parse(&datagram(payload)).unwrap();
        services.sort_by(|a, b| a.service_type.cmp(&b.service_type));
        assert_eq!(services.len(), 2);
        assert_eq!(services[0].service_type, "_ipp._tcp");
        assert_eq!(services[0].instance, Some("Printer".to_string()));
        assert_eq!(services[1].service_type, "_sleep-proxy._udp");
        assert_eq!(services[1].instance, Some("70-35-60-63.1 Living Room".to_string()));
    }

    #[test]
    fn unknown_record_types_are_skipped() {
        let instance = name(&["Eve Cam", "_hap", "_tcp", "local"]);
        let payload = packet(0x8400, &[
            record(&instance, 47, &[0xC0, 12, 0, 4, 0, 0, 0, 8]),
            record(&name(&["_hap", "_tcp", "local"]), TYPE_PTR, &instance)
        ], &[], &[
            record(&name(&[]), 41, &[]),
            record(&instance, TYPE_TXT, &txt(&["md=Eve Cam 20ECJ9901"]))
        ]);

        let service = only(parse(&datagram(payload)));
        assert_eq!(service.instance, Some("Eve Cam".to_string()));
        assert_eq!(service.txt, Some(vec!["md=Eve Cam 20ECJ9901".to_string()]));
    }

    #[test]
    fn queries_and_other_names_are_ignored() {
        let instance = name(&["Printer", "_ipp", "_tcp", "local"]);

        let query = packet(0x0000, &[record(&name(&["_ipp", "_tcp", "local"]), TYPE_PTR, &instance)], &[], &[]);
        assert!(parse(&datagram(query)).is_none());

        let refused = packet(0x8403, &[record(&name(&["_ipp", "_tcp", "local"]), TYPE_PTR, &instance)], &[], &[]);
        assert!(parse(&datagram(refused)).is_none());

        let payload = packet(0x8400, &[
            record(&name(&["131", "0", "168", "192", "in-addr", "arpa"]), TYPE_PTR, &name(&["glkvm", "local"])),
            record(&name(&["_ipp", "_tcp", "example", "org"]), TYPE_PTR, &name(&["Printer", "_ipp", "_tcp", "example", "org"])),
            record(&name(&["_ipp", "_sctp", "local"]), TYPE_PTR, &name(&["Printer", "_ipp", "_sctp", "local"])),
            record(&name(&["b", "_dns-sd", "_udp", "local"]), TYPE_PTR, &name(&["local"])),
            record(&name(&["_i\u{1}pp", "_tcp", "local"]), TYPE_PTR, &name(&["Printer", "_i\u{1}pp", "_tcp", "local"])),
            record(&name(&["Printer", "_ipp", "_tcp", "lo\u{0}cal"]), TYPE_TXT, &txt(&["a=b"]))
        ], &[], &[]);
        assert!(parse(&datagram(payload)).is_none());
    }

    #[test]
    fn read_like_the_most_lenient_resolver() {
        let instance = name(&["Printer", "_ipp", "_tcp", "local"]);
        let pointer = record(&name(&["_ipp", "_tcp", "local"]), TYPE_PTR, &instance);

        let authority = packet(0x8400, &[], &[pointer.clone()], &[]);
        assert_eq!(only(parse(&datagram(authority))).instance, Some("Printer".to_string()));

        let mut counts = packet(0x8400, &[pointer.clone()], &[], &[]);
        counts[6] = 0xFF;
        counts[8] = 0xFF;
        counts[10] = 0xFF;
        assert_eq!(only(parse(&datagram(counts))).instance, Some("Printer".to_string()));

        let sub = packet(0x8400, &[record(&name(&["_sub", "_ipp", "_tcp", "local"]), TYPE_TXT, &txt(&["a=b"]))], &[], &[]);
        assert_eq!(only(parse(&datagram(sub))).instance, Some("_sub".to_string()));
        let unseen = packet(0x8400, &[record(&name(&["\u{1}\u{2}", "_ipp", "_tcp", "local"]), TYPE_TXT, &txt(&["a=b"]))], &[], &[]);
        assert_eq!(only(parse(&datagram(unseen))).instance, Some("\\001\\002".to_string()));

        let mut forwards = vec![0, 0, 0x84, 0, 0, 0, 0, 1, 0, 0, 0, 0];
        let owner_at = forwards.len();
        forwards.extend_from_slice(&[0xC0, 0]);
        forwards.extend_from_slice(&TYPE_TXT.to_be_bytes());
        forwards.extend_from_slice(&0x8001u16.to_be_bytes());
        forwards.extend_from_slice(&120u32.to_be_bytes());
        let mut data = txt(&["a=b"]);
        let name_at = forwards.len() + 2 + data.len();
        data.extend_from_slice(&instance);
        forwards.extend_from_slice(&(data.len() as u16).to_be_bytes());
        forwards.extend_from_slice(&data);
        forwards[owner_at + 1] = name_at as u8;
        assert_eq!(only(parse(&datagram(forwards))).instance, Some("Printer".to_string()));
    }

    #[test]
    fn records_that_resolvers_drop() {
        let service = name(&["_ipp", "_tcp", "local"]);
        let instance = name(&["Printer", "_ipp", "_tcp", "local"]);

        let mut long = instance.clone();
        long.extend_from_slice(&[1, 2, 3]);
        assert!(parse(&datagram(packet(0x8400, &[record(&service, TYPE_PTR, &long)], &[], &[]))).is_none());
        let empty = packet(0x8400, &[record(&service, TYPE_PTR, &[]), record(&instance, TYPE_TXT, &txt(&["a=b"]))], &[], &[]);
        assert_eq!(only(parse(&datagram(empty))).txt, Some(vec!["a=b".to_string()]));

        let header = packet(0x8400, &[record(&service, TYPE_PTR, &[0xC0, 4])], &[], &[]);
        assert!(parse(&datagram(header)).is_none());

        let labels: Vec<String> = (0..MAX_NAME_LABELS).map(|i| format!("l{}", i)).collect();
        let mut deep: Vec<&str> = labels.iter().map(|l| l.as_str()).collect();
        deep.extend_from_slice(&["_ipp", "_tcp", "local"]);
        assert!(parse(&datagram(packet(0x8400, &[record(&name(&deep), TYPE_TXT, &txt(&["a=b"]))], &[], &[]))).is_none());
    }

    #[test]
    fn text_that_is_not_text() {
        let mut owner = vec![6, b'C', b'a', b'm', 0xFF, 0xFE, b'1'];
        owner.extend_from_slice(&name(&["_http", "_tcp", "local"]));
        let hidden = "ad\u{202E}min=\u{200B}1\u{FEFF}";
        let mut data = vec![hidden.len() as u8];
        data.extend_from_slice(hidden.as_bytes());

        let service = only(parse(&datagram(packet(0x8400, &[record(&owner, TYPE_TXT, &data)], &[], &[]))));
        assert_eq!(service.instance, Some("Cam??1".to_string()));
        assert_eq!(service.txt, Some(vec!["admin=1".to_string()]));
    }

    #[test]
    fn malformed_packets() {
        assert!(parse(&datagram(vec![0; 5])).is_none());

        let mut payload = packet(0x8400, &[
            record(&name(&["_services", "_dns-sd", "_udp", "local"]), TYPE_PTR, &name(&["_glinet", "_tcp", "local"]))
        ], &[], &[]);
        payload[7] = 200;
        assert_eq!(only(parse(&datagram(payload.clone()))).service_type, "_glinet._tcp");

        let looping = packet(0x8400, &[record(&[0xC0, 12], TYPE_PTR, &[0xC0, 12])], &[], &[]);
        assert!(parse(&datagram(looping)).is_none());
        let forwards = packet(0x8400, &[record(&[0xC0, 200], TYPE_PTR, &name(&["x", "_ipp", "_tcp", "local"]))], &[], &[]);
        assert!(parse(&datagram(forwards)).is_none());

        let mut cut = packet(0x8400, &[
            record(&name(&["_ipp", "_tcp", "local"]), TYPE_PTR, &name(&["Printer", "_ipp", "_tcp", "local"]))
        ], &[], &[]);
        let length = cut.len();
        cut.truncate(length - 4);
        assert!(parse(&datagram(cut)).is_none());

        for end in 0..payload.len() {
            let _ = parse(&datagram(payload[..end].to_vec()));
        }
    }

    #[test]
    fn txt_limits_and_control_characters() {
        let instance = name(&["Dev\u{0}ice\n", "_http", "_tcp", "local"]);
        let many: Vec<String> = (0..200).map(|i| format!("k{}=v", i)).collect();
        let many: Vec<&str> = many.iter().map(|s| s.as_str()).collect();
        let payload = packet(0x8400, &[
            record(&instance, TYPE_TXT, &txt(&many))
        ], &[], &[]);

        let service = only(parse(&datagram(payload)));
        assert_eq!(service.instance, Some("Device".to_string()));
        assert_eq!(service.txt.unwrap().len(), MAX_TXT_STRINGS);

        let empty = packet(0x8400, &[record(&name(&["Device", "_http", "_tcp", "local"]), TYPE_TXT, &[0])], &[], &[]);
        assert_eq!(only(parse(&datagram(empty))).txt, Some(vec![]));
    }

}
