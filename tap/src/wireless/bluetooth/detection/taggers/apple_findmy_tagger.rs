use std::collections::HashMap;
use std::sync::Arc;
use crate::wireless::bluetooth::bluetooth_device_advertisement::BluetoothDeviceAdvertisement;
use crate::wireless::bluetooth::detection::device_tagger::TagValue;
use crate::wireless::bluetooth::detection::taggers::apple_airpods_tagger::proximity_pairing;
use crate::wireless::bluetooth::detection::taggers::tagger_utils::continuity_message;

pub const APPLE_COMPANY_ID: u16 = 76;

const FIND_MY_MESSAGE: u8 = 0x12;
const PROXIMITY_PAIRING_MESSAGE: u8 = 0x07;

const NEAR_OWNER_LENGTH: usize = 2;
const SEPARATED_LENGTH: usize = 25;

pub fn tag(advertisement: &Arc<BluetoothDeviceAdvertisement>)
    -> Option<(String, HashMap<String, TagValue>)> {
    let payload = advertisement.manufacturer_data.as_ref()?.get(&APPLE_COMPANY_ID)?;

    let (tag, message_type, status) = match continuity_message(payload, FIND_MY_MESSAGE) {
        Some(message) if message.len() == NEAR_OWNER_LENGTH =>
            ("apple_find_my_near_owner", FIND_MY_MESSAGE, message[0]),
        Some(message) if message.len() == SEPARATED_LENGTH =>
            ("apple_find_my_separated", FIND_MY_MESSAGE, message[0]),
        Some(_) => return None,
        None => {
            let message = proximity_pairing(payload).filter(|message| message.is_airtag_setup())?;
            ("apple_find_my_unpaired", PROXIMITY_PAIRING_MESSAGE, message.state)
        }
    };

    let mut parameters: HashMap<String, TagValue> = HashMap::new();

    let (battery_level, battery_level_string) = status_to_battery_state_description(
        (status & 0xF0) >> 4
    );

    // Type and paired are reliable but all others are not. We are not reporting those yet.
    parameters.insert("of_type".to_string(), TagValue::Byte(message_type));
    parameters.insert("status".to_string(), TagValue::Byte(status));
    parameters.insert("paired".to_string(), TagValue::Boolean(message_type == FIND_MY_MESSAGE));
    parameters.insert("device_type".to_string(), TagValue::Byte(status & 0x0F));
    parameters.insert("battery_level".to_string(), TagValue::Byte(battery_level));
    parameters.insert("battery_level_string".to_string(),
                      TagValue::Text(battery_level_string.to_string()));

    Some((tag.to_string(), parameters))
}

fn status_to_battery_state_description(state: u8) -> (u8, &'static str) {
    match state {
        1 => (90, "Fully Charged"),
        2 => (80, "Very High"),
        3 => (70, "High"),
        4 => (60, "Above Medium"),
        5 => (50, "Medium"),
        6 => (40, "Below Medium"),
        7 => (30, "Low"),
        8 => (20, "Very Low"),
        9 => (10, "Critically Low"),
        0 => (1, "Almost Empty"),
        _ => (0, "Unknown"),
    }
}

#[cfg(test)]
mod tests {
    use std::collections::BTreeMap;
    use super::*;
    use crate::wireless::bluetooth::detection::taggers::tagger_utils::test_advertisement;

    fn advertisement(payload: Vec<u8>) -> Arc<BluetoothDeviceAdvertisement> {
        let mut advertisement = test_advertisement();
        advertisement.manufacturer_data = Some(BTreeMap::from([(APPLE_COMPANY_ID, payload)]));
        Arc::new(advertisement)
    }

    fn message(message_type: u8, length: u8, first: &[u8]) -> Vec<u8> {
        let mut payload = vec![message_type, length];
        payload.extend(first);
        payload.resize(2 + length as usize, 0);
        payload
    }

    #[test]
    fn short_message_is_near_owner() {
        let (tag, parameters) = tag(&advertisement(vec![0x12, 0x02, 0x54, 0x00])).unwrap();

        assert_eq!(tag, "apple_find_my_near_owner");
        assert!(matches!(parameters["paired"], TagValue::Boolean(true)));
        assert!(matches!(parameters["status"], TagValue::Byte(0x54)));
    }

    #[test]
    fn near_owner_is_found_in_front_of_other_messages() {
        let mut payload = vec![0x12, 0x02, 0x6e, 0x03];
        payload.extend(message(0x07, 0x11, &[0x06]));

        assert_eq!(tag(&advertisement(payload)).unwrap().0, "apple_find_my_near_owner");
    }

    #[test]
    fn long_message_is_separated() {
        let (tag, parameters) = tag(&advertisement(message(0x12, 0x19, &[0x10]))).unwrap();

        assert_eq!(tag, "apple_find_my_separated");
        assert!(matches!(parameters["paired"], TagValue::Boolean(true)));
    }

    #[test]
    fn other_lengths_are_not_tagged() {
        for length in [0x00, 0x01, 0x03, 0x18, 0x1a] {
            assert!(tag(&advertisement(message(0x12, length, &[]))).is_none(), "{}", length);
        }

        assert!(tag(&advertisement(vec![0x12, 0x19, 0x20])).is_none());
        assert!(tag(&advertisement(vec![0x12, 0x02, 0x20])).is_none());
        assert!(tag(&advertisement(vec![0x12])).is_none());
        assert!(tag(&advertisement(vec![])).is_none());
    }

    #[test]
    fn airtag_that_waits_for_setup_is_unpaired() {
        let (tag, parameters) = tag(&advertisement(message(0x07, 0x19, &[0x05, 0x00, 0x55]))).unwrap();

        assert_eq!(tag, "apple_find_my_unpaired");
        assert!(matches!(parameters["paired"], TagValue::Boolean(false)));
    }

    #[test]
    fn airpods_are_no_find_my_device() {
        assert!(tag(&advertisement(message(0x07, 0x19, &[0x01, 0x27, 0x20]))).is_none());
    }

    #[test]
    fn address_does_not_decide() {
        for mac in ["D4:1E:C9:7D:A4:ED", "CC:15:29:D3:FF:74", "EF:D5:3F:69:B0:8F"] {
            let mut advertisement = test_advertisement();
            advertisement.mac = mac.to_string();
            advertisement.manufacturer_data = Some(BTreeMap::from([(APPLE_COMPANY_ID, vec![0x12, 0x02, 0x00, 0x03])]));

            assert_eq!(tag(&Arc::new(advertisement)).unwrap().0, "apple_find_my_near_owner", "{}", mac);
        }
    }

    #[test]
    fn apple_data_is_found_next_to_other_companies() {
        let mut advertisement = test_advertisement();
        advertisement.manufacturer_data = Some(BTreeMap::from([
            (6, vec![0x01, 0x09, 0x20]),
            (APPLE_COMPANY_ID, message(0x12, 0x19, &[0x20]))
        ]));

        assert_eq!(tag(&Arc::new(advertisement)).unwrap().0, "apple_find_my_separated");
    }

    #[test]
    fn other_companies_are_not_tagged() {
        let mut advertisement = test_advertisement();
        advertisement.manufacturer_data = Some(BTreeMap::from([(6, vec![0x12, 0x02, 0x20, 0x00])]));

        assert!(tag(&Arc::new(advertisement)).is_none());
        assert!(tag(&Arc::new(test_advertisement())).is_none());
    }
}
