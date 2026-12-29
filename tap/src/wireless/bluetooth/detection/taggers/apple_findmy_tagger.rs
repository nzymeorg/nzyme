use std::collections::HashMap;
use std::sync::Arc;
use crate::wireless::bluetooth::bluetooth_device_advertisement::BluetoothDeviceAdvertisement;
use crate::wireless::bluetooth::detection::device_tagger::TagValue;
use crate::wireless::bluetooth::detection::taggers::apple_airpods_tagger::proximity_pairing;

pub const APPLE_COMPANY_ID: u16 = 76;
const FIND_MY_MESSAGE: u8 = 0x12;

pub fn tag(advertisement: &Arc<BluetoothDeviceAdvertisement>)
    -> Option<(String, HashMap<String, TagValue>)> {
    let payload = advertisement.manufacturer_data.as_ref()?.get(&APPLE_COMPANY_ID)?;

    if payload.len() < 3 {
        return None
    }

    let is_paired = payload[0] == FIND_MY_MESSAGE;

    // An AirTag that waits for setup sends the message that AirPods send, with its own product ID.
    if !is_paired && !proximity_pairing(payload).is_some_and(|message| message.is_airtag_setup()) {
        return None
    }

    let mut parameters: HashMap<String, TagValue> = HashMap::new();

    let (battery_level, battery_level_string) = status_to_battery_state_description(
        (payload[2] & 0xF0) >> 4
    );

    // Type and paired are reliable but all others are not. We are not reporting those yet.
    parameters.insert("of_type".to_string(), TagValue::Byte(payload[0]));
    parameters.insert("status".to_string(), TagValue::Byte(payload[2]));
    parameters.insert("paired".to_string(), TagValue::Boolean(is_paired));
    parameters.insert("device_type".to_string(), TagValue::Byte(payload[2] & 0x0F));
    parameters.insert("battery_level".to_string(), TagValue::Byte(battery_level));
    parameters.insert("battery_level_string".to_string(),
                      TagValue::Text(battery_level_string.to_string()));

    let tag = match is_paired  {
        true => "apple_find_my_paired",
        false => "apple_find_my_unpaired"
    }.to_string();

    Some((tag, parameters))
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

    #[test]
    fn apple_data_is_found_next_to_other_companies() {
        let mut advertisement = test_advertisement();
        advertisement.manufacturer_data = Some(BTreeMap::from([
            (6, vec![0x01, 0x09, 0x20]),
            (APPLE_COMPANY_ID, vec![0x12, 0x19, 0x20])
        ]));

        let (tag, parameters) = tag(&Arc::new(advertisement)).unwrap();

        assert_eq!(tag, "apple_find_my_paired");
        assert!(matches!(parameters["paired"], TagValue::Boolean(true)));
    }

    #[test]
    fn airtag_that_waits_for_setup_is_unpaired() {
        let mut payload = vec![0x07, 0x19, 0x05, 0x00, 0x55];
        payload.extend([0u8; 22]);

        let mut advertisement = test_advertisement();
        advertisement.manufacturer_data = Some(BTreeMap::from([(APPLE_COMPANY_ID, payload)]));

        let (tag, parameters) = tag(&Arc::new(advertisement)).unwrap();

        assert_eq!(tag, "apple_find_my_unpaired");
        assert!(matches!(parameters["paired"], TagValue::Boolean(false)));
    }

    #[test]
    fn airpods_are_no_find_my_device() {
        let mut payload = vec![0x07, 0x19, 0x01, 0x27, 0x20];
        payload.extend([0u8; 22]);

        let mut advertisement = test_advertisement();
        advertisement.manufacturer_data = Some(BTreeMap::from([(APPLE_COMPANY_ID, payload)]));

        assert!(tag(&Arc::new(advertisement)).is_none());
    }

    #[test]
    fn address_does_not_decide() {
        // Find My accessories use static random addresses, of which any of the lower bits can be set.
        for mac in ["D4:1E:C9:7D:A4:ED", "CC:15:29:D3:FF:74", "EF:D5:3F:69:B0:8F"] {
            let mut advertisement = test_advertisement();
            advertisement.mac = mac.to_string();
            advertisement.manufacturer_data = Some(BTreeMap::from([(APPLE_COMPANY_ID, vec![0x12, 0x02, 0x00, 0x03])]));

            assert_eq!(tag(&Arc::new(advertisement)).unwrap().0, "apple_find_my_paired", "{}", mac);
        }
    }

    #[test]
    fn other_companies_are_not_tagged() {
        let mut advertisement = test_advertisement();
        advertisement.manufacturer_data = Some(BTreeMap::from([(6, vec![0x12, 0x19, 0x20])]));

        assert!(tag(&Arc::new(advertisement)).is_none());
        assert!(tag(&Arc::new(test_advertisement())).is_none());
    }
}
