use std::collections::HashMap;
use std::sync::Arc;
use crate::wireless::bluetooth::bluetooth_device_advertisement::BluetoothDeviceAdvertisement;
use crate::wireless::bluetooth::detection::device_tagger::TagValue;

pub const LOCATION_ENABLED_SERVICE_UUID: &str = "0000fcb2-0000-1000-8000-00805f9b34fb";

pub fn tag(advertisement: &Arc<BluetoothDeviceAdvertisement>)
    -> Option<(String, HashMap<String, TagValue>)> {

    let payload = advertisement.service_data.as_ref()?.get(LOCATION_ENABLED_SERVICE_UUID)?;

    // Network ID, then a byte with the near-owner bit. Vendor data may follow.
    if payload.len() < 2 {
        return None
    }

    let near_owner = payload[1] & 0x01 == 0x01;

    let mut parameters: HashMap<String, TagValue> = HashMap::new();
    parameters.insert("network_id".to_string(), TagValue::Byte(payload[0]));
    parameters.insert("near_owner".to_string(), TagValue::Boolean(near_owner));

    let tag = match near_owner {
        true => "location_tracker_near_owner",
        false => "location_tracker_separated"
    }.to_string();

    Some((tag, parameters))
}

#[cfg(test)]
mod tests {
    use std::collections::BTreeMap;
    use super::*;
    use crate::wireless::bluetooth::detection::taggers::tagger_utils::test_advertisement;

    fn advertisement(uuid: &str, payload: &[u8]) -> Arc<BluetoothDeviceAdvertisement> {
        let mut advertisement = test_advertisement();
        advertisement.service_data = Some(BTreeMap::from([(uuid.to_string(), payload.to_vec())]));
        Arc::new(advertisement)
    }

    #[test]
    fn near_owner_bit_decides_the_tag() {
        let (tag, parameters) = tag(&advertisement(LOCATION_ENABLED_SERVICE_UUID, &[0x01, 0x01, 0x10, 0x01])).unwrap();
        assert_eq!(tag, "location_tracker_near_owner");
        assert!(matches!(parameters["network_id"], TagValue::Byte(0x01)));
        assert!(matches!(parameters["near_owner"], TagValue::Boolean(true)));

        let (tag, parameters) = tag_of(&[0x02, 0x00]);
        assert_eq!(tag, "location_tracker_separated");
        assert!(matches!(parameters["network_id"], TagValue::Byte(0x02)));
        assert!(matches!(parameters["near_owner"], TagValue::Boolean(false)));
    }

    #[test]
    fn reserved_bits_do_not_change_the_state() {
        assert_eq!(tag_of(&[0x01, 0xFE]).0, "location_tracker_separated");
        assert_eq!(tag_of(&[0x01, 0xFF]).0, "location_tracker_near_owner");
    }

    #[test]
    fn short_payloads_and_other_services_are_not_tagged() {
        assert!(tag(&advertisement(LOCATION_ENABLED_SERVICE_UUID, &[])).is_none());
        assert!(tag(&advertisement(LOCATION_ENABLED_SERVICE_UUID, &[0x01])).is_none());
        assert!(tag(&advertisement("0000feaa-0000-1000-8000-00805f9b34fb", &[0x01, 0x01])).is_none());
        assert!(tag(&Arc::new(test_advertisement())).is_none());
    }

    fn tag_of(payload: &[u8]) -> (String, HashMap<String, TagValue>) {
        tag(&advertisement(LOCATION_ENABLED_SERVICE_UUID, payload)).unwrap()
    }
}
