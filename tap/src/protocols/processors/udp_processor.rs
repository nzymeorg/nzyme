use std::net::IpAddr;
use std::sync::{Arc, Mutex};
use log::{error, info};
use crate::context::context_engine::ContextEngine;
use crate::context::context_source::ContextSource;
use crate::to_pipeline;
use crate::protocols::detection::l7_tagger::L7Tag;
use crate::protocols::detection::l7_tagger::L7Tag::{Unencrypted, DHCP4, DHCP6, DNS, NTP, SNMP};
use crate::protocols::parsers::{dhcpv4_parser, dhcpv6_parser, dns_parser, mdns_service_parser, nbtns_parser, ntp_parser, snmp_parser};
use crate::state::tables::name_resolution_table::NameResolutionTable;
use crate::state::tables::mdns_services_table::MdnsServicesTable;
use crate::state::tables::snmp_table::{readable_data, sent_by_manager, SnmpTable, SNMP_NOTIFICATION_PORT, SNMP_PORT};
use crate::state::tables::udp_table::UdpTable;
use crate::helpers::timer::{record_timer, Timer};
use crate::messagebus::bus::Bus;
use crate::messagebus::channel_names::WiredChannelName;
use crate::metrics::Metrics;
use crate::wired::packets::{Datagram, NameResolutionPacket, NtpPacketType};
use crate::wired::traffic_direction::TrafficDirection;
use crate::wired::types::{DNSType, Dhcpv4OpCode, NameResolutionProtocol};

const DNS_PORT: u16 = 53;
const MDNS_PORT: u16 = 5353;
const LLMNR_PORT: u16 = 5355;
const DHCP4_SERVER_PORT: u16 = 67;
const DHCP6_CLIENT_PORT: u16 = 546;
const DHCP6_SERVER_PORT: u16 = 547;
const NTP_PORT: u16 = 123;

pub struct UDPProcessor {
    bus: Arc<Bus>,
    metrics: Arc<Mutex<Metrics>>,
    udp_table: Arc<Mutex<UdpTable>>,
    nameres_table: Arc<Mutex<NameResolutionTable>>,
    mdns_services_table: Arc<Mutex<MdnsServicesTable>>,
    snmp_table: Arc<Mutex<SnmpTable>>,
    context: Arc<ContextEngine>
}

impl UDPProcessor {

    pub fn new(bus: Arc<Bus>, 
               metrics: Arc<Mutex<Metrics>>, 
               udp_table: Arc<Mutex<UdpTable>>, 
               nameres_table: Arc<Mutex<NameResolutionTable>>,
               mdns_services_table: Arc<Mutex<MdnsServicesTable>>,
               snmp_table: Arc<Mutex<SnmpTable>>,
               context: Arc<ContextEngine>) -> Self {
        Self { bus, metrics, udp_table, nameres_table, mdns_services_table, snmp_table, context }
    }

    pub fn process(&mut self, datagram: Arc<Datagram>) {
        let mut timer = Timer::new();
        let (tags, direction) = self.tag_and_route(&datagram);
        timer.stop();
        record_timer(
            timer.elapsed_microseconds(),
            "processors.udp.timer.tag_and_route",
            &self.metrics
        );

        match datagram.tags.lock() {
            Ok(mut t) => t.extend(tags),
            Err(e) => error!("Could not extend tags of datagram: {}", e)
        }

        // Register in UDP table.
        match self.udp_table.lock() {
            Ok(mut table) => table.register_datagram(datagram.clone(), direction),
            Err(e) => {
                error!("Could not acquire UDP table mutex: {}", e);
            }
        }

        if let Some(source_mac) = &datagram.source_mac {
            self.context.register_mac_address_ip(
                source_mac.clone(),
                datagram.source_address,
                ContextSource::Udp
            );
        }
    }

    /*
     * Next to the tags, returns which way the datagram travels where its protocol tells. The parsers
     * accept any port, so a direction is only derived on the well-known port of the protocol, and
     * never for a datagram to a group or broadcast address, which cannot be a client.
     */
    fn tag_and_route(&mut self, datagram: &Arc<Datagram>) -> (Vec<L7Tag>, Option<TrafficDirection>) {
        let mut tags = vec![];
        let mut direction: Option<TrafficDirection> = None;

        if let Some(dns) = dns_parser::parse(datagram) {
            tags.push(DNS);
            tags.push(Unencrypted);

            direction = direction.or(direction_on_port(
                datagram, &[DNS_PORT, MDNS_PORT, LLMNR_PORT], matches!(dns.dns_type, DNSType::QueryResponse)
            ));

            // LLMNR and mDNS share the DNS wire format.
            if let Some(protocol) = Self::name_resolution_protocol(datagram) {
                self.register_name_resolution(&NameResolutionPacket::from_dns(&dns, protocol));
            }
            
            // To DNS pipeline.
            let size = dns.size;
            to_pipeline!(
                WiredChannelName::DnsPipeline,
                self.bus.dns_pipeline.sender,
                Arc::new(dns),
                size
            );
        }

        // Read on its own: the DNS parser gives up on packets with record types it does not know.
        if datagram.source_port == MDNS_PORT {
            if let (Some(mac), Some(services)) = (&datagram.source_mac, mdns_service_parser::parse(datagram)) {
                match self.mdns_services_table.lock() {
                    Ok(table) => table.register(mac, datagram.source_address, services, datagram.timestamp),
                    Err(e) => error!("Could not acquire mDNS services table mutex: {}", e)
                }
            }
        }

        if let Some(dhcp) = dhcpv4_parser::parse(datagram) {
            tags.push(DHCP4);
            tags.push(Unencrypted);

            direction = direction.or(direction_on_port(
                datagram, &[DHCP4_SERVER_PORT], matches!(dhcp.op_code, Dhcpv4OpCode::Reply)
            ));

            // To DHCPv4 pipeline.
            let size = dhcp.estimate_struct_size();
            to_pipeline!(
                WiredChannelName::Dhcpv4Pipeline,
                self.bus.dhcpv4_pipeline.sender,
                Arc::new(dhcp),
                size
            );
        }

        if let Some(dhcp) = dhcpv6_parser::parse(datagram) {
            tags.push(DHCP6);
            tags.push(Unencrypted);

            // Between relay agents and servers both ports are the server port. Left to the sender.
            direction = direction.or(match (datagram.source_port, datagram.destination_port) {
                (DHCP6_CLIENT_PORT, DHCP6_SERVER_PORT) => direction_on_port(datagram, &[DHCP6_SERVER_PORT], false),
                (DHCP6_SERVER_PORT, DHCP6_CLIENT_PORT) => direction_on_port(datagram, &[DHCP6_SERVER_PORT], true),
                _ => None
            });

            let size = dhcp.size;
            to_pipeline!(
                WiredChannelName::Dhcpv6Pipeline,
                self.bus.dhcpv6_pipeline.sender,
                Arc::new(dhcp),
                size
            );
        }

        if let Some(nbtns) = nbtns_parser::parse(datagram) {
            self.register_name_resolution(&nbtns);
        }

        if let Some(ntp) = ntp_parser::parse(datagram) {
            tags.push(NTP);
            tags.push(Unencrypted);

            direction = direction.or(direction_on_port(
                datagram, &[NTP_PORT], ntp.ntp_type == NtpPacketType::Server
            ));

            let size = ntp.estimate_struct_size();
            to_pipeline!(
                WiredChannelName::NtpPipeline,
                self.bus.ntp_pipeline.sender,
                Arc::new(ntp),
                size
            );
        }

        if let Some(snmp) = snmp_parser::parse(&datagram.payload) {
            tags.push(SNMP);
            if readable_data(&snmp) {
                tags.push(Unencrypted);
            }

            // Agents are servers on their port, managers on the port that notifications go to.
            let from_manager = sent_by_manager(datagram, &snmp);
            direction = direction
                .or(direction_on_port(datagram, &[SNMP_PORT], !from_manager))
                .or(direction_on_port(datagram, &[SNMP_NOTIFICATION_PORT], from_manager));

            match self.snmp_table.lock() {
                Ok(table) => table.register(datagram, snmp),
                Err(e) => error!("Could not acquire SNMP table mutex: {}", e)
            }
        }

        (tags, direction)
    }

    fn name_resolution_protocol(datagram: &Arc<Datagram>) -> Option<NameResolutionProtocol> {
        if datagram.source_port == MDNS_PORT || datagram.destination_port == MDNS_PORT {
            Some(NameResolutionProtocol::Mdns)
        } else if datagram.source_port == LLMNR_PORT || datagram.destination_port == LLMNR_PORT {
            Some(NameResolutionProtocol::Llmnr)
        } else {
            None
        }
    }

    fn register_name_resolution(&self, packet: &NameResolutionPacket) {
        match self.nameres_table.lock() {
            Ok(table) => table.register(packet),
            Err(e) => error!("Could not acquire name resolution table mutex: {}", e)
        }
    }

}

fn direction_on_port(datagram: &Datagram, server_ports: &[u16], from_server: bool) -> Option<TrafficDirection> {
    if is_group_or_broadcast(datagram) {
        return None;
    }

    if from_server && server_ports.contains(&datagram.source_port) {
        Some(TrafficDirection::ServerToClient)
    } else if !from_server && server_ports.contains(&datagram.destination_port) {
        Some(TrafficDirection::ClientToServer)
    } else {
        None
    }
}

// The group bit of the destination MAC also tells a subnet broadcast, which the address alone does not.
fn is_group_or_broadcast(datagram: &Datagram) -> bool {
    let to_group_mac = datagram.destination_mac.as_deref()
        .and_then(|mac| mac.get(0..2))
        .and_then(|octet| u8::from_str_radix(octet, 16).ok())
        .is_some_and(|octet| octet & 1 == 1);

    to_group_mac || match datagram.destination_address {
        IpAddr::V4(a) => a.is_multicast() || a.is_broadcast(),
        IpAddr::V6(a) => a.is_multicast()
    }
}

#[cfg(test)]
mod tests {
    use std::collections::HashSet;
    use chrono::Utc;
    use crate::protocols::parsers::l4_key::L4Key;
    use super::*;

    fn datagram(from: (&str, u16), to: (&str, u16)) -> Datagram {
        let (source_address, destination_address): (IpAddr, IpAddr) = (from.0.parse().unwrap(), to.0.parse().unwrap());

        Datagram {
            session_key: L4Key::new(source_address, from.1, destination_address, to.1),
            source_mac: None,
            destination_mac: None,
            source_address,
            destination_address,
            source_port: from.1,
            destination_port: to.1,
            payload: vec![],
            size: 0,
            timestamp: Utc::now(),
            tags: Mutex::new(HashSet::new())
        }
    }

    #[test]
    fn reply_from_server_port_travels_to_client() {
        let reply = datagram(("192.168.1.1", 53), ("192.168.1.10", 40000));
        assert_eq!(direction_on_port(&reply, &[DNS_PORT], true), Some(TrafficDirection::ServerToClient));

        let offer = datagram(("192.168.1.1", 67), ("192.168.1.10", 68));
        assert_eq!(direction_on_port(&offer, &[DHCP4_SERVER_PORT], true), Some(TrafficDirection::ServerToClient));
    }

    #[test]
    fn request_to_server_port_travels_to_server() {
        let query = datagram(("192.168.1.10", 40000), ("192.168.1.1", 53));
        assert_eq!(direction_on_port(&query, &[DNS_PORT], false), Some(TrafficDirection::ClientToServer));
    }

    #[test]
    fn no_direction_off_the_server_port() {
        // What a parser took for a reply, on ports that are not the protocol's.
        let other = datagram(("203.0.113.5", 443), ("192.168.1.10", 40000));
        assert_eq!(direction_on_port(&other, &[NTP_PORT], true), None);
        assert_eq!(direction_on_port(&other, &[NTP_PORT], false), None);

        // A request must go to the server port, a reply must come from it.
        let from_server_port = datagram(("192.168.1.1", 53), ("192.168.1.10", 40000));
        assert_eq!(direction_on_port(&from_server_port, &[DNS_PORT], false), None);
    }

    #[test]
    fn no_direction_to_group_or_broadcast_addresses() {
        let mdns = datagram(("192.168.1.10", 5353), ("224.0.0.251", 5353));
        assert_eq!(direction_on_port(&mdns, &[MDNS_PORT], true), None);

        let mdns6 = datagram(("fe80::1", 5353), ("ff02::fb", 5353));
        assert_eq!(direction_on_port(&mdns6, &[MDNS_PORT], true), None);

        let offer = datagram(("192.168.1.1", 67), ("255.255.255.255", 68));
        assert_eq!(direction_on_port(&offer, &[DHCP4_SERVER_PORT], true), None);
    }

    #[test]
    fn no_direction_to_a_subnet_broadcast() {
        let mut offer = datagram(("192.168.1.1", 67), ("192.168.1.255", 68));
        offer.destination_mac = Some("FF:FF:FF:FF:FF:FF".to_string());
        assert_eq!(direction_on_port(&offer, &[DHCP4_SERVER_PORT], true), None);

        offer.destination_mac = Some("AA:00:00:00:00:01".to_string());
        assert_eq!(direction_on_port(&offer, &[DHCP4_SERVER_PORT], true), Some(TrafficDirection::ServerToClient));
    }
}
