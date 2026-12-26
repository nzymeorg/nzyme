use std::collections::HashMap;
use serde::Serialize;

pub const MAX_DOT11_ALERTS: usize = 256;

#[derive(Serialize, Clone, Debug, PartialEq)]
pub enum AlertAttribute {
    Number(u128),
    String(String)
}

#[derive(Debug)]
pub struct Dot11Alert {
    pub alert_type: Dot11AlertType,
    pub signal_strength: i8,
    pub attributes: HashMap<String, AlertAttribute>
}

#[derive(Serialize, Clone, Debug, PartialEq)]
pub enum Dot11AlertType {
    PwnagotchiDetected
}

impl Dot11Alert {

    fn is_about_same_device(&self, other: &Dot11Alert) -> bool {
        self.alert_type == other.alert_type
            && self.attributes.get("bssid") == other.attributes.get("bssid")
            && self.attributes.get("identity") == other.attributes.get("identity")
    }

}

pub fn register_dot11_alert(alerts: &mut Vec<Dot11Alert>, alert: Dot11Alert) -> bool {
    if let Some(existing) = alerts.iter_mut().find(|existing| existing.is_about_same_device(&alert)) {
        *existing = alert;
        return true;
    }

    if alerts.len() >= MAX_DOT11_ALERTS {
        return false;
    }

    alerts.push(alert);
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    fn pwnagotchi(bssid: &str, identity: &str, uptime: u128, signal_strength: i8) -> Dot11Alert {
        let mut attributes = HashMap::new();
        attributes.insert("bssid".to_string(), AlertAttribute::String(bssid.to_string()));
        attributes.insert("identity".to_string(), AlertAttribute::String(identity.to_string()));
        attributes.insert("uptime".to_string(), AlertAttribute::Number(uptime));

        Dot11Alert { alert_type: Dot11AlertType::PwnagotchiDetected, signal_strength, attributes }
    }

    #[test]
    fn keeps_the_latest_alert_of_a_device() {
        let mut alerts = Vec::new();

        register_dot11_alert(&mut alerts, pwnagotchi("DE:AD:BE:EF:DE:AD", "a", 10, -60));
        register_dot11_alert(&mut alerts, pwnagotchi("DE:AD:BE:EF:DE:AD", "a", 11, -55));

        assert_eq!(alerts.len(), 1);
        assert_eq!(alerts[0].signal_strength, -55);
        assert_eq!(alerts[0].attributes.get("uptime"), Some(&AlertAttribute::Number(11)));
    }

    #[test]
    fn tells_devices_apart_by_bssid_and_identity() {
        let mut alerts = Vec::new();

        register_dot11_alert(&mut alerts, pwnagotchi("DE:AD:BE:EF:DE:AD", "a", 10, -60));
        register_dot11_alert(&mut alerts, pwnagotchi("DE:AD:BE:EF:DE:AD", "b", 10, -60));
        register_dot11_alert(&mut alerts, pwnagotchi("02:00:00:00:00:01", "a", 10, -60));

        assert_eq!(alerts.len(), 3);
    }

    #[test]
    fn stops_at_the_limit_and_still_updates_known_devices() {
        let mut alerts = Vec::new();

        for i in 0..MAX_DOT11_ALERTS + 50 {
            register_dot11_alert(&mut alerts, pwnagotchi("DE:AD:BE:EF:DE:AD", &i.to_string(), 10, -60));
        }
        assert_eq!(alerts.len(), MAX_DOT11_ALERTS);

        register_dot11_alert(&mut alerts, pwnagotchi("DE:AD:BE:EF:DE:AD", "0", 99, -40));
        assert_eq!(alerts.len(), MAX_DOT11_ALERTS);
        assert_eq!(alerts[0].signal_strength, -40);
        assert!(!register_dot11_alert(&mut alerts, pwnagotchi("DE:AD:BE:EF:DE:AD", "another", 10, -60)));
    }

}
