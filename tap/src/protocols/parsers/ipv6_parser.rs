use std::net::Ipv6Addr;
use std::sync::Arc;

use anyhow::{bail, Result};
use byteorder::{BigEndian, ByteOrder};
use chrono::{DateTime, Utc};
use crate::helpers::network::to_ipv6_address;
use crate::wired::packets::{EthernetPacket, FragmentIdentification, IpPacket};

pub const HEADER_LENGTH: usize = 40;

pub const HOP_BY_HOP: u8 = 0;
pub const ROUTING: u8 = 43;
pub const FRAGMENT: u8 = 44;
const AUTHENTICATION: u8 = 51;
pub const DESTINATION_OPTIONS: u8 = 60;
const MOBILITY: u8 = 135;
const HOST_IDENTITY: u8 = 139;
const SHIM6: u8 = 140;

pub fn parse_from_ethernet(packet: &Arc<EthernetPacket>) -> Result<IpPacket> {
    parse(
        &packet.data,
        Some(packet.source_mac.clone()),
        Some(packet.destination_mac.clone()),
        packet.timestamp
    )
}

pub struct FixedHeader {
    pub payload_length: usize,
    pub next_header: u8,
    pub hop_limit: u8,
    pub source_address: Ipv6Addr,
    pub destination_address: Ipv6Addr
}

pub fn read_fixed_header(packet: &[u8]) -> Option<FixedHeader> {
    if packet.len() < HEADER_LENGTH || packet[0] >> 4 != 6 {
        return None;
    }

    Some(FixedHeader {
        payload_length: BigEndian::read_u16(&packet[4..6]) as usize,
        next_header: packet[6],
        hop_limit: packet[7],
        source_address: Ipv6Addr::from(<[u8; 16]>::try_from(&packet[8..24]).ok()?),
        destination_address: Ipv6Addr::from(<[u8; 16]>::try_from(&packet[24..40]).ok()?)
    })
}

pub fn parse_raw(packet: &[u8], timestamp: DateTime<Utc>) -> Result<IpPacket> {
    parse(packet, None, None, timestamp)
}

fn parse(packet: &[u8],
         source_mac: Option<String>,
         destination_mac: Option<String>,
         timestamp: DateTime<Utc>) -> Result<IpPacket> {
    if packet.len() < HEADER_LENGTH {
        bail!("Payload too short.");
    }

    if packet[0] >> 4 != 6 {
        bail!("Not an IPv6 packet.");
    }

    let traffic_class = ((packet[0] & 0x0F) << 4) | (packet[1] >> 4);
    let payload_length = BigEndian::read_u16(&packet[4..6]) as usize;
    let hop_limit = packet[7];
    let source_address = to_ipv6_address(&packet[8..24]);
    let destination_address = to_ipv6_address(&packet[24..40]);

    // The capture can be longer than the packet: Ethernet pads short frames.
    let total_length = HEADER_LENGTH + payload_length;
    if total_length > packet.len() {
        bail!("Invalid payload length.");
    }

    let headers = walk_extension_headers(packet, packet[6], HEADER_LENGTH, total_length)?;

    Ok(IpPacket {
        source_mac,
        destination_mac,
        header_length: headers.end,
        total_length,
        source_address,
        destination_address,
        ttl: hop_limit,
        protocol: headers.next_header,
        payload: packet[headers.end..total_length].to_vec(),
        size: packet.len() as u32,
        timestamp,
        ip_tos: traffic_class,
        df: None,
        more_fragments: headers.fragment.as_ref().is_some_and(|f| f.more_fragments),
        fragment_offset: headers.fragment.as_ref().map_or(0, |f| f.offset),
        identification: None,
        fragment_identification: headers.fragment.map(|f| FragmentIdentification::Ipv6(f.identification)),
        source_routed: headers.source_routed
    })
}

struct ExtensionHeaders {
    next_header: u8,
    end: usize,
    fragment: Option<Fragment>,
    atomic_fragment: bool,
    source_routed: bool
}

struct Fragment {
    identification: u32,
    // In units of eight bytes.
    offset: u16,
    more_fragments: bool
}

/*
 * Stops behind the fragment header of a fragment. What follows it is a piece of the packet, and any
 * header in that piece is only read once the packet is whole.
 */
fn walk_extension_headers(data: &[u8], mut next_header: u8, mut cursor: usize, end: usize) -> Result<ExtensionHeaders> {
    let mut atomic_fragment = false;
    let mut rejected_option = false;
    let mut source_routed = false;

    loop {
        let extension_length = match next_header {
            HOP_BY_HOP | ROUTING | DESTINATION_OPTIONS | MOBILITY | HOST_IDENTITY | SHIM6 => {
                if cursor + 2 > end {
                    bail!("Truncated extension header.");
                }

                // In units of eight bytes, not counting the first eight.
                (data[cursor + 1] as usize + 1) * 8
            },
            AUTHENTICATION => {
                if cursor + 2 > end {
                    bail!("Truncated extension header.");
                }

                // In units of four bytes, minus two.
                (data[cursor + 1] as usize + 2) * 4
            },
            FRAGMENT => 8,
            _ => return Ok(ExtensionHeaders { next_header, end: cursor, fragment: None, atomic_fragment, source_routed })
        };

        if cursor + extension_length > end {
            bail!("Truncated extension header.");
        }

        let header = cursor;
        cursor += extension_length;

        if matches!(next_header, HOP_BY_HOP | DESTINATION_OPTIONS) && has_option_that_receivers_reject(&data[header + 2..cursor]) {
            rejected_option = true;
        }

        // Segments left.
        if next_header == ROUTING && data[header + 3] > 0 {
            source_routed = true;
        }

        if next_header == FRAGMENT {
            let offset_and_flags = BigEndian::read_u16(&data[header + 2..header + 4]);
            let fragment = Fragment {
                identification: BigEndian::read_u32(&data[header + 4..header + 8]),
                offset: offset_and_flags >> 3,
                more_fragments: offset_and_flags & 0x0001 != 0
            };

            if fragment.offset > 0 || fragment.more_fragments {
                if rejected_option {
                    bail!("Fragment behind an option that receivers reject.");
                }

                return Ok(ExtensionHeaders {
                    next_header: data[header],
                    end: cursor,
                    fragment: Some(fragment),
                    atomic_fragment,
                    source_routed
                });
            }

            atomic_fragment = true;
        }

        next_header = data[header];
    }
}

// A receiver discards a packet with an option it does not know, unless the type of the option starts with 00 (RFC 8200, 4.2).
fn has_option_that_receivers_reject(mut options: &[u8]) -> bool {
    while let Some(&option_type) = options.first() {
        if option_type >> 6 != 0 {
            return true;
        }

        // Pad1 is the type alone.
        let length = match (option_type, options.get(1)) {
            (0, _) => 1,
            (_, Some(length)) => 2 + usize::from(*length),
            (_, None) => return true
        };

        if length > options.len() {
            return true;
        }

        options = &options[length..];
    }

    false
}

pub struct UpperLayer {
    pub protocol: u8,
    // In the reassembled data.
    pub payload_start: usize,
    pub source_routed: bool
}

pub fn upper_layer_of_reassembled(next_header: u8, data: &[u8]) -> Result<UpperLayer> {
    let headers = walk_extension_headers(data, next_header, 0, data.len())?;

    if headers.fragment.is_some() || headers.atomic_fragment {
        bail!("Fragment header in a reassembled packet.");
    }

    Ok(UpperLayer { protocol: headers.next_header, payload_start: headers.end, source_routed: headers.source_routed })
}

#[cfg(test)]
mod tests {
    use std::net::IpAddr;
    use crate::protocols::parsers::tcp::tcp_parser;
    use crate::protocols::parsers::udp_parser;
    use crate::protocols::tools::checksum;
    use super::*;

    fn addresses() -> (IpAddr, IpAddr) {
        ("2001:db8::1".parse().unwrap(), "2001:db8::2".parse().unwrap())
    }

    fn header(next_header: u8, payload: &[u8]) -> Vec<u8> {
        let mut p = vec![0x6A, 0xB0, 0, 0, (payload.len() >> 8) as u8, payload.len() as u8, next_header, 57];
        p.extend_from_slice(&"2001:db8::1".parse::<std::net::Ipv6Addr>().unwrap().octets());
        p.extend_from_slice(&"2001:db8::2".parse::<std::net::Ipv6Addr>().unwrap().octets());
        p.extend_from_slice(payload);
        p
    }

    #[test]
    fn parses_packet_without_extension_headers() {
        let p = parse_raw(&header(17, &[0, 53, 0, 53, 0, 8, 0, 0]), Utc::now()).unwrap();

        assert_eq!(p.source_address, "2001:db8::1".parse::<IpAddr>().unwrap());
        assert_eq!(p.destination_address, "2001:db8::2".parse::<IpAddr>().unwrap());
        assert_eq!(p.protocol, 17);
        assert_eq!(p.ttl, 57);
        assert_eq!(p.ip_tos, 0xAB);
        assert_eq!(p.header_length, 40);
        assert_eq!(p.total_length, 48);
        assert_eq!(p.payload.len(), 8);
        assert_eq!(p.df, None);
        assert_eq!(p.identification, None);
        assert_eq!(p.fragment_offset, 0);
    }

    #[test]
    fn ignores_ethernet_padding() {
        let mut packet = header(17, &[0, 53, 0, 53, 0, 8, 0, 0]);
        packet.extend_from_slice(&[0; 6]);

        let p = parse_raw(&packet, Utc::now()).unwrap();
        assert_eq!(p.payload, vec![0, 53, 0, 53, 0, 8, 0, 0]);
    }

    #[test]
    fn walks_extension_headers() {
        // Hop-by-hop (8 bytes), destination options (16 bytes), then TCP.
        let mut payload = vec![60, 0, 1, 4, 0, 0, 0, 0];
        payload.extend_from_slice(&[6, 1, 1, 12, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0]);
        payload.extend_from_slice(&[0xAA, 0xBB]);

        let p = parse_raw(&header(0, &payload), Utc::now()).unwrap();
        assert_eq!(p.protocol, 6);
        assert_eq!(p.header_length, 64);
        assert_eq!(p.payload, vec![0xAA, 0xBB]);
    }

    #[test]
    fn walks_authentication_header() {
        // Length 4 means (4 + 2) * 4 = 24 bytes.
        let mut payload = vec![17, 4];
        payload.extend_from_slice(&[0; 22]);
        payload.extend_from_slice(&[0xCC]);

        let p = parse_raw(&header(51, &payload), Utc::now()).unwrap();
        assert_eq!(p.protocol, 17);
        assert_eq!(p.header_length, 64);
        assert_eq!(p.payload, vec![0xCC]);
    }

    #[test]
    fn parses_first_fragment() {
        let p = parse_raw(&header(44, &[17, 0, 0x00, 0x01, 0, 0, 0, 1, 0, 53, 0, 53]), Utc::now()).unwrap();
        assert!(p.more_fragments);
        assert_eq!(p.fragment_offset, 0);
        assert_eq!(p.protocol, 17);
        assert_eq!(p.payload, vec![0, 53, 0, 53]);
    }

    #[test]
    fn parses_trailing_fragment() {
        // Offset 185, no more fragments. The data starts with what looks like a hop-by-hop header.
        let p = parse_raw(&header(44, &[0, 0, 0x05, 0xC8, 0, 0, 0, 1, 0xAB, 0xCD]), Utc::now()).unwrap();
        assert!(!p.more_fragments);
        assert_eq!(p.fragment_offset, 185);
        assert_eq!(p.payload, vec![0xAB, 0xCD]);
    }

    #[test]
    fn rejects_truncated_packets() {
        assert!(parse_raw(&[0x60; 39], Utc::now()).is_err());

        let mut short = header(17, &[0, 53, 0, 53, 0, 8, 0, 0]);
        short.truncate(44);
        assert!(parse_raw(&short, Utc::now()).is_err());

        assert!(parse_raw(&header(0, &[6, 9, 0, 0, 0, 0, 0, 0]), Utc::now()).is_err());
        assert!(parse_raw(&header(0, &[6]), Utc::now()).is_err());
    }

    #[test]
    fn rejects_other_versions() {
        let mut packet = header(17, &[0; 8]);
        packet[0] = 0x45;
        assert!(parse_raw(&packet, Utc::now()).is_err());
    }

    #[test]
    fn transport_parsers_take_ipv6_packets() {
        let (source, destination) = addresses();
        let mut udp = vec![0x14, 0xE9, 0x14, 0xE9, 0, 12, 0, 0, 1, 2, 3, 4];
        checksum::tests::fill(source, destination, 17, &mut udp, 6);

        let ip = parse_raw(&header(17, &udp), Utc::now()).unwrap();
        let datagram = udp_parser::parse(ip).unwrap();
        assert_eq!(datagram.source_port, 5353);
        assert_eq!(datagram.payload, vec![1, 2, 3, 4]);
        assert_eq!(datagram.size, 4 + 8 + 40 + 14);

        let mut tcp = vec![0xC0, 0x00, 0x01, 0xBB, 0, 0, 0, 1, 0, 0, 0, 0, 0x50, 0x02, 0xFF, 0xFF, 0, 0, 0, 0];
        checksum::tests::fill(source, destination, 6, &mut tcp, 16);

        let mut payload = vec![6, 0, 1, 4, 0, 0, 0, 0];
        payload.extend_from_slice(&tcp);
        let ip = parse_raw(&header(60, &payload), Utc::now()).unwrap();
        let segment = tcp_parser::parse(ip).unwrap();
        assert_eq!(segment.destination_port, 443);
        assert!(segment.flags.syn);
        assert_eq!(segment.ip_ttl, 57);
        assert_eq!(segment.ip_df, None);
        assert_eq!(segment.ip_id, None);
        assert_eq!(segment.size, 20 + 48 + 14);
        assert_eq!(segment.source_address, "2001:db8::1".parse::<IpAddr>().unwrap());
    }

    #[test]
    fn routing_header_with_segments_left_marks_the_packet() {
        let tcp = [0xC0, 0x00, 0x01, 0xBB, 0, 0, 0, 1, 0, 0, 0, 0, 0x50, 0x02, 0xFF, 0xFF, 0, 0, 0, 0];

        for (segments_left, source_routed) in [(1, true), (0, false)] {
            let mut payload = vec![6, 2, 4, segments_left, 0, 0, 0, 0];
            payload.extend_from_slice(&"2001:db8::99".parse::<std::net::Ipv6Addr>().unwrap().octets());
            payload.extend_from_slice(&tcp);

            let ip = parse_raw(&header(ROUTING, &payload), Utc::now()).unwrap();
            assert_eq!(ip.protocol, 6);
            assert_eq!(ip.source_routed, source_routed);

            // The checksum was computed for the address in the routing header.
            assert_eq!(tcp_parser::parse(ip).is_ok(), source_routed);
        }
    }

    #[test]
    fn reports_mapped_addresses_as_ipv4() {
        let mut packet = header(17, &[0; 8]);
        packet[8..24].copy_from_slice(&"::ffff:192.0.2.7".parse::<std::net::Ipv6Addr>().unwrap().octets());

        let p = parse_raw(&packet, Utc::now()).unwrap();
        assert_eq!(p.source_address, "192.0.2.7".parse::<IpAddr>().unwrap());
    }
}
