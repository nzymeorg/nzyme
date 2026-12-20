package app.nzyme.core.detection.alerts;

import app.nzyme.plugin.Subsystem;

public enum DetectionType {

    // Assets.
    ASSETS_NEW("New asset detected", Subsystem.ETHERNET),
    ASSETS_DHCP_FINGERPRINT_NEW("Asset is presenting a new DHCP fingerprint", Subsystem.ETHERNET),
    ASSETS_MAC_DUPLICATE("Multiple devices behind one MAC address", Subsystem.ETHERNET),
    ASSETS_IDENTITY_CHANGED("Asset identity changed", Subsystem.ETHERNET),
    ASSETS_MAC_CHANGED("Asset moved to a new MAC address", Subsystem.ETHERNET),
    ASSETS_VAMPIRE("Vampire detected", Subsystem.ETHERNET),

    BEACON_NEW("New beacon detected", Subsystem.ETHERNET),
    BEACON_NEW_SOURCE("New device joined a known beacon", Subsystem.ETHERNET),
    BEACON_ACTIVITY_SUSPICIOUS("Activity on beacon classified as suspicious", Subsystem.ETHERNET),
    BEACON_ACTIVITY_MALICIOUS("Activity on beacon classified as malicious", Subsystem.ETHERNET),

    RECON_SCAN_NEW("Network scan detected", Subsystem.ETHERNET),
    RECON_FINGERPRINTING_NEW("OS fingerprinting detected", Subsystem.ETHERNET),

    SPOOFING_ARP_NEW("ARP poisoning detected", Subsystem.ETHERNET),
    SPOOFING_NDP_NEW("NDP spoofing detected", Subsystem.ETHERNET),
    SPOOFING_DHCP_ROGUE_SERVER("Rogue DHCP server detected", Subsystem.ETHERNET),
    SPOOFING_DHCP_PARAMETERS_CHANGED("DHCP server handing out changed configuration", Subsystem.ETHERNET),
    SPOOFING_RA_ROGUE_ROUTER("Rogue IPv6 router detected", Subsystem.ETHERNET),
    SPOOFING_RA_PARAMETERS_CHANGED("IPv6 router advertising changed configuration", Subsystem.ETHERNET),
    SPOOFING_NAME_RESOLUTION_POISONING("Name resolution poisoning detected", Subsystem.ETHERNET),
    SPOOFING_DNS_NEW("DNS spoofing detected", Subsystem.ETHERNET),
    DNS_TUNNEL("DNS tunnel detected", Subsystem.ETHERNET),

    ICMP_REDIRECT("ICMP redirect detected", Subsystem.ETHERNET),
    ICMP_TRACEROUTE("Traceroute detected", Subsystem.ETHERNET),
    ICMP_TUNNEL("ICMP tunnel detected", Subsystem.ETHERNET),
    SEGMENTATION_POLICY_CROSSED("Connection across a segmentation policy", Subsystem.ETHERNET),
    SEGMENTATION_POLICY_ATTEMPT("Connection attempt across a segmentation policy", Subsystem.ETHERNET),

    PORTAL_INTEGRITY_PORTAL_MISSING("Expected captive portal not presented", Subsystem.ETHERNET),
    PORTAL_INTEGRITY_PORTAL_UNEXPECTED("Unexpected captive portal presented", Subsystem.ETHERNET),
    PORTAL_INTEGRITY_PORTAL_WRONG("Wrong captive portal presented", Subsystem.ETHERNET),
    PORTAL_INTEGRITY_REQUEST_FAILED("Captive portal probe request failed", Subsystem.ETHERNET),
    PORTAL_INTEGRITY_PROBE_SILENT("Captive portal probe stopped reporting", Subsystem.ETHERNET),

    // Monitors.
    MONITOR_TRIGGERED_ETHERNET("Ethernet Monitor triggered", Subsystem.ETHERNET),
    MONITOR_TRIGGERED_DOT11("WiFi Monitor triggered", Subsystem.DOT11),
    MONITOR_TRIGGERED_BLUETOOTH("Bluetooth Monitor triggered", Subsystem.BLUETOOTH),

    // Dot11 Monitoring alerts.
    DOT11_MONITOR_BSSID("WiFi Network Monitor: Unexpected BSSID detected", Subsystem.DOT11),
    DOT11_MONITOR_CHANNEL("WiFi Network Monitor: Unexpected channel usage detected", Subsystem.DOT11),
    DOT11_MONITOR_SECURITY_SUITE("WiFi Network Monitor: Unexpected security suite configuration detected", Subsystem.DOT11),
    DOT11_MONITOR_FINGERPRINT("WiFi Network Monitor: Unexpected BSSID fingerprint detected", Subsystem.DOT11),
    DOT11_MONITOR_SIGNAL_TRACK("WiFi Network Monitor: Multiple BSSID signal tracks detected", Subsystem.DOT11),
    DOT11_MONITOR_DISCO_ANOMALIES("WiFi Network Monitor: Disconnection Event Anomalies detected", Subsystem.DOT11),
    DOT11_MONITOR_CHANNEL_SWITCH_ANOMALIES("WiFi Network Monitor: Channel Switch Announcement Anomalies detected", Subsystem.DOT11),
    DOT11_MONITOR_MULTIPLE_CHANNELS("WiFi Network Monitor: BSSID on multiple channels at once", Subsystem.DOT11),
    DOT11_MONITOR_COUNTRY("WiFi Network Monitor: Unexpected country code detected", Subsystem.DOT11),
    DOT11_MONITOR_SIMILAR_LOOKING_SSID("WiFi Network Monitor: SSID with a similar name to the monitored SSID detected", Subsystem.DOT11),
    DOT11_MONITOR_SSID_SUBSTRING("WiFi Network Monitor: SSID includes a forbidden substring", Subsystem.DOT11),

    // Other Dot11 alerts.
    DOT11_CHANNEL_SWITCH_ANOMALIES("Channel Switch Announcement Anomalies detected", Subsystem.DOT11),
    DOT11_ADVERTISEMENT_ANOMALIES("WiFi advertisement anomalies detected", Subsystem.DOT11),
    DOT11_BANDIT_CONTACT("WiFi Bandit detected", Subsystem.DOT11),
    DOT11_PROBEREQ("Monitored probe request detected", Subsystem.DOT11),
    DOT11_UNAPPROVED_SSID("Unapproved SSID detected", Subsystem.DOT11),
    DOT11_UNAPPROVED_HIDDEN_ACCESS_POINT("Unapproved hidden access point detected", Subsystem.DOT11),
    DOT11_UNAPPROVED_CLIENT("Unapproved WiFi Client detected", Subsystem.DOT11),

    // UAV alerts.
    UAV_DETECTED_CLASSIFICATION_UNKNOWN("UAV with unknown classification detected", Subsystem.UAV),
    UAV_DETECTED_CLASSIFICATION_FRIENDLY("UAV with friendly classification detected", Subsystem.UAV),
    UAV_DETECTED_CLASSIFICATION_NEUTRAL("UAV with neutral classification detected", Subsystem.UAV),
    UAV_DETECTED_CLASSIFICATION_HOSTILE("UAV with hostile classification detected", Subsystem.UAV),

    // Environmental monitoring.
    ENVIRONMENTAL_SEVERE_ALERT("Severe environmental/weather monitoring alert received", Subsystem.GENERIC),

    // Wildcard subscription.
    WILDCARD("Subscribed to all detection alerts. (Wildcard)", Subsystem.GENERIC);

    private final String title;
    private final Subsystem subsystem;

    DetectionType(String title, Subsystem subsystem) {
        this.title = title;
        this.subsystem = subsystem;
    }

    public String getTitle() {
        return title;
    }

    public Subsystem getSubsystem() {
        return subsystem;
    }

}
