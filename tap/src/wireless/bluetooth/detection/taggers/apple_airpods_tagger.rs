use std::collections::HashMap;
use std::sync::Arc;
use crate::wireless::bluetooth::bluetooth_device_advertisement::BluetoothDeviceAdvertisement;
use crate::wireless::bluetooth::detection::device_tagger::TagValue;
use crate::wireless::bluetooth::detection::taggers::apple_findmy_tagger::APPLE_COMPANY_ID;

const PROXIMITY_PAIRING_MESSAGE: u8 = 0x07;
const PROXIMITY_PAIRING_LENGTH: usize = 25;

const STATE_AIRTAG_SETUP: u8 = 0x05;
const STATE_PAIRING_MODE: u8 = 0x07;

enum Brand {
    AirPods,
    Beats,
    Unknown
}

pub struct ProximityPairing {
    pub state: u8,
    pub product_id: u16
}

impl ProximityPairing {
    pub fn is_airtag_setup(&self) -> bool {
        self.state == STATE_AIRTAG_SETUP || matches!(self.product_id, 0x5500 | 0x3000)
    }
}

pub fn tag(advertisement: &Arc<BluetoothDeviceAdvertisement>)
    -> Option<(String, HashMap<String, TagValue>)> {

    let payload = advertisement.manufacturer_data.as_ref()?.get(&APPLE_COMPANY_ID)?;
    let message = proximity_pairing(payload)?;

    // All headphones have a product ID of 0x20xx. An AirTag sends the same message while it waits for setup.
    if message.is_airtag_setup() || message.product_id >> 8 != 0x20 {
        return None
    }

    let pairing_mode = message.state == STATE_PAIRING_MODE;
    let (brand, model) = model(message.product_id);

    let mut parameters: HashMap<String, TagValue> = HashMap::new();
    parameters.insert("state".to_string(), TagValue::Byte(message.state));
    parameters.insert("product_id".to_string(), TagValue::Text(format!("0x{:04X}", message.product_id)));
    parameters.insert("model".to_string(), TagValue::Text(model.to_string()));
    parameters.insert("pairing_mode".to_string(), TagValue::Boolean(pairing_mode));

    let tag = match (brand, pairing_mode) {
        (Brand::AirPods, false) => "apple_airpods",
        (Brand::AirPods, true) => "apple_airpods_pairing_mode",
        (Brand::Beats, false) => "apple_beats",
        (Brand::Beats, true) => "apple_beats_pairing_mode",
        (Brand::Unknown, false) => "apple_headphones",
        (Brand::Unknown, true) => "apple_headphones_pairing_mode"
    }.to_string();

    Some((tag, parameters))
}

pub fn proximity_pairing(payload: &[u8]) -> Option<ProximityPairing> {
    let message = continuity_message(payload, PROXIMITY_PAIRING_MESSAGE)?;

    if message.len() != PROXIMITY_PAIRING_LENGTH {
        return None
    }

    Some(ProximityPairing {
        state: message[0],
        product_id: u16::from_le_bytes([message[1], message[2]])
    })
}

// Apple manufacturer data is a list of messages, each with a type and a length byte in front.
fn continuity_message(payload: &[u8], message_type: u8) -> Option<&[u8]> {
    let mut remaining = payload;

    while remaining.len() >= 2 {
        let end = 2 + remaining[1] as usize;
        let message = remaining.get(2..end)?;

        if remaining[0] == message_type {
            return Some(message)
        }

        remaining = &remaining[end..];
    }

    None
}

fn model(product_id: u16) -> (Brand, &'static str) {
    match product_id {
        0x2002 => (Brand::AirPods, "AirPods (1st generation)"),
        0x200F => (Brand::AirPods, "AirPods (2nd generation)"),
        0x2013 => (Brand::AirPods, "AirPods (3rd generation)"),
        0x2019 => (Brand::AirPods, "AirPods 4"),
        0x201B => (Brand::AirPods, "AirPods 4 (ANC)"),
        0x200E => (Brand::AirPods, "AirPods Pro"),
        0x2014 => (Brand::AirPods, "AirPods Pro 2"),
        0x2024 => (Brand::AirPods, "AirPods Pro 2 (USB-C)"),
        0x2027 => (Brand::AirPods, "AirPods Pro 3"),
        0x200A => (Brand::AirPods, "AirPods Max"),
        0x201F | 0x202D => (Brand::AirPods, "AirPods Max (USB-C)"),
        0x2003 => (Brand::Beats, "Powerbeats3"),
        0x2005 => (Brand::Beats, "BeatsX"),
        0x2006 => (Brand::Beats, "Beats Solo3"),
        0x2009 => (Brand::Beats, "Beats Studio3"),
        0x200B => (Brand::Beats, "Powerbeats Pro"),
        0x200C => (Brand::Beats, "Beats Solo Pro"),
        0x2010 => (Brand::Beats, "Beats Flex"),
        0x2011 => (Brand::Beats, "Beats Studio Buds"),
        0x2012 => (Brand::Beats, "Beats Fit Pro"),
        0x2016 => (Brand::Beats, "Beats Studio Buds+"),
        0x2017 => (Brand::Beats, "Beats Studio Pro"),
        _ => (Brand::Unknown, "Unknown")
    }
}

#[cfg(test)]
mod tests {
    use std::collections::BTreeMap;
    use super::*;
    use crate::wireless::bluetooth::detection::taggers::tagger_utils::test_advertisement;

    // Recorded from AirPods Max, from AirPods Pro 3 in their open case and from the same AirPods Pro 3 in
    // pairing mode. The encrypted part is zeroed.
    const AIRPODS_MAX: &str = "0719010a20020580020f4000000000000000000000000000000000";
    const AIRPODS_PRO_3: &str = "071901272055aab931000400000000000000000000000000000000";
    const AIRPODS_PRO_3_PAIRING: &str = "071907272035e4e462728500000000000000000000000000000000";

    fn bytes(hex: &str) -> Vec<u8> {
        (0..hex.len()).step_by(2).map(|i| u8::from_str_radix(&hex[i..i + 2], 16).unwrap()).collect()
    }

    fn advertisement(payload: Vec<u8>) -> Arc<BluetoothDeviceAdvertisement> {
        let mut advertisement = test_advertisement();
        advertisement.manufacturer_data = Some(BTreeMap::from([(APPLE_COMPANY_ID, payload)]));
        Arc::new(advertisement)
    }

    fn text(value: &TagValue) -> &str {
        match value {
            TagValue::Text(text) => text,
            _ => panic!("no text")
        }
    }

    #[test]
    fn recorded_airpods_are_tagged_with_their_model() {
        let (tag_name, parameters) = tag(&advertisement(bytes(AIRPODS_MAX))).unwrap();
        assert_eq!(tag_name, "apple_airpods");
        assert_eq!(text(&parameters["model"]), "AirPods Max");
        assert_eq!(text(&parameters["product_id"]), "0x200A");
        assert!(matches!(parameters["pairing_mode"], TagValue::Boolean(false)));

        let (tag_name, parameters) = tag(&advertisement(bytes(AIRPODS_PRO_3))).unwrap();
        assert_eq!(tag_name, "apple_airpods");
        assert_eq!(text(&parameters["model"]), "AirPods Pro 3");
    }

    #[test]
    fn pairing_mode_is_its_own_tag() {
        let (tag_name, parameters) = tag(&advertisement(bytes(AIRPODS_PRO_3_PAIRING))).unwrap();
        assert_eq!(tag_name, "apple_airpods_pairing_mode");
        assert_eq!(text(&parameters["model"]), "AirPods Pro 3");
        assert!(matches!(parameters["pairing_mode"], TagValue::Boolean(true)));
    }

    #[test]
    fn beats_are_tagged_as_beats() {
        let mut payload = bytes(AIRPODS_PRO_3);
        payload[3] = 0x12;

        let (tag_name, parameters) = tag(&advertisement(payload.clone())).unwrap();
        assert_eq!(tag_name, "apple_beats");
        assert_eq!(text(&parameters["model"]), "Beats Fit Pro");

        payload[2] = 0x07;
        assert_eq!(tag(&advertisement(payload)).unwrap().0, "apple_beats_pairing_mode");
    }

    #[test]
    fn unknown_models_are_neither_airpods_nor_beats() {
        let mut payload = bytes(AIRPODS_PRO_3);
        payload[3] = 0x99;

        let (tag_name, parameters) = tag(&advertisement(payload.clone())).unwrap();
        assert_eq!(tag_name, "apple_headphones");
        assert_eq!(text(&parameters["model"]), "Unknown");
        assert_eq!(text(&parameters["product_id"]), "0x2099");

        payload[2] = 0x07;
        assert_eq!(tag(&advertisement(payload)).unwrap().0, "apple_headphones_pairing_mode");
    }

    #[test]
    fn every_known_model_has_a_brand() {
        for product_id in 0x2000..=0x20FFu16 {
            let mut payload = bytes(AIRPODS_PRO_3);
            payload[3] = product_id as u8;

            let (tag_name, parameters) = tag(&advertisement(payload)).unwrap();
            let model = text(&parameters["model"]);

            match tag_name.as_str() {
                "apple_airpods" => assert!(model.starts_with("AirPods"), "{}", model),
                "apple_beats" => assert!(model.contains("beats") || model.contains("Beats"), "{}", model),
                "apple_headphones" => assert_eq!(model, "Unknown"),
                other => panic!("{}", other)
            }
        }
    }

    #[test]
    fn message_is_found_behind_other_messages() {
        let mut payload = vec![0x12, 0x02, 0x6e, 0x03];
        payload.extend(bytes(AIRPODS_MAX));

        assert_eq!(tag(&advertisement(payload)).unwrap().0, "apple_airpods");
    }

    #[test]
    fn airtags_that_wait_for_setup_are_no_airpods() {
        let mut payload = bytes(AIRPODS_PRO_3);
        payload[2] = 0x05;
        payload[3] = 0x00;
        payload[4] = 0x55;
        assert!(tag(&advertisement(payload.clone())).is_none());
        assert!(proximity_pairing(&payload).unwrap().is_airtag_setup());

        payload[2] = 0x01;
        assert!(tag(&advertisement(payload)).is_none());
    }

    #[test]
    fn other_messages_are_not_tagged() {
        // The message of 17 bytes that some Find My accessories send has no model.
        assert!(tag(&advertisement(bytes("07110600000000000000000000000000000000"))).is_none());
        assert!(tag(&advertisement(bytes("12026e0307110600000000000000000000000000000000"))).is_none());
        assert!(tag(&advertisement(bytes("12021403"))).is_none());
        assert!(tag(&advertisement(bytes("071901474c"))).is_none());

        let mut other_product = bytes(AIRPODS_PRO_3);
        other_product[4] = 0x21;
        assert!(tag(&advertisement(other_product)).is_none());
    }

    #[test]
    fn broken_messages_are_not_tagged() {
        let recorded = bytes(AIRPODS_MAX);

        for length in 0..recorded.len() {
            assert!(tag(&advertisement(recorded[..length].to_vec())).is_none(), "{}", length);
        }

        for claimed in [0x00, 0x18, 0x1a, 0xff] {
            let mut payload = recorded.clone();
            payload[1] = claimed;
            assert!(tag(&advertisement(payload)).is_none(), "{}", claimed);
        }

        assert!(tag(&advertisement(vec![0x10, 0xff])).is_none());
        assert!(tag(&advertisement(vec![0x10, 0x00, 0x10, 0x00, 0x07])).is_none());
        assert!(tag(&Arc::new(test_advertisement())).is_none());
    }
}
