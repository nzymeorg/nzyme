use std::collections::{BTreeMap, HashMap};
use std::sync::MutexGuard;
use base64::Engine;
use chrono::{DateTime, Utc};
use serde::{Serialize, Serializer};
use crate::wireless::bluetooth::detection::device_tagger::TagValue;
use crate::wireless::bluetooth::tables::bluetooth_device::BluetoothDevice;

#[derive(Serialize)]
pub struct BluetoothDevicesReport {
    pub devices: Vec<BluetoothDeviceReport>
}

#[derive(Serialize)]
pub struct BluetoothDeviceReport {
    pub mac: String,
    pub name: Option<String>,
    pub rssi: Option<i16>,
    pub alias: String,
    pub class: Option<u32>,
    pub appearance: Option<u32>,
    pub modalias: Option<String>,
    pub tx_power: Option<i16>,
    pub manufacturer_data: Option<BTreeMap<u16, String>>, // Base64
    pub uuids: Option<Vec<String>>,
    pub service_data: Option<BTreeMap<String, String>>, // Base64
    pub device: String,
    pub transport: String,
    pub tags: Option<HashMap<String, HashMap<String, TagValue>>>,
    pub last_seen: DateTime<Utc>
}

impl Serialize for TagValue {
    fn serialize<S>(&self, serializer: S) -> Result<S::Ok, S::Error>
    where
        S: Serializer,
    {
        match *self {
            TagValue::Byte(ref v) => serializer.serialize_u8(*v),
            TagValue::Text(ref v) => serializer.serialize_str(v),
            TagValue::Boolean(ref v) => serializer.serialize_bool(*v),
        }
    }
}

fn encode_values<K: Ord + Clone>(data: &BTreeMap<K, Vec<u8>>) -> BTreeMap<K, String> {
    data.iter()
        .map(|(key, bytes)| (key.clone(), base64::engine::general_purpose::STANDARD.encode(bytes)))
        .collect()
}

pub fn generate_report(d: &MutexGuard<HashMap<String, BluetoothDevice>>) -> BluetoothDevicesReport {
    let mut devices: Vec<BluetoothDeviceReport> = Vec::new();

    for device in d.values() {
        devices.push(BluetoothDeviceReport {
            mac: device.mac.clone(),
            name: device.name.clone(),
            rssi: device.rssi,
            alias: device.alias.clone(),
            class: device.class,
            appearance: device.appearance,
            modalias: device.modalias.clone(),
            tx_power: device.tx_power,
            manufacturer_data: device.manufacturer_data.as_ref().map(encode_values),
            uuids: device.uuids.clone(),
            service_data: device.service_data.as_ref().map(encode_values),
            device: device.device.clone(),
            tags: device.tags.clone(),
            transport: device.transport.clone(),
            last_seen: device.last_seen,
        })
    }

    BluetoothDevicesReport { devices }
}

#[cfg(test)]
mod tests {
    use std::sync::Mutex;
    use super::*;

    #[test]
    fn data_is_reported_as_base64_by_key() {
        let device = BluetoothDevice {
            mac: "DE:AD:BE:EF:00:01".to_string(),
            name: None,
            rssi: Some(-60),
            alias: "DE-AD-BE-EF-00-01".to_string(),
            class: None,
            appearance: None,
            modalias: None,
            tx_power: None,
            manufacturer_data: Some(BTreeMap::from([(76, vec![0x12, 0x19, 0x20]), (6, vec![0x01])])),
            uuids: None,
            service_data: Some(BTreeMap::from([
                ("0000fcb2-0000-1000-8000-00805f9b34fb".to_string(), vec![0x01, 0x01, 0x10, 0x01]),
                ("0000fe2c-0000-1000-8000-00805f9b34fb".to_string(), vec![])
            ])),
            device: "hci0".to_string(),
            transport: "le".to_string(),
            tags: None,
            last_seen: Utc::now()
        };

        let devices = Mutex::new(HashMap::from([(device.mac.clone(), device)]));
        let report = serde_json::to_value(generate_report(&devices.lock().unwrap())).unwrap();

        assert_eq!(report["devices"][0]["manufacturer_data"], serde_json::json!({"6": "AQ==", "76": "Ehkg"}));
        assert_eq!(report["devices"][0]["service_data"], serde_json::json!({
            "0000fcb2-0000-1000-8000-00805f9b34fb": "AQEQAQ==",
            "0000fe2c-0000-1000-8000-00805f9b34fb": ""
        }));
        assert!(report["devices"][0].get("company_id").is_none());
    }
}
