use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use log::{error};
use crate::wireless::bluetooth::bluetooth_device_advertisement::BluetoothDeviceAdvertisement;
use crate::wireless::bluetooth::detection::device_tagger::tag_device_advertisement;
use crate::wireless::bluetooth::tables::bluetooth_device::BluetoothDevice;
use crate::link::report_queue::ReportQueue;
use crate::link::reports::bluetooth_devices_report;
use crate::metrics::Metrics;

pub struct BluetoothTable {
    metrics: Arc<Mutex<Metrics>>,
    reports: Arc<ReportQueue>,
    devices: Mutex<HashMap<String, BluetoothDevice>>
}

impl BluetoothTable {

    pub fn new(reports: Arc<ReportQueue>, metrics: Arc<Mutex<Metrics>>) -> Self {
        Self {
            metrics,
            reports,
            devices: Mutex::new(HashMap::new())
        }
    }

    pub fn register_device_advertisement(&self, advertisement: Arc<BluetoothDeviceAdvertisement>) {
        if advertisement.rssi.is_none() {
            return
        }

        let tags = tag_device_advertisement(&advertisement);

        let device = BluetoothDevice {
            mac: advertisement.mac.clone(),
            name: advertisement.name.clone(),
            rssi: advertisement.rssi,
            alias: advertisement.alias.clone(),
            class: advertisement.class,
            appearance: advertisement.appearance,
            modalias: advertisement.modalias.clone(),
            tx_power: advertisement.tx_power.clone(),
            manufacturer_data: advertisement.manufacturer_data.clone(),
            uuids: advertisement.uuids.clone(),
            service_data: advertisement.service_data.clone(),
            device: advertisement.device.clone(),
            transport: advertisement.transport.clone(),
            last_seen: advertisement.timestamp,
            tags
        };

        match self.devices.lock() {
            Ok(mut devices) => {
                devices.insert(advertisement.mac.clone(), device);
            },
            Err(e) => error!("Could not acquire bluetooth table mutex: {}", e)
        }
    }

    pub fn process_report(&self) {
        match self.devices.lock() {
            Ok(mut devices) => {
                // Generate JSON.
                let report = match serde_json::to_string(
                    &bluetooth_devices_report::generate_report(&devices)) {

                    Ok(report) => report,
                    Err(e) => {
                        error!("Could not serialize Bluetooth devices report: {}", e);
                        return;
                    }
                };

                // Send report.
                self.reports.submit("bluetooth/devices", report);

                // Clean up.
                devices.clear();
            },
            Err(e) => error!("Could not acquire Bluetooth table lock for report generation {}", e)
        }
    }

    pub fn calculate_metrics(&self) {
        let devices_size: i128 = match self.devices.lock() {
            Ok(devices) => devices.len() as i128,
            Err(e) => {
                error!("Could not acquire mutex to calculate Bluetooth device table size: {}", e);

                -1
            }
        };

        match self.metrics.lock() {
            Ok(mut metrics) => {
                metrics.set_gauge("tables.bluetooth.devices.size", devices_size);
            },
            Err(e) => error!("Could not acquire metrics mutex: {}", e)
        }
    }

}

#[cfg(test)]
mod tests {
    use std::collections::BTreeMap;
    use chrono::Duration;
    use nzyme_tap_journal::JournalConfig;
    use super::*;
    use crate::link::report_queue::core::Outgoing;
    use crate::link::report_queue::transport::{SendResult, Transport};
    use crate::log_monitor::LogMonitor;
    use crate::telemetry::EventLog;
    use crate::wireless::bluetooth::detection::taggers::location_tracker_tagger::LOCATION_ENABLED_SERVICE_UUID;

    struct NoTransport;
    impl Transport for NoTransport {
        fn send(&self, _: &Outgoing) -> SendResult { unimplemented!() }
    }

    fn advertisement(payload: &[u8], seconds: i64) -> Arc<BluetoothDeviceAdvertisement> {
        Arc::new(BluetoothDeviceAdvertisement {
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
            service_data: Some(BTreeMap::from([(LOCATION_ENABLED_SERVICE_UUID.to_string(), payload.to_vec())])),
            device: "hci0".to_string(),
            transport: "le".to_string(),
            timestamp: chrono::Utc::now() + Duration::seconds(seconds)
        })
    }

    #[test]
    fn newest_advertisement_of_a_report_interval_is_reported() {
        let metrics = Arc::new(Mutex::new(Metrics::new(Arc::new(LogMonitor::default()))));
        let journal = tempfile::tempdir().unwrap();
        let reports = ReportQueue::with_transport(
            JournalConfig::new(journal.path().to_path_buf(), 16 * 1024 * 1024), Box::new(NoTransport), metrics.clone(),
            Arc::new(EventLog::new())
        );
        let table = BluetoothTable::new(reports, metrics);

        let near_owner = advertisement(&[0x01, 0x01], 0);
        let separated = advertisement(&[0x01, 0x00], 5);
        table.register_device_advertisement(near_owner);
        table.register_device_advertisement(separated.clone());

        let devices = table.devices.lock().unwrap();
        let device = &devices["DE:AD:BE:EF:00:01"];

        assert_eq!(devices.len(), 1);
        assert_eq!(device.last_seen, separated.timestamp);
        assert_eq!(device.service_data, separated.service_data);
        assert!(device.tags.as_ref().unwrap().contains_key("location_tracker_separated"));
        assert!(!device.tags.as_ref().unwrap().contains_key("location_tracker_near_owner"));
    }
}
