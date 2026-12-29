pub fn continuity_message(payload: &[u8], wanted_type: u8) -> Option<&[u8]> {
    let mut remaining = payload;

    while remaining.len() >= 2 {
        let (message_type, length) = (remaining[0], remaining[1] as usize);
        let message = remaining.get(2..2 + length)?;

        if message_type == wanted_type {
            return Some(message)
        }

        remaining = &remaining[2 + length..];
    }

    None
}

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
