use anyhow::{bail, Result};
use crate::wired::encapsulated::Decapsulated;

const VERSION: u8 = 1;

const TYPE_RECEIVED_PACKET: u8 = 0;
const TYPE_PACKET_FOR_TRANSMIT: u8 = 1;

const ENCAPSULATION_ETHERNET: u16 = 1;

const TAG_PADDING: u8 = 0;
const TAG_END: u8 = 1;

pub fn parse(datagram: &[u8]) -> Result<Decapsulated<'_>> {
    if datagram.len() < 4 {
        bail!("Shorter than a TZSP header.");
    }

    if datagram[0] != VERSION {
        bail!("Unknown TZSP version <{}>.", datagram[0]);
    }

    if datagram[1] != TYPE_RECEIVED_PACKET && datagram[1] != TYPE_PACKET_FOR_TRANSMIT {
        return Ok(Decapsulated::Other);
    }

    // TZSP also carries 802.11.
    if u16::from_be_bytes([datagram[2], datagram[3]]) != ENCAPSULATION_ETHERNET {
        return Ok(Decapsulated::Other);
    }

    // Tagged fields follow the header. The frame starts after the end tag.
    let mut cursor = 4;
    loop {
        match datagram.get(cursor) {
            None => bail!("TZSP tags have no end."),
            Some(&TAG_END) => return Ok(Decapsulated::EthernetFrame(&datagram[cursor+1..])),
            Some(&TAG_PADDING) => cursor += 1,
            Some(_) => match datagram.get(cursor+1) {
                Some(&length) => cursor += 2 + length as usize,
                None => bail!("TZSP tag has no length.")
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::wired::encapsulated::test_frames::{frame, wrap};

    #[test]
    fn frame_follows_the_end_tag() {
        let frame = frame([0x08, 0x06]);

        // What the packet sniffer of RouterOS sends: no tags but the end tag.
        let datagram = wrap(&[1, 0, 0, 1, 1], &frame);

        assert_eq!(parse(&datagram).unwrap(), Decapsulated::EthernetFrame(&frame));
    }

    #[test]
    fn tags_and_padding_are_skipped() {
        let frame = frame([0x08, 0x00]);

        // Padding, signal strength (tag 10, one byte), padding, sensor MAC (tag 60, six bytes), end.
        let datagram = wrap(&[1, 0, 0, 1, 0, 10, 1, 0xC4, 0, 60, 6, 1, 2, 3, 4, 5, 6, 1], &frame);

        assert_eq!(parse(&datagram).unwrap(), Decapsulated::EthernetFrame(&frame));
    }

    #[test]
    fn packets_for_transmit_carry_frames_too() {
        let frame = frame([0x08, 0x00]);

        assert_eq!(parse(&wrap(&[1, 1, 0, 1, 1], &frame)).unwrap(), Decapsulated::EthernetFrame(&frame));
    }

    #[test]
    fn other_types_and_link_types_are_not_frames() {
        // Keepalive.
        assert_eq!(parse(&[1, 4, 0, 1, 1]).unwrap(), Decapsulated::Other);

        // 802.11.
        assert_eq!(parse(&wrap(&[1, 0, 0, 18, 1], &[0; 40])).unwrap(), Decapsulated::Other);
    }

    #[test]
    fn broken_datagrams_are_refused() {
        assert!(parse(&[]).is_err());
        assert!(parse(&[1, 0, 0]).is_err());
        assert!(parse(&[2, 0, 0, 1, 1]).is_err());

        // No end tag.
        assert!(parse(&[1, 0, 0, 1]).is_err());
        assert!(parse(&[1, 0, 0, 1, 0, 0]).is_err());

        // A tag without its length, and a tag that is longer than the datagram.
        assert!(parse(&[1, 0, 0, 1, 10]).is_err());
        assert!(parse(&[1, 0, 0, 1, 10, 200, 1, 2]).is_err());
    }

    #[test]
    fn end_tag_as_last_byte_is_an_empty_frame() {
        assert_eq!(parse(&[1, 0, 0, 1, 1]).unwrap(), Decapsulated::EthernetFrame(&[]));
    }
}
