#[cfg(test)]
pub fn test_advertisement() -> crate::wireless::bluetooth::bluetooth_device_advertisement::BluetoothDeviceAdvertisement {
    crate::wireless::bluetooth::bluetooth_device_advertisement::BluetoothDeviceAdvertisement {
        mac: "DE:AD:BE:EF:00:01".to_string(),
        name: None,
        rssi: Some(-60),
        alias: "DE-AD-BE-EF-00-01".to_string(),
        class: None,
        appearance: None,
        modalias: None,
        tx_power: None,
        manufacturer_data: None,
        uuids: None,
        service_data: None,
        device: "hci0".to_string(),
        transport: "le".to_string(),
        timestamp: chrono::Utc::now()
    }
}
