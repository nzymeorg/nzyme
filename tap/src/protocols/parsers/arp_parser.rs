use std::net::IpAddr;
use std::sync::Arc;

use byteorder::{BigEndian, ByteOrder};
use log::trace;
use anyhow::{Result, bail};

use crate::wired::packets::{EthernetPacket, ArpPacket};
use crate::wired::types::{find_hardwaretype, find_ethertype, find_arp_opcode};
use crate::helpers::network::{to_mac_address_string, to_ipv4_address_string};

pub fn parse(packet: &Arc<EthernetPacket>) -> Result<ArpPacket> {
    trace!("Received ARP packet: {:?}", &packet.data);

    if packet.data.len() < 8 {
        bail!("ARP packet is too small. Wouldn't even fit known-length fields. Skipping.");
    }

    let hardware_type = find_hardwaretype(BigEndian::read_u16(&packet.data[0..2]));
    let protocol_type = find_ethertype(BigEndian::read_u16(&packet.data[2..4]));
    let hardware_length = packet.data[4];
    let protocol_length = packet.data[5];
    let operation = find_arp_opcode(BigEndian::read_u16(&packet.data[6..8]));

    if hardware_length != 6 || protocol_length != 4 {
        bail!("ARP packet is not using ethernet/ipv4 combination. Not supported. Skipping.");
    }

    if packet.data.len() < (8+(hardware_length*2)+(protocol_length*2)).into() {
        bail!("ARP packet is too small. Wouldn't fit addresses. Skipping.");
    }

    let mut start = 8;
    let mut end = start+hardware_length;
    let sender_hardware_address = to_mac_address_string(&packet.data[start as usize..end as usize]);
   
    start = end;
    end += protocol_length;
    let sender_protocol_address = to_ipv4_address_string(&packet.data[start as usize..end as usize]);

    start = end;
    end += hardware_length;
    let target_hardware_address = to_mac_address_string(&packet.data[start as usize..end as usize]);
    
    start = end;
    end += protocol_length;
    let target_protocol_address = to_ipv4_address_string(&packet.data[start as usize..end as usize]);

    let arp_sender_address = match sender_protocol_address.parse::<IpAddr>() {
        Ok(a) => a,
        Err(e) => bail!("Could not parse IP address [{}]: {}", sender_protocol_address, e),
    };

    let arp_target_address = match target_protocol_address.parse::<IpAddr>() {
        Ok(a) => a,
        Err(e) => bail!("Could not parse IP address [{}]: {}", target_protocol_address, e),
    };

    let p = ArpPacket {
        ethernet_source_mac: packet.source_mac.clone(),
        ethernet_destination_mac: packet.destination_mac.clone(),
        hardware_type,
        protocol_type,
        operation,
        arp_sender_mac: sender_hardware_address,
        arp_sender_address,
        arp_target_mac: target_hardware_address,
        arp_target_address,
        size: 40,
        timestamp: packet.timestamp
    };

    Ok(p)
}

#[cfg(test)]
mod tests {
    use chrono::Utc;
    use super::*;
    use crate::wired::types::EtherType;

    fn packet(data: &[u8]) -> Arc<EthernetPacket> {
        Arc::new(EthernetPacket {
            source_mac: "02:00:00:00:00:01".to_string(),
            destination_mac: "FF:FF:FF:FF:FF:FF".to_string(),
            data: data.to_vec(),
            packet_type: EtherType::Arp,
            size: data.len() as u32 + 14,
            timestamp: Utc::now()
        })
    }

    const REQUEST: [u8; 28] = [
        0, 1, 8, 0, 6, 4, 0, 1,
        2, 0, 0, 0, 0, 1, 10, 0, 0, 1,
        0, 0, 0, 0, 0, 0, 10, 0, 0, 2
    ];

    #[test]
    fn parses_a_request() {
        let arp = parse(&packet(&REQUEST)).unwrap();

        assert_eq!(arp.arp_sender_address.to_string(), "10.0.0.1");
        assert_eq!(arp.arp_target_address.to_string(), "10.0.0.2");
    }

    #[test]
    fn refuses_every_length_below_a_whole_packet() {
        for length in 0..REQUEST.len() {
            assert!(parse(&packet(&REQUEST[..length])).is_err(), "length {length}");
        }
    }

    #[test]
    fn messages_do_not_carry_the_packet() {
        let mut large = REQUEST.to_vec();
        large[4] = 8;
        large.resize(60_000, 0xAB);

        assert!(parse(&packet(&large)).unwrap_err().to_string().len() < 200);
    }
}
