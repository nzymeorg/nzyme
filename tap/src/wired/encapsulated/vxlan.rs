use anyhow::{bail, Result};
use crate::wired::encapsulated::Decapsulated;

const HEADER_LENGTH: usize = 8;

const FLAG_VNI: u8 = 0x08;

// Set by the Generic Protocol Extension, which names what follows the header in the fourth byte.
const FLAG_NEXT_PROTOCOL: u8 = 0x04;
const NEXT_PROTOCOL_ETHERNET: u8 = 3;

// Only have this meaning with the extension.
const FLAG_OAM: u8 = 0x01;
const MASK_VERSION: u8 = 0x30;

pub fn parse(datagram: &[u8]) -> Result<Decapsulated<'_>> {
    if datagram.len() < HEADER_LENGTH {
        bail!("Shorter than a VXLAN header.");
    }

    let flags = datagram[0];

    if flags & FLAG_VNI == 0 {
        bail!("VXLAN header has no network identifier.");
    }

    if flags & FLAG_NEXT_PROTOCOL != 0
            && (datagram[3] != NEXT_PROTOCOL_ETHERNET || flags & FLAG_OAM != 0 || flags & MASK_VERSION != 0) {
        return Ok(Decapsulated::Other);
    }

    Ok(Decapsulated::EthernetFrame(&datagram[HEADER_LENGTH..]))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::wired::encapsulated::test_frames::{frame, wrap};

    #[test]
    fn frame_follows_the_header() {
        let frame = frame([0x08, 0x00]);

        // Network identifier 4660.
        let datagram = wrap(&[0x08, 0, 0, 0, 0x00, 0x12, 0x34, 0], &frame);

        assert_eq!(parse(&datagram).unwrap(), Decapsulated::EthernetFrame(&frame));
    }

    #[test]
    fn reserved_bits_are_ignored() {
        let frame = frame([0x08, 0x06]);
        let datagram = wrap(&[0x8B, 0xFF, 0xFF, 0, 0, 0, 1, 0xFF], &frame);

        assert_eq!(parse(&datagram).unwrap(), Decapsulated::EthernetFrame(&frame));
    }

    #[test]
    fn generic_protocol_extension_carries_frames_and_other_protocols() {
        let frame = frame([0x08, 0x00]);

        assert_eq!(parse(&wrap(&[0x0C, 0, 0, 3, 0, 0, 1, 0], &frame)).unwrap(), Decapsulated::EthernetFrame(&frame));

        // IPv4 without Ethernet.
        assert_eq!(parse(&wrap(&[0x0C, 0, 0, 1, 0, 0, 1, 0], &[0x45; 40])).unwrap(), Decapsulated::Other);

        // Operations and management packets, and a version of the extension that is not known.
        assert_eq!(parse(&wrap(&[0x0D, 0, 0, 3, 0, 0, 1, 0], &frame)).unwrap(), Decapsulated::Other);
        assert_eq!(parse(&wrap(&[0x1C, 0, 0, 3, 0, 0, 1, 0], &frame)).unwrap(), Decapsulated::Other);
    }

    #[test]
    fn broken_datagrams_are_refused() {
        assert!(parse(&[]).is_err());
        assert!(parse(&[0x08, 0, 0, 0, 0, 0, 1]).is_err());

        // No network identifier flag.
        assert!(parse(&[0x00, 0, 0, 0, 0, 0, 1, 0, 1, 2, 3]).is_err());
    }

    #[test]
    fn header_alone_is_an_empty_frame() {
        assert_eq!(parse(&[0x08, 0, 0, 0, 0, 0, 1, 0]).unwrap(), Decapsulated::EthernetFrame(&[]));
    }
}
