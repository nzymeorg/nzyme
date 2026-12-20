use std::sync::{Arc, Mutex};
use anyhow::{bail, Error};
use crate::wireless::dot11::frames::{CipherSuite, CipherSuites, CountryInformation, Dot11Capabilities, Dot11Frame, EncryptionProtocol, FingerprintParameters, InfraStructureType, KeyManagementMode, PmfMode, PwnagotchiData, RegulatoryEnvironment, SecurityInformation, TaggedParameters};
use bitvec::{view::BitView, order::Lsb0};
use byteorder::{ByteOrder, LittleEndian};
use log::{debug, trace, warn};
use crate::messagebus::bus::Bus;
use crate::metrics::Metrics;
use crate::protocols::detection::dot11_tagged_parameters_tagger::tag_advertisement_frame_tags;
use crate::protocols::parsers::dot11::management::channel_switch_element_parser;
use crate::protocols::parsers::dot11::management::channel_switch_element_parser::ChannelElements;
use crate::wireless::tags::Tag;

pub fn parse_capabilities(mask: &[u8]) -> Result<Dot11Capabilities, Error> {
    if mask.len() != 2 {
        bail!("Capabilities flags must be 2 bytes, provided <{}>.", mask.len())
    }

    let bmask = mask.view_bits::<Lsb0>();

    /*
     * We are using unwrap() here because the bounds length
     * above ensures enough bits for the access ops.
     */

    let ess = *bmask.get(0).unwrap();
    let ibss = *bmask.get(1).unwrap();

    let infrastructure_type: InfraStructureType;
    if ess && !ibss {
        infrastructure_type = InfraStructureType::AccessPoint;
    } else if !ess && ibss {
        infrastructure_type = InfraStructureType::AdHoc;
    } else {
        infrastructure_type = InfraStructureType::Invalid;
        trace!("Invalid beacon infrastructure type.")
    }

    Ok(Dot11Capabilities {
        infrastructure_type,
        privacy: *bmask.get(4).unwrap(),
        short_preamble: *bmask.get(5).unwrap(),
        pbcc: *bmask.get(6).unwrap(),
        channel_agility: *bmask.get(7).unwrap(),
        short_slot_time: *bmask.get(10).unwrap(),
        dsss_ofdm: *bmask.get(13).unwrap(),
    })
}

pub struct TaggedParameterParserData {
    pub tagged_parameters: TaggedParameters,
    pub security: Vec<SecurityInformation>,
    pub security_bytes: Vec<u8>,
    pub has_wps: bool,
    pub tags: Vec<Tag>
}

const MAX_SSID_BYTES: usize = 32;
const ORDER_BIT: u8 = 0b1000_0000;
const FRAGMENT_NUMBER: u8 = 0b0000_1111;

// None for a hidden SSID. Some access points send it empty, others as NULL bytes of its length.
fn read_ssid(data: &[u8]) -> Option<String> {
    let ssid = String::from_utf8_lossy(data).to_string();

    if ssid.chars().all(|c| c.is_whitespace() || c.is_control()) {
        None
    } else {
        Some(ssid)
    }
}

// The SSID of a frame is that of its first SSID element. Clients ignore any further one, and so does the tap.
pub(crate) fn read_first_ssid(elements: &[u8]) -> Option<String> {
    let mut cursor = 0;

    while cursor + 2 <= elements.len() {
        let number = elements[cursor];
        let length = elements[cursor + 1] as usize;
        cursor += 2;

        if elements.len() < cursor + length {
            return None;
        }

        // Clients do not take a name of more than 32 bytes. Such a frame has none.
        if number == 0 {
            return if length > MAX_SSID_BYTES { None } else { read_ssid(&elements[cursor..cursor + length]) };
        }

        cursor += length;
    }

    None
}

#[allow(clippy::single_match)]
pub fn parse_tagged_parameters(payload: &[u8],
                               bssid: String,
                               rssi: Option<i8>,
                               frequency: Option<u16>,
                               bus: Arc<Bus>,
                               metrics: Arc<Mutex<Metrics>>) -> Result<TaggedParameterParserData, Error> {
    let ssid = payload.get(36..).and_then(read_first_ssid);
    let mut supported_rates: Option<Vec<f32>> = Option::None;
    let mut extended_supported_rates: Option<Vec<f32>> = Option::None;
    let mut supported_rates_bytes: Option<Vec<u8>> = Option::None;
    let mut extended_supported_rates_bytes: Option<Vec<u8>> = Option::None;
    let mut country_information: Option<CountryInformation> = Option::None;
    let mut ht_capabilities: Option<Vec<u8>> = Option::None;
    let mut vht_capabilities: Option<Vec<u8>> = Option::None;
    let mut he_capabilities: Option<Vec<u8>> = Option::None;
    let mut extended_capabilities: Option<Vec<u8>> = Option::None;
    let mut security: Vec<SecurityInformation> = Vec::new();

    /*
     * What the fingerprint is built from is taken from the first element of a kind, like a client does, and as it
     * was sent, whether or not it can be parsed. Anything else could be changed without changing the fingerprint.
     */
    let mut rsn_element: Option<Vec<u8>> = Option::None;
    let mut wpa_element: Option<Vec<u8>> = Option::None;
    let mut rsnx_element: Option<Vec<u8>> = Option::None;
    let mut rsn_override_elements: [Option<Vec<u8>>; 3] = [Option::None, Option::None, Option::None];
    let mut mobility_domain_element: Option<Vec<u8>> = Option::None;
    let mut pwnagotchi_parts: Vec<String> = Vec::new();
    let mut tags: Vec<Tag> = Vec::new();

    // WPS.
    let mut has_wps = false;

    let mut cursor: usize = 36;
    if payload.len() > cursor+2 {
        loop {
            // we need at least 2 bytes for the tag number and length. current and next byte.
            if cursor + 1 >= payload.len() {
                break;
            }

            let number = &payload[cursor];
            cursor += 1;
            let length = payload[cursor] as usize;
            cursor += 1;

            if payload.len() < cursor+length {
                trace!("Invalid tag length reported. Not calculating any more tagged parameters for this frame.");
                break;
            }

            let data = &payload[cursor..cursor+length];
            cursor += length;

            match number {
                1 => {
                    // Supported rates.
                    if supported_rates_bytes.is_none() {
                        supported_rates = Option::Some(parse_rates(data));
                        supported_rates_bytes = Option::Some(data.to_vec());
                    }
                }
                7 => {
                    // Clients read the first country element. One that is too short still is one, without a code.
                    if country_information.is_none() {
                        country_information = Option::Some(match parse_country_information(data) {
                            Ok(ci) => ci,
                            Err(e) => {
                                trace!("Could not parse country information: {}", e);
                                CountryInformation {
                                    country_code: String::new(),
                                    environment: RegulatoryEnvironment::Unknown,
                                    first_channel: 0,
                                    channel_count: 0,
                                    max_transmit_power: 0
                                }
                            }
                        });
                    }
                }
                45 => {
                    // HT capabilities.
                    if ht_capabilities.is_none() {
                        ht_capabilities = Option::Some(data.to_vec());
                    }
                },
                54 => {
                    // Mobility domain.
                    if mobility_domain_element.is_none() {
                        mobility_domain_element = Option::Some(element_as_sent(*number, data));
                    }
                },
                48 => {
                    // RSN. (WPA 2/3)
                    if rsn_element.is_none() {
                        rsn_element = Option::Some(element_as_sent(*number, data));
                    }

                    // An element that cannot be read is still an attempt at security: the network is not open.
                    let suites: CipherSuites = match parse_wpa_security(data) {
                        Ok(suites) => suites,
                        Err(e) => {
                            trace!("Could not parse RSN information: {}", e);
                            security.push(unreadable_security());
                            continue;
                        }
                    };

                    if data.len() < suites.cursor+2 {
                        trace!("Could not parse PMF information: Payload too short.");
                        security.push(unreadable_security());
                        continue;
                    }

                    let pmf = match parse_pmf_mode(&data[suites.cursor..data.len()]) {
                        Ok(pmf) => pmf,
                        Err(e) => {
                            trace!("Could not parse PMF mode: {}", e);
                            security.push(unreadable_security());
                            continue;
                        }
                    };

                    let operating_channel_validation = parse_operating_channel_validation(
                        &data[suites.cursor..data.len()]
                    );

                    // A suite combination that is no known protocol must not make the network look open.
                    let protocols = match decide_wpa_identifier(&suites, &pmf) {
                        Ok(protocol) => vec![protocol],
                        Err(e) => {
                            trace!("Could not decide RSN protocol: {}", e);
                            vec![EncryptionProtocol::Invalid]
                        }
                    };

                    security.push(SecurityInformation {
                        protocols,
                        pmf,
                        suites: Option::Some(suites),
                        operating_channel_validation,
                        beacon_protection: false
                    });
                }
                50 => {
                    // Extended supported rates.
                    if extended_supported_rates_bytes.is_none() {
                        extended_supported_rates = Option::Some(parse_rates(data));
                        extended_supported_rates_bytes = Option::Some(data.to_vec());
                    }
                },
                127 => {
                    // Extended capabilities.
                    if extended_capabilities.is_none() {
                        extended_capabilities = Option::Some(data.to_vec());
                    }
                }
                191 => {
                    // VHT capabilities.
                    if vht_capabilities.is_none() {
                        vht_capabilities = Option::Some(data.to_vec());
                    }
                }
                244 => {
                    // RSN extension.
                    if rsnx_element.is_none() {
                        rsnx_element = Option::Some(element_as_sent(*number, data));
                    }
                }
                255 => {
                    // Element ID extension: HE capabilities.
                    if data.first() == Some(&ELEMENT_EXTENSION_HE_CAPABILITIES) && he_capabilities.is_none() {
                        he_capabilities = Option::Some(data.to_vec());
                    }
                }
                221 => {
                    // Vendor tags.
                    if data.len() < 4 {
                        trace!("Vendor tag too short to hold even OUI tag. Skipping.");
                        continue;
                    }

                    // RSN overriding: security settings for clients that support them, next to the RSN element.
                    if data[0..3] == WIFI_ALLIANCE_OUI {
                        if let Some(position) = RSN_OVERRIDE_TYPES.iter().position(|kind| *kind == data[3]) {
                            if rsn_override_elements[position].is_none() {
                                rsn_override_elements[position] = Option::Some(element_as_sent(*number, data));
                            }
                        }
                    }

                    match &data[0..3] {
                        // Microsoft Corp.
                        [0x00,0x50,0xf2] => {
                            match &data[3] {
                                // WPS.
                                0x04 => has_wps = true,

                                // WPA 1.
                                0x01 => {
                                    if wpa_element.is_none() {
                                        wpa_element = Option::Some(element_as_sent(*number, data));
                                    }

                                    let suites: CipherSuites = match parse_wpa_security(&data[4..data.len()]) {
                                        Ok(suites) => suites,
                                        Err(e) => {
                                            trace!("Could not parse WPA1 information: {}", e);
                                            security.push(unreadable_security());
                                            continue;
                                        }
                                    };

                                    security.push(SecurityInformation {
                                        protocols: vec![EncryptionProtocol::WPA1],
                                        suites: Option::Some(suites),
                                        pmf: PmfMode::Unavailable,
                                        operating_channel_validation: false,
                                        beacon_protection: false
                                    });
                                }

                                _ => {}
                            }
                        },
                        _ => {
                            // Potentially tag anything else / anything unknown.
                            tags.extend(tag_advertisement_frame_tags(
                                data, bssid.clone(), rssi, frequency, bus.clone(), metrics.clone())
                            );
                        }
                    }
                },
                222 => {
                    // Pwnagotchi announcement parasite protocol.
                    tags.push(Tag::Pwnagotchi);
                    pwnagotchi_parts.push(String::from_utf8_lossy(data).to_string());
                }
                _ => {}
            };
        }
    } else {
        trace!("Tagged parameters are too short. Not calculating for this frame.");
    }

    let mut channel_elements = match payload.len() > 36 {
        true => channel_switch_element_parser::parse_elements(&payload[36..]),
        false => ChannelElements::default()
    };

    // With the order bit set, a receiver may expect an HT Control field before the body, so both places are read.
    if channel_elements.announcement.is_none() && payload.len() > 40 && payload[1] & 0b1000_0000 != 0 {
        let shifted = channel_switch_element_parser::parse_elements(&payload[40..]);
        if shifted.announcement.is_some() {
            channel_elements = shifted;
        }
    }

    let beacon_protection = parse_beacon_protection(&extended_capabilities);
    for sec in security.iter_mut() {
        sec.beacon_protection = beacon_protection;
    }

    let pwnagotchi_data = match pwnagotchi_parts.is_empty() {
        false => {
            match serde_json::from_str::<PwnagotchiData>(&pwnagotchi_parts.join("")) {
                Ok(json) => Some(json),
                Err(e) => {
                    warn!("Could not deserialize Pwnagotchi payload: {}", e);
                    None
                }
            }
        }
        true => None
    };

    let tagged_parameters = TaggedParameters {
        ssid,
        supported_rates,
        extended_supported_rates,
        supported_rates_bytes,
        extended_supported_rates_bytes,
        country_information,
        elements_at_usual_offset: payload[1] & ORDER_BIT == 0 && payload[22] & FRAGMENT_NUMBER == 0,
        ht_capabilities,
        vht_capabilities,
        he_capabilities,
        extended_capabilities,
        pwnagotchi_data,
        channel_switch: channel_elements.announcement,
        current_frequency: channel_elements.current_frequency
    };

    // Mark as open network when no security mechanisms were detected.
    if security.is_empty() {
        security.push(SecurityInformation {
            protocols: vec![EncryptionProtocol::None],
            suites: Option::None,
            pmf: PmfMode::Unavailable,
            operating_channel_validation: false,
            beacon_protection
        });
    }

    let mut security_bytes = rsn_element.unwrap_or_default();
    security_bytes.extend(wpa_element.unwrap_or_default());
    security_bytes.extend(rsnx_element.unwrap_or_default());
    for element in rsn_override_elements {
        security_bytes.extend(element.unwrap_or_default());
    }
    security_bytes.extend(mobility_domain_element.unwrap_or_default());

    Ok(TaggedParameterParserData {
        tagged_parameters,
        security,
        security_bytes,
        has_wps,
        tags
    })
}

// Read from the country string and the first triplet. More triplets can follow.
fn parse_country_information(data: &[u8]) -> Result<CountryInformation, Error> {
    if data.len() < 6 {
        bail!("Country information must be at least 6 bytes, provided <{}>.", data.len());
    }

    let country_code = String::from_utf8_lossy(&data[0..2]).to_string();

    let environment = match &data[2] {
        32 => RegulatoryEnvironment::All,
        73 => RegulatoryEnvironment::Indoors,
        79 => RegulatoryEnvironment::Outdoors,
        _ => RegulatoryEnvironment::Unknown
    };

    let first_channel = data[3];
    let channel_count = data[4];
    let max_transmit_power = data[5];

    Ok(CountryInformation {
        country_code,
        environment,
        first_channel,
        channel_count,
        max_transmit_power,
    })
}


const BASIC_RATE: u8 = 0b1000_0000;
const LOWEST_BSS_MEMBERSHIP_SELECTOR: u8 = 122;

/*
 * A rate is given in units of 500 kbit/s, with the top bit set if every client must support it. The highest values
 * with that bit set are no rates but BSS membership selectors: features a client must support to join.
 */
fn parse_rates(data: &[u8]) -> Vec<f32> {
    data.iter()
        .filter(|rate| **rate & BASIC_RATE == 0 || **rate & !BASIC_RATE < LOWEST_BSS_MEMBERSHIP_SELECTOR)
        .map(|rate| (rate & !BASIC_RATE) as f32 / 2.0)
        .filter(|rate| *rate > 0.0)
        .collect()
}

fn parse_wpa_security(data: &[u8]) -> Result<CipherSuites, Error> {
    if data.len() < 2 {
        bail!("Not enough data to read RSN/WPA version.")
    }

    if LittleEndian::read_u16(&data[0..2]) != 1 {
        bail!("Unsupported RSN/WPA version <{:?}>.", &data)
    }

    if data.len() < 6 {
        bail!{"RSN/WPA info doesn't fit group cipher suite."}
    }

    // Group cipher.
    let group_cipher = match parse_cipher_suite(&data[2..6]) {
        Ok(cs) => cs,
        Err(e) => bail!("Could not parse group cipher suite: {}", e)
    };

    if data.len() < 8 {
        bail!{"RSN doesn't fit pairwise cipher suite count."};
    }

    let mut pairwise_ciphers: Vec<CipherSuite> = Vec::new();
    let pair_suite_count = LittleEndian::read_u16(&data[6..8]) as usize;
    let mut cursor: usize = 8;
    for _ in 0..pair_suite_count {
        if data.len() < cursor+4 {
            bail!{"RSN doesn't fit pairwise cipher suites."};
        }

        match parse_cipher_suite(&data[cursor..cursor+4]) {
            Ok(cipher) => pairwise_ciphers.push(cipher),
            Err(e) => bail!("Could not parse pairwise cipher: {}", e)
        }
        cursor += 4;
    }

    if data.len() < cursor+2 {
        bail!{"RSN doesn't fit key management suite count."};
    }

    let mut key_management_modes: Vec<KeyManagementMode> = Vec::new();
    let key_management_suite_count = LittleEndian::read_u16(&data[cursor..cursor+2]) as usize;
    cursor+=2;
    for _ in 0..key_management_suite_count {
        if data.len() < cursor+4 {
            bail!{"RSN doesn't fit key management suites."};
        }

        match parse_key_management_suite(&data[cursor..cursor+4]) {
            Ok(cipher) => key_management_modes.push(cipher),
            Err(e) => bail!("Could not parse key management cipher: {}", e)
        }
        cursor += 4;
    }

    Ok (CipherSuites {
        cursor,
        group_cipher,
        pairwise_ciphers,
        key_management_modes
    })
}

fn parse_key_management_suite(data: &[u8]) -> Result<KeyManagementMode, Error> {
    if data.len() != 4 {
        bail!("Invalid cipher suite length: <{}>.", data.len())
    }

    if data[0..3] != [0x00, 0x0f, 0xac] && data[0..3] != [0x00, 0x50, 0xf2] {
        bail!("Invalid cipher suite OUI: <{:02x?}>.", data)
    }

    match data[3] {
        1 => Ok(KeyManagementMode::DOT1X),
        2 => Ok(KeyManagementMode::PSK),
        3 => Ok(KeyManagementMode::DOT1X_FT),
        4 => Ok(KeyManagementMode::PSK_FT),
        5 => Ok(KeyManagementMode::DOT1X_SHA256),
        6 => Ok(KeyManagementMode::PSK_SHA256),
        7 => Ok(KeyManagementMode::TDLS),
        8 => Ok(KeyManagementMode::SAE),
        9 => Ok(KeyManagementMode::SAE_FT),
        10 => Ok(KeyManagementMode::AP_PEER),
        11 => Ok(KeyManagementMode::DOT1X_B_EAP_SHA256),
        12 => Ok(KeyManagementMode::DOT1X_B_EAP_SHA384), // CNSA
        13 => Ok(KeyManagementMode::DOT1X_FT_SHA384), // CNSA
        _ => {
            debug!("Unknown key management mode: {}", data[3]);
            Ok(KeyManagementMode::Unknown)
        }
    }
}

fn parse_pmf_mode(data: &[u8]) -> Result<PmfMode, Error> {
    if data.len() < 2 {
        bail!("Invalid PMF mode length: <{}>", data.len())
    }

    let bmask = data[0..2].view_bits::<Lsb0>();

    let required = *bmask.get(6).unwrap();
    let capable = *bmask.get(7).unwrap();

    if required {
        Ok(PmfMode::Required)
    } else if capable {
        Ok(PmfMode::Optional)
    } else {
        Ok(PmfMode::Disabled)
    }
}

// OCVC is bit 14 of the RSN capabilities.
fn parse_operating_channel_validation(rsn_capabilities: &[u8]) -> bool {
    rsn_capabilities.len() >= 2 && rsn_capabilities[1] & 0b0100_0000 != 0
}

// Beacon Protection Enabled is bit 84 of the extended capabilities.
fn parse_beacon_protection(extended_capabilities: &Option<Vec<u8>>) -> bool {
    match extended_capabilities {
        Some(caps) => caps.len() > 10 && caps[10] & 0b0001_0000 != 0,
        None => false
    }
}

fn parse_cipher_suite(data: &[u8]) -> Result<CipherSuite, Error> {
    if data.len() != 4 {
        bail!("Invalid cipher suite length: <{}>.", data.len())
    }

    if data[0..3] != [0x00, 0x0f, 0xac] && data[0..3] != [0x00, 0x50, 0xf2] {
        bail!("Invalid cipher suite OUI: <{:02x?}>.", data)
    }

    match data[3] {
        0x00 => Ok(CipherSuite::None),
        0x01 => Ok(CipherSuite::WEP),
        0x02 => Ok(CipherSuite::TKIP),
        0x04 => Ok(CipherSuite::CCMP),
        0x05 => Ok(CipherSuite::WEP104),
        0x06 => Ok(CipherSuite::BIPCMAC128),
        0x08 => Ok(CipherSuite::GCMP128),
        0x09 => Ok(CipherSuite::GCMP256),
        0x0a => Ok(CipherSuite::CCMP256),
        0x0b => Ok(CipherSuite::BIPGMAC128),
        0x0c => Ok(CipherSuite::BIPGMAC256),
        0x0d => Ok(CipherSuite::BIPCMAC256),
        _ => Ok(CipherSuite::Unknown)
    }
}

const ELEMENT_EXTENSION_HE_CAPABILITIES: u8 = 35;
const WIFI_ALLIANCE_OUI: [u8; 3] = [0x50, 0x6f, 0x9a];

// RSNE Override, RSNE Override 2 and RSNXE Override.
const RSN_OVERRIDE_TYPES: [u8; 3] = [0x28, 0x29, 0x2a];

fn unreadable_security() -> SecurityInformation {
    SecurityInformation {
        protocols: vec![EncryptionProtocol::Invalid],
        suites: Option::None,
        pmf: PmfMode::Unavailable,
        operating_channel_validation: false,
        beacon_protection: false
    }
}

// With its header, so that two elements in a row cannot be read as one with a longer body.
fn element_as_sent(number: u8, data: &[u8]) -> Vec<u8> {
    let mut element = vec![number, data.len() as u8];
    element.extend(data);

    element
}

pub fn fingerprint_parameters(caps: &Dot11Capabilities,
                              tagged_params: &TaggedParameters,
                              has_wps: bool,
                              security: &[u8]) -> FingerprintParameters {
    let infrastructure_type: u8 = match caps.infrastructure_type {
        InfraStructureType::Invalid => 0,
        InfraStructureType::AccessPoint => 1,
        InfraStructureType::AdHoc => 2
    };

    FingerprintParameters::new([
        &[infrastructure_type],
        &[caps.privacy as u8],
        &[caps.short_preamble as u8],
        &[caps.pbcc as u8],
        &[caps.channel_agility as u8],
        &[caps.short_slot_time as u8],
        &[caps.dsss_ofdm as u8],
        tagged_params.supported_rates_bytes.as_deref().unwrap_or(&[]),
        tagged_params.extended_supported_rates_bytes.as_deref().unwrap_or(&[]),
        tagged_params.ht_capabilities.as_deref().unwrap_or(&[]),
        tagged_params.vht_capabilities.as_deref().unwrap_or(&[]),
        tagged_params.he_capabilities.as_deref().unwrap_or(&[]),
        tagged_params.extended_capabilities.as_deref().unwrap_or(&[]),
        &[has_wps as u8],
        security
    ])
}

pub fn decide_wpa_identifier(suites: &CipherSuites, pmf: &PmfMode) -> Result<EncryptionProtocol, Error> {
    if suites.key_management_modes.len() == 1
        && *suites.key_management_modes.get(0).unwrap() == KeyManagementMode::Unknown {
        return Ok(EncryptionProtocol::Invalid)
    }

    // WPA3-Enterprise 192?
    if suites.key_management_modes.len() == 1 && suites.pairwise_ciphers.len() == 1
        && (*suites.key_management_modes.get(0).unwrap() == KeyManagementMode::DOT1X_B_EAP_SHA384
        || *suites.key_management_modes.get(0).unwrap() == KeyManagementMode::DOT1X_FT_SHA384)
        && suites.group_cipher == CipherSuite::GCMP256
        && *suites.pairwise_ciphers.get(0).unwrap() == CipherSuite::GCMP256
        && *pmf == PmfMode::Required {
        return Ok(EncryptionProtocol::WPA3EnterpriseCNSA)
    }

    // WPA2/3 Transition Mode.
    if (suites.key_management_modes.contains(&KeyManagementMode::SAE)
        || suites.key_management_modes.contains(&KeyManagementMode::SAE_FT)
        || suites.key_management_modes.contains(&KeyManagementMode::AP_PEER))
        && (suites.key_management_modes.contains(&KeyManagementMode::PSK)
        || suites.key_management_modes.contains(&KeyManagementMode::PSK_FT)
        || suites.key_management_modes.contains(&KeyManagementMode::PSK_SHA256)
        || suites.key_management_modes.contains(&KeyManagementMode::TDLS))
        && *pmf == PmfMode::Optional {
        return Ok(EncryptionProtocol::WPA3Transition)
    }

    // WPA3-Enterprise
    if suites.key_management_modes.contains(&KeyManagementMode::DOT1X_SHA256)
        || suites.key_management_modes.contains(&KeyManagementMode::DOT1X_B_EAP_SHA256) {
        return if *pmf == PmfMode::Required {
            Ok(EncryptionProtocol::WPA3Enterprise)
        } else {
            Ok(EncryptionProtocol::Invalid)
        }
    }

    // WPA3-Personal
    if suites.key_management_modes.contains(&KeyManagementMode::SAE)
        || suites.key_management_modes.contains(&KeyManagementMode::SAE_FT)
        || suites.key_management_modes.contains(&KeyManagementMode::AP_PEER) {
        return if *pmf == PmfMode::Required {
            Ok(EncryptionProtocol::WPA3Personal)
        } else {
            Ok(EncryptionProtocol::Invalid)
        }
    }

    // WPA2-Enterprise
    if suites.key_management_modes.contains(&KeyManagementMode::DOT1X)
        || suites.key_management_modes.contains(&KeyManagementMode::DOT1X_FT) {
        return Ok(EncryptionProtocol::WPA2Enterprise)
    }

    // WPA2-Personal
    if suites.key_management_modes.contains(&KeyManagementMode::PSK)
        || suites.key_management_modes.contains(&KeyManagementMode::PSK_FT)
        || suites.key_management_modes.contains(&KeyManagementMode::PSK_SHA256)
        || suites.key_management_modes.contains(&KeyManagementMode::TDLS){
        return Ok(EncryptionProtocol::WPA2Personal)
    }

    bail!("Unknown WPA identifier for suite and PMF: {:?}, {:?}", suites, pmf);
}

pub fn decide_encryption_protocol(capabilities: &Dot11Capabilities,
                                  tagged_data: &mut TaggedParameterParserData) -> bool {
    // A network without security elements was marked as open. With the privacy bit set, it uses WEP.
    let open = tagged_data.security.len() == 1
        && tagged_data.security[0].protocols == vec![EncryptionProtocol::None];

    if capabilities.privacy && (open || tagged_data.security.is_empty()) {
        let beacon_protection = tagged_data.security.first().map(|open| open.beacon_protection).unwrap_or(false);

        tagged_data.security.clear();
        tagged_data.security.push(
            SecurityInformation {
                protocols: vec![EncryptionProtocol::WEP],
                suites: Option::None,
                pmf: PmfMode::Unavailable,
                operating_channel_validation: false,
                beacon_protection
            }
        )
    };

    false
}

#[cfg(test)]
mod tests {
    use sha2::{Digest, Sha256};

    use super::*;

    fn tagged(supported_rates: Option<Vec<u8>>, extended_supported_rates: Option<Vec<u8>>,
              ht_capabilities: Option<Vec<u8>>, extended_capabilities: Option<Vec<u8>>) -> TaggedParameters {
        TaggedParameters {
            ssid: Some("corp".to_string()),
            supported_rates: supported_rates.as_deref().map(parse_rates),
            extended_supported_rates: extended_supported_rates.as_deref().map(parse_rates),
            supported_rates_bytes: supported_rates,
            extended_supported_rates_bytes: extended_supported_rates,
            country_information: None,
            elements_at_usual_offset: true,
            pwnagotchi_data: None,
            channel_switch: None,
            current_frequency: None,
            ht_capabilities,
            vht_capabilities: None,
            he_capabilities: None,
            extended_capabilities
        }
    }

    #[test]
    fn reads_basic_and_other_rates() {
        assert_eq!(
            parse_rates(&[0x82, 0x84, 0x8b, 0x96, 0x0c, 0x12, 0x18, 0x24]),
            vec![1.0, 2.0, 5.5, 11.0, 6.0, 9.0, 12.0, 18.0]
        );
        assert_eq!(parse_rates(&[0x8c, 0x12, 0x98, 0x24, 0xb0, 0x48, 0x60, 0x6c]), vec![6.0, 9.0, 12.0, 18.0, 24.0, 36.0, 48.0, 54.0]);
        assert_eq!(parse_rates(&[0x30, 0x48, 0x60, 0x6c]), vec![24.0, 36.0, 48.0, 54.0]);
        assert_eq!(parse_rates(&[0xb0, 0xc8, 0xe0, 0xec]), vec![24.0, 36.0, 48.0, 54.0]);
        assert_eq!(parse_rates(&[0x0b, 0x8b]), vec![5.5, 5.5]);
        assert_eq!(parse_rates(&[]), Vec::<f32>::new());
    }

    #[test]
    fn membership_selectors_and_empty_values_are_no_rates() {
        assert_eq!(parse_rates(&[0x8c, 0xff, 0xfe, 0xfb, 0xfa]), vec![6.0]);
        assert_eq!(parse_rates(&[0x00, 0x80, 0x6c]), vec![54.0]);

        // Without the top bit, the same number is a rate.
        assert_eq!(parse_rates(&[0x7f, 0xf9]), vec![63.5, 60.5]);
    }

    // The node rebuilds fingerprints from reported parameters. It was run against this one.
    #[test]
    fn fingerprint_is_the_one_the_node_calculates() {
        let caps = parse_capabilities(&[0x11, 0x04]).unwrap();
        let tagged = tagged(
            Some(vec![0x82, 0x84, 0x8b, 0x96]),
            Some(vec![0x30, 0x48, 0x60, 0x6c]),
            Some([0xad, 0x01].repeat(13)),
            Some(vec![0x04, 0x00, 0x08, 0x00, 0x00, 0x00, 0x00, 0x40])
        );
        let tagged = TaggedParameters {
            vht_capabilities: Some(vec![0xb2, 0x01, 0x80, 0x33, 0xea, 0xff, 0x00, 0x00, 0xea, 0xff, 0x00, 0x00]),
            he_capabilities: Some(vec![0x23, 0x01, 0x02, 0x03]),
            ..tagged
        };

        let mut security = element_as_sent(
            48, &[1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f, 0xac, 2, 0x0c, 0x00]
        );
        security.extend(element_as_sent(244, &[0x20]));
        security.extend(element_as_sent(54, &[0xa1, 0xb2, 0x01]));

        // The node has a test with the same values and the same fingerprint: FingerprintParametersTest.
        assert_eq!(
            fingerprint_parameters(&caps, &tagged, true, &security).fingerprint(),
            "d429cd684ee5c20cd342fd1f074bbadd7decd15d54bc68ad6475e972e9dca051"
        );
    }

    #[test]
    fn bytes_that_move_to_the_next_parameter_change_the_fingerprint() {
        let caps = parse_capabilities(&[0x11, 0x04]).unwrap();

        let together = tagged(Some(vec![0x0c, 0x12]), Some(vec![]), None, None);
        let split = tagged(Some(vec![0x0c]), Some(vec![0x12]), None, None);
        let moved = tagged(Some(vec![0x0c, 0x12]), None, Some(vec![0xad]), None);
        let moved_on = tagged(Some(vec![0x0c, 0x12]), None, None, Some(vec![0xad]));

        let fingerprint = |tagged: &TaggedParameters| fingerprint_parameters(&caps, tagged, false, &[]).fingerprint();

        assert_ne!(fingerprint(&together), fingerprint(&split));
        assert_ne!(fingerprint(&moved), fingerprint(&moved_on));
        assert_eq!(fingerprint(&together), fingerprint(&tagged(Some(vec![0x0c, 0x12]), None, None, None)));
    }

    #[test]
    fn fingerprint_parameters_are_named_in_the_order_they_are_hashed() {
        let caps = parse_capabilities(&[0x11, 0x04]).unwrap();
        let tagged = tagged(Some(vec![0x82, 0x0c, 0xff]), None, Some(vec![0xad, 0x01]), Some(vec![0x04]));
        let parameters = fingerprint_parameters(&caps, &tagged, true, &[0x01, 0x00]);

        assert_eq!(parameters.values(), vec![
            ("infrastructure_type", &[1u8][..]),
            ("privacy", &[1][..]),
            ("short_preamble", &[0][..]),
            ("pbcc", &[0][..]),
            ("channel_agility", &[0][..]),
            ("short_slot_time", &[1][..]),
            ("dsss_ofdm", &[0][..]),
            ("supported_rates", &[0x82, 0x0c, 0xff][..]),
            ("extended_supported_rates", &[][..]),
            ("ht_capabilities", &[0xad, 0x01][..]),
            ("vht_capabilities", &[][..]),
            ("he_capabilities", &[][..]),
            ("extended_capabilities", &[0x04][..]),
            ("wps", &[1][..]),
            ("security", &[0x01, 0x00][..])
        ]);

        let hashed: Vec<u8> = parameters.values().iter()
            .flat_map(|(_, value)| [(value.len() as u32).to_le_bytes().to_vec(), value.to_vec()].concat())
            .collect();
        assert_eq!(parameters.size(), 16);
        assert_eq!(hashed.len(), 16 + 15 * 4);
        assert_eq!(
            parameters.fingerprint(),
            Sha256::digest(hashed).iter().map(|b| format!("{:02x}", b)).collect::<String>()
        );
    }

    #[test]
    fn empty_and_null_byte_ssids_are_hidden() {
        assert_eq!(read_ssid(&[]), None);
        assert_eq!(read_ssid(&[0, 0, 0, 0, 0]), None);
        assert_eq!(read_ssid(b"   "), None);
        assert_eq!(read_ssid(&[0, 0x20, 0]), None);
        assert_eq!(read_ssid(b"corp"), Some("corp".to_string()));
        assert_eq!(read_ssid(b" corp "), Some(" corp ".to_string()));
        assert_eq!(read_ssid(&[b'a', 0, b'b']), Some("a\0b".to_string()));
    }

    #[test]
    fn first_ssid_element_decides() {
        let rates = [1, 1, 0x82];
        let named = |name: &[u8]| [&[0, name.len() as u8], name].concat();

        assert_eq!(read_first_ssid(&named(b"corp")), Some("corp".to_string()));
        assert_eq!(read_first_ssid(&[named(b"corp"), rates.to_vec(), named(b"")].concat()), Some("corp".to_string()));
        assert_eq!(read_first_ssid(&[named(b"corp"), named(&[0, 0, 0, 0])].concat()), Some("corp".to_string()));
        assert_eq!(read_first_ssid(&[named(b"corp"), named(b"evil")].concat()), Some("corp".to_string()));
        assert_eq!(read_first_ssid(&[named(b""), named(b"corp")].concat()), None);
        assert_eq!(read_first_ssid(&[named(&[0, 0, 0, 0]), named(b"corp")].concat()), None);
        assert_eq!(read_first_ssid(&[rates.to_vec(), named(b"corp")].concat()), Some("corp".to_string()));
        assert_eq!(read_first_ssid(&rates), None);
        assert_eq!(read_first_ssid(&[]), None);
        assert_eq!(read_first_ssid(&[0]), None);
        assert_eq!(read_first_ssid(&[0, 4, b'c', b'o']), None);
        assert_eq!(read_first_ssid(&[1, 9, 0x82, 0, 4, b'c', b'o', b'r', b'p']), None);
        assert_eq!(read_first_ssid(&named(&[b'a'; 32])), Some("a".repeat(32)));
        assert_eq!(read_first_ssid(&named(&[b'a'; 33])), None);
        assert_eq!(read_first_ssid(&[named(&[b'a'; 200]), named(b"corp")].concat()), None);
    }

    #[test]
    fn reads_country_information_of_any_length() {
        let country = parse_country_information(&[b'U', b'S', 32, 1, 11, 30, 36, 4, 23, 0]).unwrap();
        assert_eq!(country.country_code, "US");
        assert_eq!(country.first_channel, 1);
        assert_eq!(country.channel_count, 11);
        assert_eq!(country.max_transmit_power, 30);

        assert!(parse_country_information(&[b'D', b'E', 73, 1, 13, 20]).is_ok());
        assert!(parse_country_information(&[b'D', b'E', 73, 1, 13]).is_err());
        assert!(parse_country_information(&[]).is_err());
    }

    #[test]
    fn reads_operating_channel_validation_from_rsn_capabilities() {
        assert!(parse_operating_channel_validation(&[0x8c, 0x40]));
        assert!(!parse_operating_channel_validation(&[0xcc, 0x00]));
        assert!(!parse_operating_channel_validation(&[0xff, 0xbf]));
        assert!(!parse_operating_channel_validation(&[0xff]));
    }

    #[test]
    fn rejects_truncated_rsn_elements() {
        assert!(parse_wpa_security(&[1, 0, 0x00, 0x0f, 0xac]).is_err());
        assert!(parse_wpa_security(&[1, 0, 0x00, 0x0f, 0xac, 4, 2, 0]).is_err());
        assert!(parse_wpa_security(&[1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f, 0xac]).is_err());
        assert!(parse_wpa_security(&[1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f, 0xac, 4, 1]).is_err());
        assert!(parse_wpa_security(&[1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f, 0xac, 4, 1, 0]).is_err());
        assert!(parse_wpa_security(&[1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f]).is_err());

        let suites = parse_wpa_security(&[1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f, 0xac, 4, 1, 0, 0x00, 0x0f, 0xac, 2])
            .unwrap();
        assert_eq!(suites.key_management_modes, vec![KeyManagementMode::PSK]);
    }

    #[test]
    fn rsn_without_key_management_is_no_known_protocol() {
        let suites = parse_wpa_security(&[1, 0, 0x00, 0x0f, 0xac, 4, 0, 0, 0, 0, 0, 0]).unwrap();
        assert!(decide_wpa_identifier(&suites, &PmfMode::Disabled).is_err());
    }

    #[test]
    fn reads_beacon_protection_from_extended_capabilities() {
        assert!(parse_beacon_protection(&Some(vec![0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x10])));
        assert!(!parse_beacon_protection(&Some(vec![0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xef])));
        assert!(!parse_beacon_protection(&Some(vec![0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff])));
        assert!(!parse_beacon_protection(&None));
    }
}
