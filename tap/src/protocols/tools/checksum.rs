use std::net::IpAddr;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use byteorder::{BigEndian, ByteOrder};
use log::warn;
use pnet::packet::ip::IpNextHeaderProtocol;
use pnet::util;
use crate::wired::packets::IpPacket;

const NO_SKIPPED_WORD: usize = usize::MAX;

static ACCEPT_OFFLOADED: AtomicBool = AtomicBool::new(true);
static OFFLOADING_REPORTED: AtomicBool = AtomicBool::new(false);

static INVALID_IPV4_HEADERS: AtomicU64 = AtomicU64::new(0);
static INVALID_TCP: AtomicU64 = AtomicU64::new(0);
static INVALID_UDP: AtomicU64 = AtomicU64::new(0);
static OFFLOADED: AtomicU64 = AtomicU64::new(0);

#[derive(Debug, PartialEq, Eq)]
enum Verdict {
    Valid,
    Offloaded,
    Invalid
}

pub struct ChecksumCounters {
    pub invalid_ipv4_headers: u64,
    pub invalid_tcp: u64,
    pub invalid_udp: u64,
    pub offloaded: u64
}

pub fn set_accept_offloaded(accept_offloaded: bool) {
    ACCEPT_OFFLOADED.store(accept_offloaded, Ordering::Relaxed);
}

pub fn counters() -> ChecksumCounters {
    ChecksumCounters {
        invalid_ipv4_headers: INVALID_IPV4_HEADERS.load(Ordering::Relaxed),
        invalid_tcp: INVALID_TCP.load(Ordering::Relaxed),
        invalid_udp: INVALID_UDP.load(Ordering::Relaxed),
        offloaded: OFFLOADED.load(Ordering::Relaxed)
    }
}

pub fn ipv4_header_is_valid(header: &[u8]) -> bool {
    let valid = util::checksum(header, NO_SKIPPED_WORD) == 0;

    if !valid {
        INVALID_IPV4_HEADERS.fetch_add(1, Ordering::Relaxed);
    }

    valid
}

pub fn transport_is_acceptable(packet: &IpPacket, transport: &[u8], checksum_offset: usize) -> bool {
    // The checksum covers the whole packet and the address of the last receiver.
    if packet.is_incomplete() || packet.source_routed {
        return true;
    }

    match verdict(packet, transport, checksum_offset) {
        Verdict::Valid => true,
        Verdict::Offloaded => {
            OFFLOADED.fetch_add(1, Ordering::Relaxed);

            let accept = ACCEPT_OFFLOADED.load(Ordering::Relaxed);
            if !accept && !OFFLOADING_REPORTED.swap(true, Ordering::Relaxed) {
                warn!("Dropping packets with a checksum that was left to a network adapter. Turn off offloading \
                    on all capture interfaces and on the senders of remote mirrors, or set \
                    `accept_offloaded_checksums` to true. See https://go.nzyme.org/taps-offloading");
            }

            accept
        },
        Verdict::Invalid => {
            let counter = if packet.protocol == 6 { &INVALID_TCP } else { &INVALID_UDP };
            counter.fetch_add(1, Ordering::Relaxed);

            false
        }
    }
}

fn verdict(packet: &IpPacket, transport: &[u8], checksum_offset: usize) -> Verdict {
    let protocol = IpNextHeaderProtocol(packet.protocol);

    // Over everything, checksum included, a valid sum comes out as 0. The other value is the sum of the addresses and the protocol.
    let (sum, addresses) = match (packet.source_address, packet.destination_address) {
        (IpAddr::V4(source), IpAddr::V4(destination)) => (
            util::ipv4_checksum(transport, NO_SKIPPED_WORD, &[], &source, &destination, protocol),
            !util::ipv4_checksum(&[], NO_SKIPPED_WORD, &[], &source, &destination, protocol)
        ),
        (IpAddr::V6(source), IpAddr::V6(destination)) => (
            util::ipv6_checksum(transport, NO_SKIPPED_WORD, &[], &source, &destination, protocol),
            !util::ipv6_checksum(&[], NO_SKIPPED_WORD, &[], &source, &destination, protocol)
        ),
        _ => return Verdict::Invalid
    };

    if sum == 0 {
        return Verdict::Valid;
    }

    /*
     * With checksum or segmentation offloading, Linux leaves the sum of the addresses, the protocol and the
     * length in the checksum field and the network adapter does the rest. A capture on the same machine sees
     * the packet before that, and a packet that was merged on arrival is never completed at all.
     */
    let left_to_adapter = fold(u32::from(addresses) + transport.len() as u32);

    if BigEndian::read_u16(&transport[checksum_offset..checksum_offset + 2]) == left_to_adapter {
        Verdict::Offloaded
    } else {
        Verdict::Invalid
    }
}

fn fold(mut sum: u32) -> u16 {
    while sum >> 16 != 0 {
        sum = (sum >> 16) + (sum & 0xFFFF);
    }

    sum as u16
}

#[cfg(test)]
pub mod tests {
    use std::net::{Ipv4Addr, Ipv6Addr};
    use chrono::Utc;
    use super::*;

    const TCP: u8 = 6;
    const UDP: u8 = 17;

    pub fn packet(source: IpAddr, destination: IpAddr, protocol: u8, transport: &[u8]) -> IpPacket {
        let header_length = if source.is_ipv4() { 20 } else { 40 };

        IpPacket {
            source_mac: None,
            destination_mac: None,
            header_length,
            total_length: header_length + transport.len(),
            source_address: source,
            destination_address: destination,
            ttl: 64,
            ip_tos: 0,
            df: None,
            more_fragments: false,
            fragment_offset: 0,
            identification: None,
            fragment_identification: None,
            source_routed: false,
            protocol,
            payload: transport.to_vec(),
            size: (header_length + transport.len()) as u32,
            timestamp: Utc::now()
        }
    }

    pub fn fill(source: IpAddr, destination: IpAddr, protocol: u8, transport: &mut [u8], checksum_offset: usize) {
        transport[checksum_offset..checksum_offset + 2].fill(0);

        let checksum = match (source, destination) {
            (IpAddr::V4(source), IpAddr::V4(destination)) =>
                util::ipv4_checksum(transport, NO_SKIPPED_WORD, &[], &source, &destination, IpNextHeaderProtocol(protocol)),
            (IpAddr::V6(source), IpAddr::V6(destination)) =>
                util::ipv6_checksum(transport, NO_SKIPPED_WORD, &[], &source, &destination, IpNextHeaderProtocol(protocol)),
            _ => panic!("Addresses of two versions.")
        };

        BigEndian::write_u16(&mut transport[checksum_offset..checksum_offset + 2], checksum);
    }

    pub fn leave_to_adapter(source: IpAddr, destination: IpAddr, protocol: u8, transport: &mut [u8], checksum_offset: usize) {
        let mut pseudo_header: Vec<u8> = Vec::new();
        match (source, destination) {
            (IpAddr::V4(source), IpAddr::V4(destination)) => {
                pseudo_header.extend_from_slice(&source.octets());
                pseudo_header.extend_from_slice(&destination.octets());
                pseudo_header.extend_from_slice(&[0, protocol]);
                pseudo_header.extend_from_slice(&(transport.len() as u16).to_be_bytes());
            },
            (IpAddr::V6(source), IpAddr::V6(destination)) => {
                pseudo_header.extend_from_slice(&source.octets());
                pseudo_header.extend_from_slice(&destination.octets());
                pseudo_header.extend_from_slice(&(transport.len() as u32).to_be_bytes());
                pseudo_header.extend_from_slice(&[0, 0, 0, protocol]);
            },
            _ => panic!("Addresses of two versions.")
        }

        let sum: u32 = pseudo_header.chunks(2).map(|word| u32::from(BigEndian::read_u16(word))).sum();
        BigEndian::write_u16(&mut transport[checksum_offset..checksum_offset + 2], fold(sum));
    }

    fn v4() -> (IpAddr, IpAddr) {
        (IpAddr::V4(Ipv4Addr::new(192, 0, 2, 10)), IpAddr::V4(Ipv4Addr::new(198, 51, 100, 7)))
    }

    fn v6() -> (IpAddr, IpAddr) {
        (IpAddr::V6("2001:db8::10".parse::<Ipv6Addr>().unwrap()), IpAddr::V6("2001:db8:ffff::7".parse::<Ipv6Addr>().unwrap()))
    }

    fn segment(payload: &[u8]) -> Vec<u8> {
        let mut segment = vec![0xC0, 0x00, 0x01, 0xBB, 0, 0, 0, 1, 0, 0, 0, 0, 0x50, 0x18, 0xFF, 0xFF, 0, 0, 0, 0];
        segment.extend_from_slice(payload);
        segment
    }

    #[test]
    fn checksum_of_the_sender_is_valid() {
        for (source, destination) in [v4(), v6()] {
            for payload in [&b"GET / HTTP/1.1\r\n"[..], &b"GET / HTTP/1.1\r\n\r"[..], &[][..]] {
                let mut tcp = segment(payload);
                fill(source, destination, TCP, &mut tcp, 16);
                assert_eq!(verdict(&packet(source, destination, TCP, &tcp), &tcp, 16), Verdict::Valid);
            }
        }
    }

    #[test]
    fn changed_payload_address_or_length_is_invalid() {
        for (source, destination) in [v4(), v6()] {
            let mut tcp = segment(b"GET / HTTP/1.1\r\n");
            fill(source, destination, TCP, &mut tcp, 16);

            let mut other_payload = tcp.clone();
            other_payload[25] ^= 0x01;
            assert_eq!(verdict(&packet(source, destination, TCP, &other_payload), &other_payload, 16), Verdict::Invalid);

            assert_eq!(verdict(&packet(destination, destination, TCP, &tcp), &tcp, 16), Verdict::Invalid);
            assert_eq!(verdict(&packet(source, destination, UDP, &tcp), &tcp, 16), Verdict::Invalid);

            let shorter = &tcp[..tcp.len() - 2];
            assert_eq!(verdict(&packet(source, destination, TCP, shorter), shorter, 16), Verdict::Invalid);
        }
    }

    #[test]
    fn checksum_left_to_the_adapter_is_told_apart() {
        for (source, destination) in [v4(), v6()] {
            for protocol in [TCP, UDP] {
                let mut tcp = segment(&[0xAB; 1400]);
                leave_to_adapter(source, destination, protocol, &mut tcp, 16);
                assert_eq!(verdict(&packet(source, destination, protocol, &tcp), &tcp, 16), Verdict::Offloaded);

                let shorter = &tcp[..tcp.len() - 2];
                assert_eq!(verdict(&packet(source, destination, protocol, shorter), shorter, 16), Verdict::Invalid);
            }
        }
    }

    #[test]
    fn addresses_of_two_versions_are_invalid() {
        let tcp = segment(&[]);
        assert_eq!(verdict(&packet(v4().0, v6().1, TCP, &tcp), &tcp, 16), Verdict::Invalid);
    }

    #[test]
    fn packets_that_cannot_be_verified_are_accepted() {
        let (source, destination) = v6();
        let tcp = segment(b"no checksum that fits");

        let mut source_routed = packet(source, destination, TCP, &tcp);
        source_routed.source_routed = true;
        assert!(transport_is_acceptable(&source_routed, &tcp, 16));

        let mut incomplete = packet(source, destination, TCP, &tcp);
        incomplete.more_fragments = true;
        assert!(transport_is_acceptable(&incomplete, &tcp, 16));

        assert!(!transport_is_acceptable(&packet(source, destination, TCP, &tcp), &tcp, 16));
    }

    #[test]
    fn ipv4_header_checksum() {
        let mut header = vec![0x45, 0, 0, 40, 0x12, 0x34, 0x40, 0, 64, 6, 0, 0, 192, 0, 2, 10, 198, 51, 100, 7];
        let checksum = util::checksum(&header, 5);
        BigEndian::write_u16(&mut header[10..12], checksum);
        assert!(ipv4_header_is_valid(&header));

        header[8] = 63;
        assert!(!ipv4_header_is_valid(&header));
    }
}
