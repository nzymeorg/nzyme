use std::collections::HashSet;
use std::sync::Mutex;
use anyhow::{Result, bail};
use byteorder::{BigEndian, ByteOrder};
use crate::protocols::parsers::l4_key::L4Key;
use crate::protocols::tools::checksum;
use crate::wired::packets::{Datagram, IpPacket};

#[allow(clippy::cast_possible_truncation)]
pub fn parse(ip: IpPacket) -> Result<Datagram> {

    if ip.payload.len() < 8 {
        bail!("Payload too short for UDP packet.");
    }

    let source_port = BigEndian::read_u16(&ip.payload[0..2]);
    let destination_port = BigEndian::read_u16(&ip.payload[2..4]);

    let session_key = L4Key::new(
        ip.source_address, source_port, ip.destination_address, destination_port
    );

    // No receiver read the payload of a packet that did not complete, and its length field counts what is missing.
    let payload = if ip.is_incomplete() {
        Vec::new()
    } else {
        let length = BigEndian::read_u16(&ip.payload[4..6]) as usize;

        if length < 8 || length > ip.payload.len() {
            bail!("Invalid UDP length.");
        }

        let has_checksum = BigEndian::read_u16(&ip.payload[6..8]) != 0;
        if has_checksum && !checksum::transport_is_acceptable(&ip, &ip.payload[..length], 6) {
            bail!("Invalid checksum.");
        }

        ip.payload[8..length].to_vec()
    };

    // The payload as captured + this header (8) + IP header + ethernet (14)
    let size = (ip.payload.len() + ip.header_length + 14) as u32;

    Ok(Datagram {
        source_mac: ip.source_mac,
        destination_mac: ip.destination_mac,
        source_address: ip.source_address,
        destination_address: ip.destination_address,
        session_key,
        source_port,
        destination_port,
        payload,
        size,
        timestamp: ip.timestamp,
        tags: Mutex::new(HashSet::new())
    })

}

#[cfg(test)]
mod tests {
    use std::net::IpAddr;
    use crate::protocols::tools::checksum::tests::{fill, leave_to_adapter, packet};
    use super::*;

    const UDP: u8 = 17;

    fn addresses() -> (IpAddr, IpAddr) {
        ("192.0.2.10".parse().unwrap(), "198.51.100.7".parse().unwrap())
    }

    fn datagram(payload: &[u8]) -> Vec<u8> {
        let length = 8 + payload.len();
        let mut datagram = vec![0x30, 0x39, 0x00, 0x35, (length >> 8) as u8, length as u8, 0, 0];
        datagram.extend_from_slice(payload);
        datagram
    }

    #[test]
    fn datagram_with_the_checksum_of_the_sender_parses() {
        let (source, destination) = addresses();
        let mut udp = datagram(b"hello");
        fill(source, destination, UDP, &mut udp, 6);

        let parsed = parse(packet(source, destination, UDP, &udp)).unwrap();
        assert_eq!(parsed.source_port, 12345);
        assert_eq!(parsed.destination_port, 53);
        assert_eq!(parsed.payload, b"hello");
        assert_eq!(parsed.size, 5 + 8 + 20 + 14);
    }

    #[test]
    fn datagram_with_a_wrong_checksum_is_refused() {
        let (source, destination) = addresses();
        let mut udp = datagram(b"hello");
        fill(source, destination, UDP, &mut udp, 6);
        udp[9] ^= 0x20;

        assert!(parse(packet(source, destination, UDP, &udp)).is_err());
    }

    #[test]
    fn datagram_without_a_checksum_parses() {
        let (source, destination) = addresses();
        assert_eq!(parse(packet(source, destination, UDP, &datagram(b"hello"))).unwrap().payload, b"hello");
    }

    #[test]
    fn datagram_with_a_checksum_left_to_the_adapter_parses() {
        let (source, destination) = addresses();
        let mut udp = datagram(b"hello");
        leave_to_adapter(source, destination, UDP, &mut udp, 6);

        assert_eq!(parse(packet(source, destination, UDP, &udp)).unwrap().payload, b"hello");
    }

    #[test]
    fn length_decides_where_the_datagram_ends() {
        let (source, destination) = addresses();
        let mut udp = datagram(b"hello");
        fill(source, destination, UDP, &mut udp, 6);

        let mut with_trailer = udp.clone();
        with_trailer.extend_from_slice(b"trailer");
        assert_eq!(parse(packet(source, destination, UDP, &with_trailer)).unwrap().payload, b"hello");

        let mut too_long = datagram(b"hello");
        too_long[5] += 1;
        assert!(parse(packet(source, destination, UDP, &too_long)).is_err());

        let mut too_short = datagram(b"hello");
        too_short[5] = 7;
        assert!(parse(packet(source, destination, UDP, &too_short)).is_err());
    }

    #[test]
    fn start_of_a_datagram_that_did_not_complete_parses_without_payload() {
        let (source, destination) = addresses();
        let mut udp = datagram(&[0xAB; 3000]);
        fill(source, destination, UDP, &mut udp, 6);

        let mut incomplete = packet(source, destination, UDP, &udp[..1480]);
        incomplete.more_fragments = true;

        let parsed = parse(incomplete).unwrap();
        assert_eq!(parsed.destination_port, 53);
        assert!(parsed.payload.is_empty());
        assert_eq!(parsed.size, 1480 + 20 + 14);
    }
}
