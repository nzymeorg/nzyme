use std::collections::{BTreeMap, HashMap};
use std::panic::catch_unwind;
use std::sync::{Arc, Mutex};
use std::thread::sleep;
use std::time::Duration;
use anyhow::{bail, Context, Error};
use chrono::Utc;
use dbus::arg;
use dbus::arg::{RefArg, Variant};
use dbus::blocking::{Connection};
use dbus::blocking::stdintf::org_freedesktop_dbus::Properties;
use log::{debug, error, info, warn};
use crate::wireless::bluetooth::adapter::{Adapter, AdapterSelector};
use crate::wireless::bluetooth::bluetooth_device_advertisement::BluetoothDeviceAdvertisement;
use crate::wireless::bluetooth::detection::taggers::apple_findmy_tagger::APPLE_COMPANY_ID;
use crate::wireless::bluetooth::detection::taggers::google_find_hub_tagger::EDDYSTONE_SERVICE_UUID;
use crate::wireless::bluetooth::detection::taggers::location_tracker_tagger::LOCATION_ENABLED_SERVICE_UUID;
use crate::configuration::BluetoothInterface;
use crate::container::{detect_container, user_id};
use crate::messagebus::bus::Bus;
use crate::messagebus::channel_names::BluetoothChannelName;
use crate::metrics::Metrics;
use crate::to_pipeline;

pub struct Capture {
    pub metrics: Arc<Mutex<Metrics>>,
    pub bus: Arc<Bus>,
    pub configuration: BluetoothInterface
}

const DBUS_INTERFACE: &str = "org.bluez.Adapter1";
const ADAPTER_PATH_PREFIX: &str = "/org/bluez/";

const MAX_DATA_ENTRIES: usize = 16;
const MAX_DATA_LENGTH: usize = 255;

fn container_hint(error_name: Option<&str>, message: Option<&str>, user_id: Option<u32>) -> Option<String> {
    match error_name? {
        "org.freedesktop.DBus.Error.FileNotFound" => Some(
            "The tap runs in a container and reads Bluetooth through the D-Bus system bus of the host. \
                Mount /run/dbus of the host at /run/dbus.".to_string()
        ),
        "org.freedesktop.DBus.Error.NoReply" => {
            let user = match user_id {
                Some(uid) => format!("ID {}", uid),
                None => "the ID of the tap user".to_string()
            };

            Some(format!("The tap runs in a container. The D-Bus system bus of the host closes connections of \
                users that the host does not know. Create a user with {} on the host.", user))
        },
        "org.freedesktop.DBus.Error.AccessDenied" if message.is_some_and(|m| m.contains("AppArmor")) => Some(
            "The tap runs in a container. Load the AppArmor profile that comes with the container image on \
                the host and start the container with it.".to_string()
        ),
        "org.freedesktop.DBus.Error.AccessDenied" if message.is_some_and(|m| m.contains("Permission denied")) => Some(
            "The tap runs in a container and the host does not let it open its D-Bus system bus. On a host with \
                SELinux, start the container with the security option label=disable.".to_string()
        ),
        _ => None
    }
}

type ManagedObjects = HashMap<dbus::Path<'static>, HashMap<String, HashMap<String, Variant<Box<dyn RefArg>>>>>;

impl Capture {

    pub fn run(&mut self, interface_name: &str) {
        info!("Starting Bluetooth capture on [{}]", interface_name);

        let selector = match AdapterSelector::from_interface_name(interface_name) {
            Ok(selector) => selector,
            Err(e) => {
                error!("Could not start Bluetooth capture: {}", e);
                return;
            }
        };

        let mut transports = Vec::new();
        if self.configuration.bt_classic_enabled {
            transports.push(("bredr", "Bluetooth Classic"));
        }
        if self.configuration.bt_le_enabled {
            transports.push(("le", "Bluetooth LE"));
        }

        let mut adapter_name: Option<String> = None;

        loop {
            let result = catch_unwind(|| {
                let mut discovered_on = None;

                for (transport, transport_name) in &transports {
                    match self.discover_devices(interface_name, &selector, transport) {
                        Ok((adapter, devices)) => {
                            self.discovered_devices_to_pipeline(interface_name, devices);
                            discovered_on = Some(adapter);
                        },
                        Err(e) => {
                            error!("Could not discover {} devices on [{}]: {:#}",
                                transport_name, interface_name, e);
                        }
                    }
                }

                discovered_on
            });

            let discovered_on = match result {
                Ok(discovered_on) => discovered_on,
                Err(e) => {
                    match e.downcast_ref::<&str>() { Some(s) => {
                        error!("Could not discover Bluetooth devices: {}", s);
                    } _ => { match e.downcast_ref::<String>() { Some(s) => {
                        error!("Could not discover Bluetooth devices: {}", s);
                    } _ => {
                        error!("Could not discover Bluetooth devices. Panicked with an unknown type.");
                    }}}}

                    None
                }
            };

            if let Some(adapter) = &discovered_on {
                if adapter != interface_name && adapter_name.as_ref() != Some(adapter) {
                    match &adapter_name {
                        Some(previous) => info!("Bluetooth interface [{}] moved from adapter \
                            [{}] to [{}].", interface_name, previous, adapter),
                        None => info!("Bluetooth interface [{}] is adapter [{}].",
                            interface_name, adapter)
                    }
                }

                adapter_name = discovered_on.clone();
            }

            match self.metrics.lock() {
                Ok(mut metrics) => {
                    if discovered_on.is_some() {
                        metrics.update_capture(interface_name, true, None, None, false);
                    } else {
                        metrics.mark_capture_as_failed(interface_name);
                    }
                },
                Err(e) => error!("Could not acquire metrics mutex: {}", e)
            }

            /*
             * The discovery methods sleep during discovery, but we add another sleep to make sure
             * we don't empty spin in case of errors early in the discovery methods.
             */
            sleep(Duration::from_secs(1))
        }
    }

    pub fn discover_devices(&self,
                            interface_name: &str,
                            selector: &AdapterSelector,
                            transport: &str)
        -> Result<(String, HashMap<String, BluetoothDeviceAdvertisement>), Error> {

        /*
         * Using a Map to avoid unlikely case of multiple reports per discovery cycle from
         * same device.
         */
        let mut discovered: HashMap<String, BluetoothDeviceAdvertisement> = HashMap::new();

        let timeout = Duration::from_secs(self.configuration.dbus_method_call_timeout_seconds as u64);

        // Connect do D-Bus.
        let conn = Connection::new_system()
            .map_err(|e| {
                let hint = match detect_container() {
                    Some(_) => container_hint(e.name(), e.message(), user_id()),
                    None => None
                };

                match hint {
                    Some(hint) => Error::msg(format!("{}. {}", e.to_string().trim_end_matches('.'), hint)),
                    None => Error::new(e)
                }
            })
            .context("Could not establish connection to D-Bus")?;

        let adapter_name = selector.resolve(&Self::adapters(&Self::managed_objects(&conn, timeout)?))?;

        // Obtain bluez reference.
        let adapter = conn.with_proxy(
            "org.bluez",
            format!("{}{}", ADAPTER_PATH_PREFIX, adapter_name),
            timeout
        );

        // Set the adapter to not discoverable and not pairable.
        adapter.set(DBUS_INTERFACE, "Discoverable", false)
            .context("Could not set Discoverable=false on device")?;
        adapter.set(DBUS_INTERFACE, "Pairable", false)
            .context("Could not set Pairable=false on device")?;

        // Set the discovery filter to set transport to selected method.
        let mut filter = arg::PropMap::new();
        filter.insert("Transport".to_string(), Variant(Box::new(transport.to_string())));
        adapter.method_call::<(), _, _, _>(DBUS_INTERFACE, "SetDiscoveryFilter", (filter,))
            .context("Could not set discovery filter")?;

        // Start bluetooth discovery.
        adapter.method_call::<(), _, _, _>(DBUS_INTERFACE, "StartDiscovery", ())
            .context("Could not start discovery")?;

        // Sleep to allow discovery.
        sleep(Duration::from_secs(self.configuration.discovery_period_seconds as u64));

        // Access the object manager to list all devices
        let devices = Self::managed_objects(&conn, timeout)?;

        /*
         * If the adapter reset during discovery, the name can now belong to another adapter and
         * the devices below it would not be ours.
         */
        let current_adapter_name = selector.resolve(&Self::adapters(&devices))?;
        if current_adapter_name != adapter_name {
            bail!("Adapter moved from [{}] to [{}] during discovery", adapter_name, current_adapter_name);
        }

        // Iterate over all discovered devices.
        for (path, interfaces) in devices {
            if path.to_string().starts_with(&format!("{}{}/dev_", ADAPTER_PATH_PREFIX, adapter_name)) {
                // Only discovered bluetooth devices.
                if let Some(props) = interfaces.get("org.bluez.Device1") {
                    /*
                     * Is this device connected to the Bluetooth adapter we are listening on?
                     * Notify in log because this will negatively impact discovery. This is most
                     * like a bluetooth device connected to the machine this tap runs on. The user
                     * should either disconnect (and forget) the device or use another bluetooth
                     * adapter that has no devices connected.
                     */
                    if let Some(true) = Self::parse_optional_bool_prop(props, "Connected") {
                        warn!("Bluetooth adapter [{}] has a connected device. This will \
                        negatively impact discovery. Disconnected and un-pair all bluetooth \
                        devices from this machine. Device: {:?}", interface_name, props)
                    }

                    // Mandatory fields.
                    let mac = Self::parse_mandatory_string_prop(props, "Address");
                    let alias = Self::parse_mandatory_string_prop(props, "Alias");

                    // Optional fields.
                    let rssi = Self::parse_optional_i16_prop(props, "RSSI");
                    let tx_power = Self::parse_optional_i16_prop(props, "TxPower");
                    let name = Self::parse_optional_string_prop(props, "Name");
                    let class = Self::parse_optional_u32_prop(props, "Class");
                    let appearance = Self::parse_optional_u32_prop(props, "Appearance");
                    let modalias = Self::parse_optional_string_prop(props, "Modalias");
                    let uuids = Self::parse_optional_string_vector(props, "UUIDs");
                    let service_data = props.get("ServiceData").and_then(|v| Self::parse_service_data(&v.0));
                    let manufacturer_data = props.get("ManufacturerData")
                        .and_then(|v| Self::parse_manufacturer_data(&v.0));

                    discovered.insert(mac.clone(), BluetoothDeviceAdvertisement {
                        mac,
                        name,
                        rssi,
                        alias,
                        class,
                        appearance,
                        modalias,
                        tx_power,
                        manufacturer_data,
                        uuids,
                        service_data,
                        device: interface_name.to_string(),
                        transport: transport.to_string(),
                        timestamp: Utc::now(),
                    });
                }
            }
        }

        // Stop discovery
        adapter.method_call::<(), _, _, _>(DBUS_INTERFACE, "StopDiscovery", ())
            .context("Could not stop discovery")?;

        Ok((adapter_name, discovered))
    }

    fn managed_objects(conn: &Connection, timeout: Duration) -> Result<ManagedObjects, Error> {
        let obj_manager = conn.with_proxy("org.bluez", "/", timeout);

        let (objects, ): (ManagedObjects, ) =
            obj_manager.method_call("org.freedesktop.DBus.ObjectManager", "GetManagedObjects", ())
                .context("Could not fetch objects from object manager")?;

        Ok(objects)
    }

    fn adapters(objects: &ManagedObjects) -> Vec<Adapter> {
        objects.iter()
            .filter_map(|(path, interfaces)| {
                let props = interfaces.get(DBUS_INTERFACE)?;

                Some(Adapter {
                    name: path.strip_prefix(ADAPTER_PATH_PREFIX)?.to_string(),
                    address: props.get("Address")?.as_str()?.to_string()
                })
            })
            .collect()
    }

    fn discovered_devices_to_pipeline(&self,
                                      interface_name: &str,
                                      devices: HashMap<String, BluetoothDeviceAdvertisement>) {
        for device in devices.values() {
            to_pipeline!(
                BluetoothChannelName::BluetoothDevicesPipeline,
                self.bus.bluetooth_device_pipeline.sender,
                Arc::new(device.clone()),
                1024
            );

            match self.metrics.lock() {
                Ok(mut metrics) => {
                    metrics.increment_processed_bytes_total(device.estimate_struct_size());
                    metrics.update_capture(interface_name, true, None, None, true);
                },
                Err(e) => error!("Could not acquire metrics mutex: {}", e)
            }
        }
    }

    fn parse_mandatory_string_prop(props: &HashMap<String, Variant<Box<dyn RefArg>>>, name: &str)
        -> String {

        Self::parse_optional_string_prop(props, name).unwrap_or_else(|| {
            warn!("Invalid Bluetooth advertisement, not containing [{}]: {:?}", name, props);
            "Invalid".to_string()
        })
    }

    fn parse_optional_string_prop(props: &HashMap<String, Variant<Box<dyn RefArg>>>, name: &str)
                                  -> Option<String> {
        props.get(name).and_then(|v|
        v.as_str()
            .map(|val| val.to_string())
            .or_else(|| {
                warn!("Invalid Bluetooth advertisement, [{}] not a string: {:?}", name, props);
                None
            })
        )
    }

    fn parse_optional_i16_prop(props: &HashMap<String, Variant<Box<dyn RefArg>>>, name: &str)
        -> Option<i16> {
        props.get(name).and_then(|v| {
            match v.as_i64() {
                Some(val) if val <= i16::MAX as i64 => Some(val as i16),
                Some(_) => {
                    warn!("Invalid Bluetooth advertisement, [{}] value out of range for i64: {:?}", name, props);
                    None
                },
                None => {
                    warn!("Invalid Bluetooth advertisement, [{}] not u64 or not present: {:?}", name, props);
                    None
                }
            }
        })
    }

    fn parse_optional_u32_prop(props: &HashMap<String, Variant<Box<dyn RefArg>>>, name: &str)
        -> Option<u32> {
        props.get(name).and_then(|v| {
            match v.as_u64() {
                Some(val) if val <= u32::MAX as u64 => Some(val as u32),
                Some(_) => {
                    warn!("Invalid Bluetooth advertisement, [{}] value out of range for u32: {:?}", name, props);
                    None
                },
                None => {
                    warn!("Invalid Bluetooth advertisement, [{}] not u64 or not present: {:?}", name, props);
                    None
                }
            }
        })
    }

    fn parse_optional_bool_prop(props: &HashMap<String, Variant<Box<dyn RefArg>>>, name: &str)
        -> Option<bool> {

        props.get(name).and_then(|v| {
            v.0.as_any().downcast_ref::<bool>().copied().or_else(|| {
                warn!("Invalid Bluetooth advertisement, [{}] not bool: {:?}", name, props);
                None
            })
        })
    }

    fn parse_optional_string_vector(props: &HashMap<String, Variant<Box<dyn RefArg>>>, name: &str)
        -> Option<Vec<String>> {

        if let Some(v) = props.get(name) {
            match v.0.as_iter() {
                Some(iter) => {
                    let mut data = Vec::new();
                    for val in iter {
                        match val.as_str() {
                            Some(str) => {
                                data.push(str.to_string())
                            },
                            None => {
                                // Ignore non-string elements.
                                debug!("Invalid Bluetooth advertisement, [{}] includes \
                                element that is not a string: {:?}", name, props);
                            }
                        }
                    }

                    if data.is_empty() {
                        None
                    } else {
                        Some(data)
                    }
                },
                None => None
            }
        } else {
            None
        }
    }

    fn parse_manufacturer_data(dictionary: &dyn RefArg) -> Option<BTreeMap<u16, Vec<u8>>> {
        Self::parse_data_dictionary(
            dictionary,
            |key| key.as_u64().and_then(|id| u16::try_from(id).ok()),
            |id| *id == APPLE_COMPANY_ID
        )
    }

    fn parse_service_data(dictionary: &dyn RefArg) -> Option<BTreeMap<String, Vec<u8>>> {
        Self::parse_data_dictionary(
            dictionary,
            |key| key.as_str().filter(|uuid| Self::is_uuid(uuid)).map(|uuid| uuid.to_lowercase()),
            |uuid| uuid == LOCATION_ENABLED_SERVICE_UUID || uuid == EDDYSTONE_SERVICE_UUID
        )
    }

    fn is_uuid(uuid: &str) -> bool {
        uuid.len() == 36 && uuid.bytes().enumerate().all(|(position, byte)| match position {
            8 | 13 | 18 | 23 => byte == b'-',
            _ => byte.is_ascii_hexdigit()
        })
    }

    fn parse_data_dictionary<K: Ord>(dictionary: &dyn RefArg,
                                     parse_key: impl Fn(&dyn RefArg) -> Option<K>,
                                     read_by_tagger: impl Fn(&K) -> bool)
        -> Option<BTreeMap<K, Vec<u8>>> {

        // A dictionary iterates as key, value, key, value.
        let mut elements = dictionary.as_iter()?;
        let mut data = BTreeMap::new();

        while let (Some(key), Some(value)) = (elements.next(), elements.next()) {
            match (parse_key(key), Self::parse_byte_array_variant(value)) {
                (Some(key), Some(bytes)) if bytes.len() <= MAX_DATA_LENGTH => {
                    data.insert(key, bytes);
                },
                _ => debug!("Invalid Bluetooth advertisement, skipping data of key [{:?}].", key)
            }
        }

        if data.len() > MAX_DATA_ENTRIES {
            debug!("Bluetooth advertisement with [{}] data entries, keeping [{}].", data.len(), MAX_DATA_ENTRIES);

            // Entries that taggers read stay, or a sender could push them out with lower keys.
            let mut others = MAX_DATA_ENTRIES.saturating_sub(data.keys().filter(|key| read_by_tagger(key)).count());
            data.retain(|key, _| read_by_tagger(key) || {
                let keep = others > 0;
                others = others.saturating_sub(1);
                keep
            });
        }

        if data.is_empty() {
            None
        } else {
            Some(data)
        }
    }

    fn parse_byte_array_variant(variant: &dyn RefArg) -> Option<Vec<u8>> {
        variant.as_iter()?.next()?.as_iter()?
            .map(|byte| byte.as_u64().and_then(|b| u8::try_from(b).ok()))
            .collect()
    }

}

#[cfg(test)]
mod tests {
    use super::*;

    fn bytes(data: &[u8]) -> Variant<Box<dyn RefArg>> {
        Variant(Box::new(data.to_vec()))
    }

    #[test]
    fn service_data_keeps_the_bytes_of_every_uuid() {
        let mut dictionary: HashMap<String, Variant<Box<dyn RefArg>>> = HashMap::new();
        dictionary.insert("0000FEAA-0000-1000-8000-00805F9B34FB".to_string(), bytes(&[0x40, 0x01, 0x02]));
        dictionary.insert("0000fcb2-0000-1000-8000-00805f9b34fb".to_string(), bytes(&[0x01, 0x01, 0x10, 0x01]));
        dictionary.insert("0000fe2c-0000-1000-8000-00805f9b34fb".to_string(), bytes(&[]));

        let service_data = Capture::parse_service_data(&dictionary).unwrap();

        assert_eq!(service_data.len(), 3);
        assert_eq!(service_data["0000feaa-0000-1000-8000-00805f9b34fb"], vec![0x40, 0x01, 0x02]);
        assert_eq!(service_data["0000fcb2-0000-1000-8000-00805f9b34fb"], vec![0x01, 0x01, 0x10, 0x01]);
        assert_eq!(service_data["0000fe2c-0000-1000-8000-00805f9b34fb"], Vec::<u8>::new());
    }

    #[test]
    fn service_data_skips_entries_it_cannot_read() {
        let mut dictionary: HashMap<String, Variant<Box<dyn RefArg>>> = HashMap::new();
        dictionary.insert("feaa".to_string(), bytes(&[0x40]));
        dictionary.insert("0000feaa+0000-1000-8000-00805f9b34fb".to_string(), bytes(&[0x40]));
        dictionary.insert("0000fegg-0000-1000-8000-00805f9b34fb".to_string(), bytes(&[0x40]));
        dictionary.insert("0000fcb2-0000-1000-8000-00805f9b34fb".to_string(), Variant(Box::new("text".to_string())));
        dictionary.insert("0000fe2c-0000-1000-8000-00805f9b34fb".to_string(), Variant(Box::new(vec![1u16, 300u16])));
        dictionary.insert("0000fd50-0000-1000-8000-00805f9b34fb".to_string(), bytes(&[0u8; MAX_DATA_LENGTH + 1]));
        dictionary.insert("0000fcf1-0000-1000-8000-00805f9b34fb".to_string(), bytes(&[0u8; MAX_DATA_LENGTH]));

        let service_data = Capture::parse_service_data(&dictionary).unwrap();

        assert_eq!(service_data.keys().collect::<Vec<_>>(), vec!["0000fcf1-0000-1000-8000-00805f9b34fb"]);
    }

    #[test]
    fn service_data_is_none_without_readable_entries() {
        let empty: HashMap<String, Variant<Box<dyn RefArg>>> = HashMap::new();
        assert_eq!(Capture::parse_service_data(&empty), None);

        assert_eq!(Capture::parse_service_data(&vec!["0000feaa-0000-1000-8000-00805f9b34fb".to_string()]), None);
        assert_eq!(Capture::parse_service_data(&"0000feaa-0000-1000-8000-00805f9b34fb".to_string()), None);
    }

    #[test]
    fn data_is_limited_to_the_lowest_keys() {
        let mut dictionary: HashMap<u16, Variant<Box<dyn RefArg>>> = HashMap::new();
        for company_id in 0..(MAX_DATA_ENTRIES as u16 + 4) {
            dictionary.insert(company_id, bytes(&[company_id as u8]));
        }

        let manufacturer_data = Capture::parse_manufacturer_data(&dictionary).unwrap();

        assert_eq!(manufacturer_data.len(), MAX_DATA_ENTRIES);
        assert_eq!(manufacturer_data.keys().last(), Some(&(MAX_DATA_ENTRIES as u16 - 1)));
    }

    #[test]
    fn limit_keeps_the_data_that_taggers_read() {
        let mut companies: HashMap<u16, Variant<Box<dyn RefArg>>> = HashMap::new();
        companies.insert(APPLE_COMPANY_ID, bytes(&[0x12, 0x19, 0x20]));
        for company_id in 0..(MAX_DATA_ENTRIES as u16 + 4) {
            companies.insert(company_id, bytes(&[]));
        }

        let manufacturer_data = Capture::parse_manufacturer_data(&companies).unwrap();

        assert_eq!(manufacturer_data.len(), MAX_DATA_ENTRIES);
        assert_eq!(manufacturer_data[&APPLE_COMPANY_ID], vec![0x12, 0x19, 0x20]);
        assert_eq!(manufacturer_data.keys().nth(MAX_DATA_ENTRIES - 2), Some(&(MAX_DATA_ENTRIES as u16 - 2)));

        let mut services: HashMap<String, Variant<Box<dyn RefArg>>> = HashMap::new();
        services.insert(LOCATION_ENABLED_SERVICE_UUID.to_uppercase(), bytes(&[0x01, 0x00]));
        services.insert(EDDYSTONE_SERVICE_UUID.to_string(), bytes(&[0x41]));
        for service in 1..=(MAX_DATA_ENTRIES + 4) {
            services.insert(format!("{:08x}-0000-1000-8000-00805f9b34fb", service), bytes(&[]));
        }

        let service_data = Capture::parse_service_data(&services).unwrap();

        assert_eq!(service_data.len(), MAX_DATA_ENTRIES);
        assert_eq!(service_data[LOCATION_ENABLED_SERVICE_UUID], vec![0x01, 0x00]);
        assert_eq!(service_data[EDDYSTONE_SERVICE_UUID], vec![0x41]);
        assert!(service_data.contains_key("0000000e-0000-1000-8000-00805f9b34fb"));
        assert!(!service_data.contains_key("0000000f-0000-1000-8000-00805f9b34fb"));
    }

    #[test]
    fn manufacturer_data_keeps_every_company() {
        let mut dictionary: HashMap<u16, Variant<Box<dyn RefArg>>> = HashMap::new();
        dictionary.insert(6, bytes(&[0x01, 0x09, 0x20]));
        dictionary.insert(76, bytes(&[0x12, 0x19, 0x20]));

        let manufacturer_data = Capture::parse_manufacturer_data(&dictionary).unwrap();

        assert_eq!(manufacturer_data.len(), 2);
        assert_eq!(manufacturer_data[&6], vec![0x01, 0x09, 0x20]);
        assert_eq!(manufacturer_data[&76], vec![0x12, 0x19, 0x20]);
    }

    #[test]
    fn manufacturer_data_skips_keys_that_are_no_company_id() {
        let mut dictionary: HashMap<u32, Variant<Box<dyn RefArg>>> = HashMap::new();
        dictionary.insert(70000, bytes(&[0x01]));
        assert_eq!(Capture::parse_manufacturer_data(&dictionary), None);
    }

    #[test]
    fn container_hint_names_what_the_host_is_missing() {
        let socket = container_hint(Some("org.freedesktop.DBus.Error.FileNotFound"), None, Some(10002)).unwrap();
        assert!(socket.contains("Mount /run/dbus"));

        let user = container_hint(Some("org.freedesktop.DBus.Error.NoReply"), None, Some(10002)).unwrap();
        assert!(user.contains("Create a user with ID 10002 on the host."));

        let apparmor = container_hint(Some("org.freedesktop.DBus.Error.AccessDenied"),
            Some("An AppArmor policy prevents this sender from sending this message"), Some(10002)).unwrap();
        assert!(apparmor.contains("AppArmor profile"));

        let selinux = container_hint(Some("org.freedesktop.DBus.Error.AccessDenied"),
            Some("Failed to connect to socket /run/dbus/system_bus_socket: Permission denied"), Some(10002)).unwrap();
        assert!(selinux.contains("label=disable"));
    }

    #[test]
    fn container_hint_stays_silent_on_other_errors() {
        assert_eq!(container_hint(None, None, Some(10002)), None);
        assert_eq!(container_hint(Some("org.freedesktop.DBus.Error.AccessDenied"), Some("Rejected send message"), None), None);
        assert_eq!(container_hint(Some("org.freedesktop.DBus.Error.ServiceUnknown"), None, None), None);
    }
}
