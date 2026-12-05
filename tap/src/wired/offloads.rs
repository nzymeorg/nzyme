use std::collections::{HashMap, HashSet};
use std::time::{Duration, Instant};

use anyhow::{anyhow, bail, Error};
use log::{info, warn};
use neli::consts::nl::{GenlId, NlmF};
use neli::consts::rtnl::{Ifla, IflaInfo, RtAddrFamily, Rtm};
use neli::consts::socket::NlFamily;
use neli::genl::{AttrTypeBuilder, Genlmsghdr, GenlmsghdrBuilder, Nlattr, NlattrBuilder, NoUserHeader};
use neli::nl::NlPayload;
use neli::rtnl::{Ifinfomsg, IfinfomsgBuilder};
use neli::types::Buffer;

use crate::wireless::dot11::nl_skinny_router::NlSkinnyRouter;

const ETHTOOL_GENL_NAME: &str = "ethtool";
const ETHTOOL_GENL_VERSION: u8 = 1;

// Named like the arguments of `ethtool -K`.
const GRO: &str = "gro";
const HARDWARE_GRO: &str = "rx-gro-hw";
const LRO: &str = "lro";
const GSO: &str = "gso";
const TSO: &str = "tso";
const TX_CHECKSUMMING: &str = "tx";

const REPORTING_ORDER: [&str; 6] = [GRO, HARDWARE_GRO, LRO, GSO, TSO, TX_CHECKSUMMING];

// A stacked interface is handed packets that were already merged on the interface below it.
const MERGED_ON_RECEIVE: [&str; 3] = [GRO, HARDWARE_GRO, LRO];

const KINDS_STACKED_ON_THEIR_LINK: [&str; 6] = ["vlan", "macvlan", "macvtap", "ipvlan", "ipvtap", "macsec"];

const UNFINISHED_CHECKSUMS_REMEMBERED_FOR: Duration = Duration::from_secs(600);

// The features of an interface and the acknowledgment behind them have to fit into the socket together.
const ETHTOOL_RECEIVE_BUFFER_SIZE: usize = 262_144;

#[neli::neli_enum(serialized_type = "u8")]
pub enum EthtoolCommand {
    FeaturesGet = 11
}
impl neli::consts::genl::Cmd for EthtoolCommand {}

#[neli::neli_enum(serialized_type = "u16")]
pub enum EthtoolFeaturesAttr {
    Unspecified = 0,
    Header = 1,
    Hw = 2,
    Wanted = 3,
    Active = 4,
    NoChange = 5
}
impl neli::consts::genl::NlAttrType for EthtoolFeaturesAttr {}

#[neli::neli_enum(serialized_type = "u16")]
pub enum EthtoolHeaderAttr {
    Unspecified = 0,
    DevIndex = 1,
    DevName = 2
}
impl neli::consts::genl::NlAttrType for EthtoolHeaderAttr {}

#[neli::neli_enum(serialized_type = "u16")]
pub enum EthtoolBitsetAttr {
    Unspecified = 0,
    NoMask = 1,
    Size = 2,
    Bits = 3
}
impl neli::consts::genl::NlAttrType for EthtoolBitsetAttr {}

#[neli::neli_enum(serialized_type = "u16")]
pub enum EthtoolBitsetBitsAttr {
    Unspecified = 0,
    Bit = 1
}
impl neli::consts::genl::NlAttrType for EthtoolBitsetBitsAttr {}

#[neli::neli_enum(serialized_type = "u16")]
pub enum EthtoolBitsetBitAttr {
    Unspecified = 0,
    Index = 1,
    Name = 2,
    Value = 3
}
impl neli::consts::genl::NlAttrType for EthtoolBitsetBitAttr {}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Offload {
    pub interface: String,
    pub feature: String
}

#[derive(Debug, Default)]
struct Features {
    hw: HashSet<String>,
    active: HashSet<String>,
    no_change: HashSet<String>
}

impl Features {
    fn can_be_turned_off(&self, feature: &str) -> bool {
        self.active.contains(feature) && self.hw.contains(feature) && !self.no_change.contains(feature)
    }
}

#[derive(Debug)]
struct Link {
    index: u32,
    name: String,
    // Not set for a link in another network namespace, where the index means a different interface.
    link: Option<u32>,
    master: Option<u32>,
    kind: Option<String>
}

fn offload_of(feature: &str) -> Option<&'static str> {
    match feature {
        "rx-gro" => Some(GRO),
        "rx-gro-hw" => Some(HARDWARE_GRO),
        "rx-lro" => Some(LRO),
        "tx-generic-segmentation" => Some(GSO),
        "tx-checksum-ipv4" | "tx-checksum-ipv6" | "tx-checksum-ip-generic" => Some(TX_CHECKSUMMING),
        // Not every tx-tcp*-segmentation feature: tx-tcp-accecn-segmentation does nothing without these and
        // cannot be turned off with every tool.
        "tx-tcp-segmentation" | "tx-tcp6-segmentation" | "tx-tcp-ecn-segmentation"
            | "tx-tcp-mangleid-segmentation" => Some(TSO),
        _ => None
    }
}

fn harmful_offloads(interface: &str, features: &Features, below_capture: bool, unfinished_checksums_seen: bool)
    -> Vec<Offload> {
    let active: HashSet<&str> = features.active.iter()
        .filter(|feature| features.can_be_turned_off(feature))
        .filter_map(|feature| offload_of(feature))
        .collect();

    REPORTING_ORDER.iter()
        .filter(|offload| active.contains(*offload))
        .filter(|offload| !below_capture || MERGED_ON_RECEIVE.contains(offload))
        // Only does harm on an interface the tap host sends on, and that shows as unfinished checksums.
        .filter(|offload| **offload != TX_CHECKSUMMING || unfinished_checksums_seen)
        .map(|offload| Offload { interface: interface.to_string(), feature: offload.to_string() })
        .collect()
}

fn interfaces_below(links: &[Link], interface: &str) -> Vec<String> {
    let Some(capture) = links.iter().find(|link| link.name == interface) else {
        return Vec::new();
    };

    let mut visited: HashSet<u32> = HashSet::from([capture.index]);
    let mut pending: Vec<&Link> = vec![capture];
    let mut below: Vec<String> = Vec::new();

    while let Some(current) = pending.pop() {
        let stacked_on = current.kind.as_deref()
            .filter(|kind| KINDS_STACKED_ON_THEIR_LINK.contains(kind))
            .and(current.link);

        for link in links {
            let is_below = link.master == Some(current.index) || stacked_on == Some(link.index);

            if is_below && visited.insert(link.index) {
                below.push(link.name.clone());
                pending.push(link);
            }
        }
    }

    below.sort();
    below
}

fn text_of(payload: &[u8]) -> String {
    let end = payload.iter().position(|byte| *byte == 0).unwrap_or(payload.len());
    String::from_utf8_lossy(&payload[..end]).to_string()
}

fn names_of_set_bits(bitset: &Nlattr<EthtoolFeaturesAttr, Buffer>) -> Result<HashSet<String>, Error> {
    let mut names = HashSet::new();

    let attributes = bitset.get_attr_handle::<EthtoolBitsetAttr>()?;
    let Some(bits) = attributes.get_attribute(EthtoolBitsetAttr::Bits) else {
        return Ok(names);
    };

    // A bitset without a mask only lists the bits that are set. One with a mask lists every bit of the mask.
    let lists_set_bits_only = attributes.get_attribute(EthtoolBitsetAttr::NoMask).is_some();

    for bit in bits.get_attr_handle::<EthtoolBitsetBitsAttr>()?.iter() {
        let bit = bit.get_attr_handle::<EthtoolBitsetBitAttr>()?;
        let is_set = lists_set_bits_only || bit.get_attribute(EthtoolBitsetBitAttr::Value).is_some();

        if let (true, Some(name)) = (is_set, bit.get_attribute(EthtoolBitsetBitAttr::Name)) {
            names.insert(text_of(name.nla_payload().as_ref()));
        }
    }

    Ok(names)
}

struct OffloadReader {
    ethtool_socket: NlSkinnyRouter,
    ethtool_family_id: u16,
    route_socket: NlSkinnyRouter
}

impl OffloadReader {

    fn connect() -> Result<Self, Error> {
        let mut ethtool_socket = NlSkinnyRouter::connect(NlFamily::Generic)
            .map_err(|e| anyhow!("Could not open Netlink ethtool socket: {}", e))?;

        ethtool_socket.set_receive_buffer_size(ETHTOOL_RECEIVE_BUFFER_SIZE)
            .map_err(|e| anyhow!("Could not set receive buffer size of Netlink ethtool socket: {}", e))?;

        let ethtool_family_id = ethtool_socket.resolve_genl_family(ETHTOOL_GENL_NAME)
            .map_err(|e| anyhow!("Could not resolve Netlink ethtool family, which requires Linux 5.8 or newer: {}", e))?;

        let route_socket = NlSkinnyRouter::connect(NlFamily::Route)
            .map_err(|e| anyhow!("Could not open Netlink route socket: {}", e))?;

        Ok(Self { ethtool_socket, ethtool_family_id, route_socket })
    }

    fn features(&mut self, interface: &str) -> Result<Features, Error> {
        let device_name = NlattrBuilder::default()
            .nla_type(AttrTypeBuilder::default().nla_type(EthtoolHeaderAttr::DevName).build()?)
            .nla_payload(interface)
            .build()?;

        let header = NlattrBuilder::default()
            .nla_type(AttrTypeBuilder::default().nla_type(EthtoolFeaturesAttr::Header).nla_nested(true).build()?)
            .nla_payload(Buffer::new())
            .build()?
            .nest(&device_name)?;

        let request = GenlmsghdrBuilder::<EthtoolCommand, EthtoolFeaturesAttr, NoUserHeader>::default()
            .cmd(EthtoolCommand::FeaturesGet)
            .version(ETHTOOL_GENL_VERSION)
            .attrs(vec![header].into_iter().collect())
            .build()?;

        self.ethtool_socket.send(self.ethtool_family_id, NlmF::ACK, NlPayload::Payload(request))?;

        let messages = match self.ethtool_socket.recv::<GenlId, Genlmsghdr<EthtoolCommand, EthtoolFeaturesAttr>>() {
            Some(Ok(messages)) => messages,
            Some(Err(e)) => bail!("Could not receive features of [{}]: {}", interface, e),
            None => bail!("Could not receive features of [{}].", interface)
        };

        let mut features: Option<Features> = None;

        for message in messages {
            if let NlPayload::Payload(payload) = message.nl_payload() {
                let attributes = payload.attrs().get_attr_handle();

                let names = |attribute: EthtoolFeaturesAttr| -> Result<HashSet<String>, Error> {
                    match attributes.get_attribute(attribute) {
                        Some(bitset) => names_of_set_bits(bitset),
                        None => Ok(HashSet::new())
                    }
                };

                features = Some(Features {
                    hw: names(EthtoolFeaturesAttr::Hw)?,
                    active: names(EthtoolFeaturesAttr::Active)?,
                    no_change: names(EthtoolFeaturesAttr::NoChange)?
                });
            }
        }

        features.ok_or_else(|| anyhow!("No features in Netlink response for [{}].", interface))
    }

    fn links(&mut self) -> Result<Vec<Link>, Error> {
        let request = IfinfomsgBuilder::default().ifi_family(RtAddrFamily::Unspecified).build()?;
        self.route_socket.send(Rtm::Getlink, NlmF::DUMP, NlPayload::Payload(request))?;

        let messages = match self.route_socket.recv::<Rtm, Ifinfomsg>() {
            Some(Ok(messages)) => messages,
            Some(Err(e)) => bail!("Could not receive links: {}", e),
            None => bail!("Could not receive links.")
        };

        let mut links = Vec::new();

        for message in messages {
            if let NlPayload::Payload(payload) = message.nl_payload() {
                let attributes = payload.rtattrs().get_attr_handle();

                let Some(name) = attributes.get_attribute(Ifla::Ifname) else {
                    continue;
                };

                let kind = match attributes.get_attribute(Ifla::Linkinfo) {
                    Some(info) => info.get_attr_handle::<IflaInfo>()?
                        .get_attribute(IflaInfo::Kind)
                        .map(|kind| text_of(kind.rta_payload().as_ref())),
                    None => None
                };

                let link = match attributes.get_attribute(Ifla::LinkNetnsid) {
                    Some(_) => None,
                    None => attributes.get_attr_payload_as::<u32>(Ifla::Link).ok()
                };

                links.push(Link {
                    index: *payload.ifi_index() as u32,
                    name: text_of(name.rta_payload().as_ref()),
                    link,
                    master: attributes.get_attr_payload_as::<u32>(Ifla::Master).ok(),
                    kind
                });
            }
        }

        Ok(links)
    }

    fn read(&mut self, interface: &str, links: &[Link], unfinished_checksums_seen: bool)
        -> Result<Vec<Offload>, Error> {
        let mut offloads = harmful_offloads(interface, &self.features(interface)?, false, unfinished_checksums_seen);

        for below in interfaces_below(links, interface) {
            offloads.extend(harmful_offloads(&below, &self.features(&below)?, true, unfinished_checksums_seen));
        }

        Ok(offloads)
    }

}

pub struct OffloadMonitor {
    reader: Option<OffloadReader>,
    unfinished_checksums: u64,
    unfinished_checksums_seen_at: Option<Instant>,
    previous: HashMap<String, Option<Vec<Offload>>>
}

impl OffloadMonitor {

    pub fn new() -> Self {
        Self {
            reader: None,
            unfinished_checksums: 0,
            unfinished_checksums_seen_at: None,
            previous: HashMap::new()
        }
    }

    // No value for an interface means that its offloads could not be read.
    pub fn check(&mut self, interfaces: &[String], unfinished_checksums: u64) -> HashMap<String, Option<Vec<Offload>>> {
        let unfinished_checksums_seen = self.unfinished_checksums_seen(unfinished_checksums, Instant::now());

        let mut links: Option<Vec<Link>> = None;
        let mut offloads = HashMap::new();

        for interface in interfaces {
            let read = match self.read(interface, &mut links, unfinished_checksums_seen) {
                Ok(read) => Some(read),
                Err(e) => {
                    if self.previous.get(interface) != Some(&None) {
                        warn!("Could not read offload settings of capture interface [{}]. {}", interface, e);
                    }

                    // A failed exchange can leave messages behind that would be read as the next response.
                    self.reader = None;

                    None
                }
            };

            offloads.insert(interface.clone(), read);
        }

        self.log_changes(&offloads);
        self.previous = offloads.clone();

        offloads
    }

    fn read(&mut self, interface: &str, links: &mut Option<Vec<Link>>, unfinished_checksums_seen: bool)
        -> Result<Vec<Offload>, Error> {
        let reader = match &mut self.reader {
            Some(reader) => reader,
            None => self.reader.insert(OffloadReader::connect()?)
        };

        let links = match links {
            Some(links) => links,
            None => links.insert(reader.links()?)
        };

        reader.read(interface, links, unfinished_checksums_seen)
    }

    fn unfinished_checksums_seen(&mut self, unfinished_checksums: u64, now: Instant) -> bool {
        if unfinished_checksums != self.unfinished_checksums {
            self.unfinished_checksums = unfinished_checksums;
            self.unfinished_checksums_seen_at = Some(now);
        }

        self.unfinished_checksums_seen_at
            .is_some_and(|seen_at| now.duration_since(seen_at) < UNFINISHED_CHECKSUMS_REMEMBERED_FOR)
    }

    fn log_changes(&self, offloads: &HashMap<String, Option<Vec<Offload>>>) {
        for (interface, current) in offloads {
            let Some(current) = current else {
                continue;
            };

            let previous = self.previous.get(interface).and_then(|previous| previous.as_ref());
            if previous == Some(current) {
                continue;
            }

            if !current.is_empty() {
                warn!("Offloading is turned on for capture interface [{}]. Turn it off with: {}. The setting is \
                    lost when this machine restarts. See https://go.nzyme.org/taps-offloading-permanent for how to \
                    make it permanent.", interface, commands_to_turn_off(current).join(" && "));
            } else if previous.is_some() {
                info!("Offloading is turned off for capture interface [{}].", interface);
            }
        }
    }

}

fn commands_to_turn_off(offloads: &[Offload]) -> Vec<String> {
    let mut commands: Vec<String> = Vec::new();

    for offload in offloads {
        let command = format!("ethtool -K {}", offload.interface);

        match commands.iter_mut().find(|c| c.starts_with(&format!("{} ", command))) {
            Some(existing) => existing.push_str(&format!(" {} off", offload.feature)),
            None => commands.push(format!("{} {} off", command, offload.feature))
        }
    }

    commands
}

#[cfg(test)]
mod tests {
    use super::*;

    fn features(active: &[&str], fixed: &[&str]) -> Features {
        let set = |names: &[&str]| names.iter().map(|name| name.to_string()).collect::<HashSet<String>>();

        Features {
            hw: set(active).difference(&set(fixed)).cloned().collect(),
            active: set(active),
            no_change: HashSet::new()
        }
    }

    fn names(offloads: &[Offload]) -> Vec<String> {
        offloads.iter().map(|offload| format!("{}:{}", offload.interface, offload.feature)).collect()
    }

    fn link(index: u32, name: &str, kind: Option<&str>, link: Option<u32>, master: Option<u32>) -> Link {
        Link { index, name: name.to_string(), link, master, kind: kind.map(|kind| kind.to_string()) }
    }

    #[test]
    fn reports_what_shrinks_the_capture_buffer_or_merges_packets() {
        let features = features(&[
            "rx-gro", "rx-gro-hw", "rx-lro", "tx-generic-segmentation", "tx-tcp-segmentation",
            "tx-tcp6-segmentation", "rx-checksum", "tx-scatter-gather",
            "rx-gro-list", "tx-udp-segmentation", "rx-vlan-hw-parse"
        ], &[]);

        assert_eq!(
            names(&harmful_offloads("eth0", &features, false, false)),
            vec!["eth0:gro", "eth0:rx-gro-hw", "eth0:lro", "eth0:gso", "eth0:tso"]
        );
    }

    #[test]
    fn reports_every_tcp_segmentation_feature_that_libpcap_checks() {
        for feature in ["tx-tcp-segmentation", "tx-tcp6-segmentation", "tx-tcp-ecn-segmentation",
            "tx-tcp-mangleid-segmentation"] {
            assert_eq!(names(&harmful_offloads("eth0", &features(&[feature], &[]), false, false)), vec!["eth0:tso"]);
        }

        let accurate_ecn_only = features(&["tx-tcp-accecn-segmentation"], &[]);
        assert!(harmful_offloads("eth0", &accurate_ecn_only, false, false).is_empty());
    }

    #[test]
    fn reports_nothing_with_offloading_turned_off() {
        let features = features(&["rx-checksum", "tx-scatter-gather", "rx-vlan-hw-parse"], &[]);

        assert!(harmful_offloads("eth0", &features, false, true).is_empty());
    }

    #[test]
    fn reports_tx_checksumming_only_when_unfinished_checksums_were_seen() {
        for feature in ["tx-checksum-ipv4", "tx-checksum-ipv6", "tx-checksum-ip-generic"] {
            let features = features(&[feature], &[]);

            assert!(harmful_offloads("eth0", &features, false, false).is_empty());
            assert_eq!(names(&harmful_offloads("eth0", &features, false, true)), vec!["eth0:tx"]);
        }

        let other_checksums = features(&["tx-checksum-sctp", "tx-checksum-fcoe-crc"], &[]);
        assert!(harmful_offloads("eth0", &other_checksums, false, true).is_empty());
    }

    #[test]
    fn does_not_report_what_cannot_be_turned_off() {
        let fixed = features(&["rx-gro", "tx-checksum-ip-generic", "rx-lro"], &["tx-checksum-ip-generic", "rx-lro"]);
        assert_eq!(names(&harmful_offloads("lo", &fixed, false, true)), vec!["lo:gro"]);

        let mut never_changed = features(&["rx-gro", "tx-generic-segmentation"], &[]);
        never_changed.no_change.insert("rx-gro".to_string());
        assert_eq!(names(&harmful_offloads("eth0", &never_changed, false, false)), vec!["eth0:gso"]);
    }

    #[test]
    fn reports_a_group_if_one_of_its_features_can_be_turned_off() {
        let features = features(&["tx-tcp-segmentation", "tx-tcp6-segmentation"], &["tx-tcp-segmentation"]);

        assert_eq!(names(&harmful_offloads("eth0", &features, false, false)), vec!["eth0:tso"]);
    }

    #[test]
    fn reports_only_what_merges_packets_below_a_capture_interface() {
        let features = features(&[
            "rx-gro", "rx-gro-hw", "rx-lro", "tx-generic-segmentation", "tx-tcp-segmentation", "tx-checksum-ipv4"
        ], &[]);

        assert_eq!(
            names(&harmful_offloads("eth0", &features, true, true)),
            vec!["eth0:gro", "eth0:rx-gro-hw", "eth0:lro"]
        );
    }

    #[test]
    fn finds_the_ports_of_a_bond() {
        let links = vec![
            link(1, "lo", None, None, None),
            link(2, "eth0", None, None, Some(4)),
            link(3, "eth1", None, None, Some(4)),
            link(4, "bond0", Some("bond"), None, None),
            link(5, "eth2", None, None, None)
        ];

        assert_eq!(interfaces_below(&links, "bond0"), vec!["eth0", "eth1"]);
        assert!(interfaces_below(&links, "eth0").is_empty());
        assert!(interfaces_below(&links, "eth2").is_empty());
        assert!(interfaces_below(&links, "missing0").is_empty());
    }

    #[test]
    fn finds_everything_below_a_vlan_on_a_bond() {
        let links = vec![
            link(2, "eth0", None, None, Some(4)),
            link(3, "eth1", None, None, Some(4)),
            link(4, "bond0", Some("bond"), None, None),
            link(5, "bond0.100", Some("vlan"), Some(4), None)
        ];

        assert_eq!(interfaces_below(&links, "bond0.100"), vec!["bond0", "eth0", "eth1"]);
    }

    #[test]
    fn does_not_take_the_other_end_of_a_pair_or_a_tunnel_endpoint_as_below() {
        let links = vec![
            link(2, "eth0", None, None, None),
            link(3, "veth0", Some("veth"), Some(4), None),
            link(4, "veth1", Some("veth"), Some(3), None),
            link(5, "vxlan0", Some("vxlan"), Some(2), None)
        ];

        assert!(interfaces_below(&links, "veth0").is_empty());
        assert!(interfaces_below(&links, "vxlan0").is_empty());
    }

    #[test]
    fn does_not_follow_a_link_into_another_namespace() {
        let links = vec![
            link(2, "eth0", None, None, None),
            link(7, "macvlan0", Some("macvlan"), None, None)
        ];

        assert!(interfaces_below(&links, "macvlan0").is_empty());
    }

    #[test]
    fn survives_links_that_point_at_each_other() {
        let links = vec![
            link(2, "a", Some("vlan"), Some(3), Some(3)),
            link(3, "b", Some("vlan"), Some(2), Some(2))
        ];

        assert_eq!(interfaces_below(&links, "a"), vec!["b"]);
    }

    #[test]
    fn remembers_unfinished_checksums_for_ten_minutes() {
        let mut monitor = OffloadMonitor::new();
        let start = Instant::now();

        assert!(!monitor.unfinished_checksums_seen(0, start));
        assert!(monitor.unfinished_checksums_seen(5, start + Duration::from_secs(10)));
        assert!(monitor.unfinished_checksums_seen(5, start + Duration::from_secs(600)));
        assert!(!monitor.unfinished_checksums_seen(5, start + Duration::from_secs(611)));
        assert!(monitor.unfinished_checksums_seen(6, start + Duration::from_secs(700)));
    }

    #[test]
    fn builds_one_command_per_interface() {
        let offloads = vec![
            Offload { interface: "bond0".to_string(), feature: "gro".to_string() },
            Offload { interface: "bond0".to_string(), feature: "gso".to_string() },
            Offload { interface: "eth0".to_string(), feature: "gro".to_string() },
            Offload { interface: "eth01".to_string(), feature: "lro".to_string() }
        ];

        assert_eq!(commands_to_turn_off(&offloads), vec![
            "ethtool -K bond0 gro off gso off",
            "ethtool -K eth0 gro off",
            "ethtool -K eth01 lro off"
        ]);
    }

    fn attribute<T: neli::consts::genl::NlAttrType>(attribute_type: T, payload: &[u8]) -> Nlattr<T, Buffer> {
        NlattrBuilder::default()
            .nla_type(AttrTypeBuilder::default().nla_type(attribute_type).build().unwrap())
            .nla_payload(Buffer::from(payload.to_vec()))
            .build()
            .unwrap()
    }

    fn bitset(without_mask: bool, bits: &[(&str, bool)]) -> Nlattr<EthtoolFeaturesAttr, Buffer> {
        let mut listed = attribute(EthtoolBitsetAttr::Bits, &[]);
        for (name, is_set) in bits {
            let mut bit = attribute(EthtoolBitsetBitsAttr::Bit, &[])
                .nest(&attribute(EthtoolBitsetBitAttr::Index, &[0, 0, 0, 0])).unwrap()
                .nest(&attribute(EthtoolBitsetBitAttr::Name, format!("{}\0", name).as_bytes())).unwrap();

            if *is_set {
                bit = bit.nest(&attribute(EthtoolBitsetBitAttr::Value, &[])).unwrap();
            }

            listed = listed.nest(&bit).unwrap();
        }

        let mut bitset = attribute(EthtoolFeaturesAttr::Active, &[]);
        if without_mask {
            bitset = bitset.nest(&attribute(EthtoolBitsetAttr::NoMask, &[])).unwrap();
        }

        bitset.nest(&listed).unwrap()
    }

    #[test]
    fn reads_every_listed_bit_of_a_bitset_without_a_mask() {
        let names = names_of_set_bits(&bitset(true, &[("rx-gro", false), ("rx-lro", false)])).unwrap();

        assert_eq!(names, HashSet::from(["rx-gro".to_string(), "rx-lro".to_string()]));
    }

    #[test]
    fn reads_only_the_bits_with_a_value_of_a_bitset_with_a_mask() {
        let names = names_of_set_bits(&bitset(false, &[("rx-gro", true), ("rx-lro", false)])).unwrap();

        assert_eq!(names, HashSet::from(["rx-gro".to_string()]));
    }

    #[test]
    fn reads_a_bitset_without_bits() {
        assert!(names_of_set_bits(&attribute(EthtoolFeaturesAttr::Active, &[])).unwrap().is_empty());
        assert!(names_of_set_bits(&bitset(true, &[])).unwrap().is_empty());
    }

    #[test]
    fn reads_names_up_to_their_terminator() {
        assert_eq!(text_of(b"rx-gro\0"), "rx-gro");
        assert_eq!(text_of(b"rx-gro"), "rx-gro");
        assert_eq!(text_of(b""), "");
    }
}
