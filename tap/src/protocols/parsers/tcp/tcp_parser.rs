use anyhow::{Result, bail};
use byteorder::{BigEndian, ByteOrder};
use chrono::Utc;
use crate::wired::packets::{IpPacket, TcpFlags, TcpSegment};
use crate::protocols::parsers::l4_key::L4Key;
use crate::protocols::tools::checksum;

#[allow(clippy::cast_possible_truncation)]
pub fn parse(packet: IpPacket) -> Result<TcpSegment> {
    if packet.payload.len() < 20 {
        bail!("Payload too short for TCP packet.");
    }

    let source_port = BigEndian::read_u16(&packet.payload[0..2]);
    let destination_port = BigEndian::read_u16(&packet.payload[2..4]);

    let session_key = L4Key::new(
        packet.source_address, source_port, packet.destination_address, destination_port
    );

    let sequence_number = BigEndian::read_u32(&packet.payload[4..8]);
    let ack_number = BigEndian::read_u32(&packet.payload[8..12]);

    let header_length: usize = ((packet.payload[12] >> 4)*4) as usize;

    // Data_offset must be at least 5 words (20 bytes), and no more than what we actually have.
    if header_length < 20 || header_length > packet.payload.len() {
        bail!("Invalid TCP header length: <{}> (payload is <{}> bytes)",
            header_length,packet.payload.len());
    }
    
    let flags_byte = packet.payload[13];
    let ack = flags_byte & 0x10 != 0;
    let reset = flags_byte & 0x04 != 0;
    let syn = flags_byte & 0x02 != 0;
    let fin = flags_byte & 0x01 != 0;
    let psh = flags_byte & 0x08 != 0;
    let urg = flags_byte & 0x20 != 0;
    let ece = flags_byte & 0x40 != 0;
    let cwr = flags_byte & 0x80 != 0;

    let flags = TcpFlags { ack, reset, syn, fin, psh, urg, ece, cwr };

    let window_size = BigEndian::read_u16(&packet.payload[14..16]);

    let mut cursor = 20;
    let mut options = Vec::new();
    let mut options_truncated = false;
    let mut maximum_segment_size: Option<u16> = None;
    let mut window_scale_multiplier: Option<u8> = None;
    let mut timestamp_value: Option<u32> = None;
    let mut timestamp_echo: Option<u32> = None;

    while cursor < header_length {
        let kind = packet.payload[cursor];
        options.push(kind);

        match kind {
            0 => {
                // End of Option List.
                break;
            }
            1 => {
                // No-Operation.
                cursor += 1;
            }
            _ => {
                // Need at least 2 bytes for kind + length.
                if cursor + 1 >= header_length {
                    options_truncated = true;
                    break;
                }
                
                let length = packet.payload[cursor + 1] as usize;
                
                // Length must be >= 2 and not run past the header.
                if length < 2 || cursor + length > header_length {
                    options_truncated = true;
                    break;
                }

                match kind {
                    2 if length == 4 => {
                        // Maximum Segment Size: 2 bytes after kind+len.
                        let start = cursor + 2;
                        maximum_segment_size = Some(
                            BigEndian::read_u16(&packet.payload[start..start + 2])
                        );
                    }
                    3 if length == 3 => {
                        // Window Scale: 1 byte after kind+len.
                        let shift = packet.payload[cursor + 2];
                        window_scale_multiplier = Some(shift);
                    }
                    8 if length == 10 => {
                        // Timestamps: TSval and TSecr, 4 bytes each after kind+len.
                        let start = cursor + 2;
                        timestamp_value = Some(BigEndian::read_u32(&packet.payload[start..start + 4]));
                        timestamp_echo = Some(BigEndian::read_u32(&packet.payload[start + 4..start + 8]));
                    }
                    _ => {
                        // Other options - NOOP.
                    }
                }

                // Advance past this entire option
                cursor += length;
            }
        }
    }
    
    if packet.payload.len() < header_length {
        bail!("Payload shorter than header length.");
    }

    if packet.total_length < packet.header_length + header_length {
        bail!("Total length less than combined header lengths.");
    }

    if !checksum::transport_is_acceptable(&packet, &packet.payload, 16) {
        bail!("Invalid checksum.");
    }

    // This payload + this header + IP header + ethernet (14)
    let size = (packet.payload.len() + packet.header_length + 14) as u32;

    // No receiver read the payload of a packet that did not complete.
    let incomplete = packet.is_incomplete();
    let payload = if incomplete { Vec::new() } else { packet.payload[header_length..].to_vec() };

    Ok(TcpSegment {
        ip_ttl: packet.ttl,
        ip_tos: packet.ip_tos,
        ip_df: packet.df,
        ip_id: packet.identification,
        source_mac: packet.source_mac,
        destination_mac: packet.destination_mac,
        source_address: packet.source_address,
        destination_address: packet.destination_address,
        source_port,
        destination_port,
        session_key,
        sequence_number,
        ack_number,
        flags,
        payload,
        window_size,
        maximum_segment_size,
        window_scale_multiplier,
        options,
        options_truncated,
        timestamp_value,
        timestamp_echo,
        incomplete,
        size,
        timestamp: Utc::now()
    })
}
#[cfg(test)]
mod tests {
    use std::net::IpAddr;
    use crate::protocols::tools::checksum::tests::{fill, leave_to_adapter, packet};
    use super::*;

    const TCP: u8 = 6;

    fn addresses() -> (IpAddr, IpAddr) {
        ("192.0.2.10".parse().unwrap(), "198.51.100.7".parse().unwrap())
    }

    fn segment(payload: &[u8]) -> Vec<u8> {
        let mut segment = vec![0xC0, 0x00, 0x01, 0xBB, 0, 0, 0, 1, 0, 0, 0, 0, 0x50, 0x18, 0xFF, 0xFF, 0, 0, 0, 0];
        segment.extend_from_slice(payload);
        segment
    }

    #[test]
    fn segment_with_the_checksum_of_the_sender_parses() {
        let (source, destination) = addresses();
        let mut tcp = segment(b"GET / HTTP/1.1");
        fill(source, destination, TCP, &mut tcp, 16);

        let parsed = parse(packet(source, destination, TCP, &tcp)).unwrap();
        assert_eq!(parsed.destination_port, 443);
        assert_eq!(parsed.payload, b"GET / HTTP/1.1");
        assert!(!parsed.incomplete);
        assert_eq!(parsed.size, 14 + 20 + 20 + 14);
    }

    #[test]
    fn segment_with_a_wrong_checksum_is_refused() {
        let (source, destination) = addresses();
        let mut tcp = segment(b"GET / HTTP/1.1");
        fill(source, destination, TCP, &mut tcp, 16);
        tcp[24] ^= 0x20;

        assert!(parse(packet(source, destination, TCP, &tcp)).is_err());
        assert!(parse(packet(source, destination, TCP, &segment(b"no checksum at all"))).is_err());
    }

    #[test]
    fn segment_with_a_checksum_left_to_the_adapter_parses() {
        let (source, destination) = addresses();
        let mut tcp = segment(b"GET / HTTP/1.1");
        leave_to_adapter(source, destination, TCP, &mut tcp, 16);

        assert_eq!(parse(packet(source, destination, TCP, &tcp)).unwrap().payload, b"GET / HTTP/1.1");
    }

    #[test]
    fn start_of_a_segment_that_did_not_complete_parses_without_payload() {
        let (source, destination) = addresses();
        let mut tcp = segment(&[0xAB; 3000]);
        fill(source, destination, TCP, &mut tcp, 16);

        let mut incomplete = packet(source, destination, TCP, &tcp[..1480]);
        incomplete.more_fragments = true;

        let parsed = parse(incomplete).unwrap();
        assert_eq!(parsed.destination_port, 443);
        assert!(parsed.incomplete);
        assert!(parsed.payload.is_empty());
        assert_eq!(parsed.size, 1480 + 20 + 14);
    }
}
