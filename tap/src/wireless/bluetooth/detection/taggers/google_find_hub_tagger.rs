use std::collections::HashMap;
use std::sync::Arc;
use crate::wireless::bluetooth::bluetooth_device_advertisement::BluetoothDeviceAdvertisement;
use crate::wireless::bluetooth::detection::device_tagger::TagValue;

pub const EDDYSTONE_SERVICE_UUID: &str = "0000feaa-0000-1000-8000-00805f9b34fb";

pub fn tag(advertisement: &Arc<BluetoothDeviceAdvertisement>)
    -> Option<(String, HashMap<String, TagValue>)> {

    let payload = advertisement.service_data.as_ref()?.get(EDDYSTONE_SERVICE_UUID)?;

    // Frame type, an ephemeral identifier of 20 or 32 bytes and an optional flags byte.
    if !matches!(payload.len(), 21 | 22 | 33 | 34) {
        return None
    }

    // Other frame types on this UUID are Eddystone beacons.
    let separated = match payload[0] {
        0x40 => false,
        0x41 => true,
        _ => return None
    };

    let mut parameters: HashMap<String, TagValue> = HashMap::new();
    parameters.insert("frame_type".to_string(), TagValue::Byte(payload[0]));
    parameters.insert("separated".to_string(), TagValue::Boolean(separated));

    let tag = match separated {
        true => "google_find_hub_separated",
        false => "google_find_hub"
    }.to_string();

    Some((tag, parameters))
}

#[cfg(test)]
mod tests {
    use std::collections::BTreeMap;
    use super::*;
    use crate::wireless::bluetooth::detection::taggers::tagger_utils::test_advertisement;

    fn advertisement(frame_type: u8, length: usize) -> Arc<BluetoothDeviceAdvertisement> {
        let mut payload = vec![0xAB; length];
        payload[0] = frame_type;

        let mut advertisement = test_advertisement();
        advertisement.service_data = Some(BTreeMap::from([(EDDYSTONE_SERVICE_UUID.to_string(), payload)]));
        Arc::new(advertisement)
    }

    #[test]
    fn frame_type_decides_the_tag() {
        for length in [21, 22, 33, 34] {
            let (tag_name, parameters) = tag(&advertisement(0x40, length)).unwrap();
            assert_eq!(tag_name, "google_find_hub");
            assert!(matches!(parameters["frame_type"], TagValue::Byte(0x40)));
            assert!(matches!(parameters["separated"], TagValue::Boolean(false)));

            let (tag_name, parameters) = tag(&advertisement(0x41, length)).unwrap();
            assert_eq!(tag_name, "google_find_hub_separated");
            assert!(matches!(parameters["frame_type"], TagValue::Byte(0x41)));
            assert!(matches!(parameters["separated"], TagValue::Boolean(true)));
        }
    }

    #[test]
    fn eddystone_beacons_are_not_tagged() {
        for frame_type in [0x00, 0x10, 0x20, 0x30, 0x42] {
            assert!(tag(&advertisement(frame_type, 21)).is_none());
        }
    }

    #[test]
    fn other_lengths_are_not_tagged() {
        for length in [1, 20, 23, 32, 35] {
            assert!(tag(&advertisement(0x40, length)).is_none());
        }

        assert!(tag(&Arc::new(test_advertisement())).is_none());
    }
}
