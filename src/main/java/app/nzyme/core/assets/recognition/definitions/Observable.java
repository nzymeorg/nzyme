package app.nzyme.core.assets.recognition.definitions;

import app.nzyme.core.assets.profile.AssetAttributeDimension;
import jakarta.annotation.Nullable;

import java.util.Optional;

public enum Observable {

    MAC_PREFIX("mac_prefix", "MAC address", null, false),
    OUI_VENDOR("oui_vendor", "Hardware vendor", null, false),
    HOSTNAME("hostname", "Hostname", null, false),

    DHCP_VENDOR_CLASS("dhcp_vendor_class", "DHCP vendor class", AssetAttributeDimension.DHCP_VENDOR_CLASS, false),
    DHCP_PARAMETER_REQUEST_LIST("dhcp_parameter_request_list", "DHCP parameter request list",
            AssetAttributeDimension.DHCP_PARAMETER_REQUEST_LIST, false),
    DHCP_FINGERPRINT("dhcp_fingerprint", "DHCP fingerprint", AssetAttributeDimension.DHCP_FINGERPRINT, false),
    DHCP6_FINGERPRINT("dhcp6_fingerprint", "DHCPv6 fingerprint", AssetAttributeDimension.DHCP6_FINGERPRINT, false),

    TCP_STACK("tcp_stack", "TCP stack", AssetAttributeDimension.TCP_STACK, false),
    TCP_FINGERPRINT("tcp_fingerprint", "TCP fingerprint", AssetAttributeDimension.TCP_FINGERPRINT, false),
    TCP_SIGNATURE("tcp_signature", "TCP signature", AssetAttributeDimension.TCP_SIGNATURE, false),
    TCP_SERVER_FINGERPRINT("tcp_server_fingerprint", "TCP server fingerprint",
            AssetAttributeDimension.TCP_SERVER_FINGERPRINT, false),
    TCP_TIMESTAMP_RATE("tcp_timestamp_rate", "TCP timestamp rate", AssetAttributeDimension.TCP_TIMESTAMP_RATE, false),
    IP_ID_BEHAVIOR("ip_id_behavior", "IP ID behavior", AssetAttributeDimension.IP_ID_BEHAVIOR, false),
    SOURCE_PORT_RANGE("source_port_range", "Source port range", AssetAttributeDimension.SOURCE_PORT_RANGE, false),

    JA4("ja4", "JA4 fingerprint", AssetAttributeDimension.JA4, true),
    NTP_CLIENT_VERSION("ntp_client_version", "NTP client version", AssetAttributeDimension.NTP_CLIENT_VERSION, true),
    CLIENT_PROTOCOL("client_protocol", "Protocol used as client", AssetAttributeDimension.PROTOCOL_CLIENT, true),
    DOMAIN("domain", "Contacted domain", AssetAttributeDimension.WATCHED_DOMAIN, true),
    SSH_CLIENT_SOFTWARE("ssh_client_software", "SSH client software",
            AssetAttributeDimension.SSH_CLIENT_SOFTWARE, true),

    ROLE("role", "Role", AssetAttributeDimension.ROLE, false),
    INBOUND_PORT("inbound_port", "Inbound port", AssetAttributeDimension.INBOUND_PORT, true),
    INBOUND_PROTOCOL("inbound_protocol", "Protocol served", AssetAttributeDimension.PROTOCOL_SERVER, true),
    SSH_SERVER_SOFTWARE("ssh_server_software", "SSH server software",
            AssetAttributeDimension.SSH_SERVER_SOFTWARE, false),
    RTSP_SERVER("rtsp_server", "RTSP server", AssetAttributeDimension.RTSP_SERVER, false),
    TLS_CERTIFICATE_SUBJECT("tls_certificate_subject", "Subject of served TLS certificate",
            AssetAttributeDimension.TLS_CERTIFICATE_SUBJECT, false),

    MDNS_SERVICE("mdns_service", "mDNS service", AssetAttributeDimension.MDNS_SERVICE, true),
    MDNS_INSTANCE("mdns_instance", "mDNS service instance", null, true),
    MDNS_TXT("mdns_txt", "mDNS TXT record", null, true),
    MDNS_HOST("mdns_host", "mDNS host name", null, true);

    private final String key;
    private final String title;
    @Nullable
    private final AssetAttributeDimension dimension;
    private final boolean forwarded;

    Observable(String key, String title, @Nullable AssetAttributeDimension dimension, boolean forwarded) {
        this.key = key;
        this.title = title;
        this.dimension = dimension;
        this.forwarded = forwarded;
    }

    public String key() {
        return key;
    }

    public String title() {
        return title;
    }

    @Nullable
    public AssetAttributeDimension dimension() {
        return dimension;
    }

    public boolean forwarded() {
        return forwarded;
    }

    public static Optional<Observable> ofKey(@Nullable String key) {
        for (Observable o : values()) {
            if (o.key.equals(key)) {
                return Optional.of(o);
            }
        }

        return Optional.empty();
    }

}
