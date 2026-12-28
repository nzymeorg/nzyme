pub mod capture;
pub mod tzsp;
pub mod vxlan;

use std::fmt::{Display, Formatter};
use std::net::{IpAddr, SocketAddr};
use std::str::FromStr;
use anyhow::{bail, Result};
use cidr::IpCidr;
use crate::wired::types::{find_ethertype, EtherType};

const ETHERTYPE_VLAN: u16 = 0x8100;

/*
 * No adapter sends frames this large, but a datagram has room for 64 KB. The pipelines behind the capture are
 * bounded by the number of frames they hold, not by their size.
 */
pub const MAX_FRAME_LENGTH: usize = 16_384;

const MAX_NAME_LENGTH: usize = 32;

#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Encapsulation {
    Tzsp,
    Vxlan
}

impl Display for Encapsulation {
    fn fmt(&self, f: &mut Formatter<'_>) -> std::fmt::Result {
        match self {
            Encapsulation::Tzsp => write!(f, "TZSP"),
            Encapsulation::Vxlan => write!(f, "VXLAN")
        }
    }
}

impl Encapsulation {
    pub fn decapsulate(self, datagram: &[u8]) -> Result<Decapsulated<'_>> {
        match self {
            Encapsulation::Tzsp => tzsp::parse(datagram),
            Encapsulation::Vxlan => vxlan::parse(datagram)
        }
    }
}

#[derive(Debug, PartialEq)]
pub enum Decapsulated<'a> {
    EthernetFrame(&'a [u8]),

    // A valid packet that carries no Ethernet frame, like a keepalive or a frame of another link type.
    Other
}

pub fn parse_senders(senders: &[String]) -> Result<Vec<IpCidr>> {
    let mut parsed = Vec::with_capacity(senders.len());

    for sender in senders {
        let cidr = match IpCidr::from_str(sender.trim()) {
            Ok(cidr) => cidr,
            Err(e) => bail!("[{}] is not an address or a network in CIDR notation: {}", sender, e)
        };

        // The capture compares senders as IPv4 addresses, so a mapped one would never match.
        if let IpAddr::V6(address) = cidr.first_address() {
            if address.to_ipv4_mapped().is_some() {
                bail!("[{}] is an IPv4 address in IPv6 notation. Write it as an IPv4 address.", sender);
            }
        }

        parsed.push(cidr);
    }

    Ok(parsed)
}

/*
 * The name of a remote mirror is not an interface name that the kernel has already limited. The node builds
 * metric names and links from it.
 */
pub fn is_valid_name(name: &str) -> bool {
    !name.is_empty()
        && name.len() <= MAX_NAME_LENGTH
        && name.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
}

// A socket on the unspecified IPv6 address also receives IPv4.
pub fn listeners_overlap(a: SocketAddr, b: SocketAddr) -> bool {
    if a.port() != b.port() {
        return false;
    }

    let covers = |wildcard: IpAddr, other: IpAddr| match wildcard {
        IpAddr::V6(address) => address.is_unspecified(),
        IpAddr::V4(address) => address.is_unspecified() && other.is_ipv4()
    };

    a.ip() == b.ip() || covers(a.ip(), b.ip()) || covers(b.ip(), a.ip())
}

// The frames that the capture filter of an Ethernet interface lets through, up to the largest frame accepted.
pub fn is_captured_frame(frame: &[u8]) -> bool {
    if frame.len() < 15 || frame.len() > MAX_FRAME_LENGTH {
        return false;
    }

    let ethertype = match u16::from_be_bytes([frame[12], frame[13]]) {
        ETHERTYPE_VLAN if frame.len() >= 18 => u16::from_be_bytes([frame[16], frame[17]]),
        ethertype => ethertype
    };

    find_ethertype(ethertype) != EtherType::NotImplemented
}

#[cfg(test)]
pub mod test_frames {
    pub fn frame(ethertype: [u8; 2]) -> Vec<u8> {
        let mut frame = vec![0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x02, 0x00, 0x00, 0x00, 0x00, 0x01];
        frame.extend_from_slice(&ethertype);
        frame.extend_from_slice(&[0xAB; 28]);
        frame
    }

    pub fn wrap(header: &[u8], frame: &[u8]) -> Vec<u8> {
        let mut datagram = header.to_vec();
        datagram.extend_from_slice(frame);
        datagram
    }
}

#[cfg(test)]
mod tests {
    use std::net::IpAddr;
    use super::*;
    use super::test_frames::frame;

    #[test]
    fn captured_frames_are_arp_and_ip() {
        assert!(is_captured_frame(&frame([0x08, 0x00])));
        assert!(is_captured_frame(&frame([0x08, 0x06])));
        assert!(is_captured_frame(&frame([0x86, 0xDD])));

        // LLDP.
        assert!(!is_captured_frame(&frame([0x88, 0xCC])));

        assert!(!is_captured_frame(&[0; 14]));
        assert!(!is_captured_frame(&[]));
    }

    #[test]
    fn captured_frames_may_have_a_vlan_tag() {
        let mut tagged = frame([0x81, 0x00]);
        tagged[14..18].copy_from_slice(&[0x00, 0x0A, 0x08, 0x00]);
        assert!(is_captured_frame(&tagged));

        tagged[16..18].copy_from_slice(&[0x88, 0xCC]);
        assert!(!is_captured_frame(&tagged));
    }

    #[test]
    fn captured_frames_have_a_largest_size() {
        let mut large = frame([0x08, 0x00]);
        large.resize(MAX_FRAME_LENGTH, 0);
        assert!(is_captured_frame(&large));

        large.push(0);
        assert!(!is_captured_frame(&large));
    }

    #[test]
    fn names_are_short_and_plain() {
        assert!(is_valid_name("tzsp"));
        assert!(is_valid_name("vpc-mirror_2"));
        assert!(is_valid_name(&"a".repeat(32)));

        assert!(!is_valid_name(""));
        assert!(!is_valid_name(&"a".repeat(33)));
        assert!(!is_valid_name("office mirror"));
        assert!(!is_valid_name("a/b"));
        assert!(!is_valid_name("a.b"));
        assert!(!is_valid_name("mirror#1"));
        assert!(!is_valid_name("büro"));
    }

    #[test]
    fn listeners_on_the_same_port_overlap_through_wildcards() {
        let overlap = |a: &str, b: &str| {
            let (a, b) = (a.parse().unwrap(), b.parse().unwrap());
            assert_eq!(listeners_overlap(a, b), listeners_overlap(b, a));
            listeners_overlap(a, b)
        };

        assert!(overlap("0.0.0.0:4789", "0.0.0.0:4789"));
        assert!(overlap("0.0.0.0:4789", "192.168.0.5:4789"));
        assert!(overlap("[::]:4789", "0.0.0.0:4789"));
        assert!(overlap("[::]:4789", "192.168.0.5:4789"));
        assert!(overlap("[::]:4789", "[2001:db8::1]:4789"));

        assert!(!overlap("0.0.0.0:4789", "0.0.0.0:37008"));
        assert!(!overlap("192.168.0.5:4789", "192.168.0.6:4789"));
        assert!(!overlap("0.0.0.0:4789", "[2001:db8::1]:4789"));
    }

    #[test]
    fn senders_are_addresses_and_networks() {
        let senders = parse_senders(&[
            "192.168.0.1".to_string(), "10.20.0.0/16".to_string(), "2001:db8::1".to_string(), "fd00:1::/64".to_string()
        ]).unwrap();

        let allowed = |address: &str| {
            let address: IpAddr = address.parse().unwrap();
            senders.iter().any(|sender| sender.contains(&address))
        };

        assert!(allowed("192.168.0.1"));
        assert!(!allowed("192.168.0.2"));
        assert!(allowed("10.20.255.9"));
        assert!(!allowed("10.21.0.1"));
        assert!(allowed("2001:db8::1"));
        assert!(!allowed("2001:db8::2"));
        assert!(allowed("fd00:1::abcd"));
        assert!(!allowed("fd00:2::1"));
    }

    #[test]
    fn broken_senders_are_refused() {
        assert!(parse_senders(&["router".to_string()]).is_err());
        assert!(parse_senders(&["192.168.0.1/33".to_string()]).is_err());
        assert!(parse_senders(&["".to_string()]).is_err());

        // An address inside of the network in place of the network address.
        assert!(parse_senders(&["192.168.0.1/24".to_string()]).is_err());

        assert!(parse_senders(&["::ffff:192.168.0.1".to_string()]).is_err());
        assert!(parse_senders(&["::ffff:10.0.0.0/104".to_string()]).is_err());
        assert!(parse_senders(&["fe80::1%eth0".to_string()]).is_err());
    }
}
