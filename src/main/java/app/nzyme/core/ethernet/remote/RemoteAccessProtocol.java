package app.nzyme.core.ethernet.remote;

import app.nzyme.core.ethernet.L4Type;
import app.nzyme.core.monitors.MonitorType;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static app.nzyme.core.ethernet.remote.RemoteAccessField.*;

/*
 * The remote access protocols that share the table remote_access_sessions. The tap reports what it read from a session
 * as attributes, and the fields here are the attributes that are stored, filtered, sorted and shown. A protocol that
 * is added here also needs its tagger in the tap and its description in the web interface (RemoteAccessProtocols.js).
 */
public enum RemoteAccessProtocol {

    TELNET("telnet", "Telnet", "Telnet", L4Type.TCP, MonitorType.ETHERNET_TELNET_SESSION, List.of(
            searchableText("banner", "Banner"),
            searchableText("login_name", "Login Name"),
            text("terminal_type", "Terminal Type"),
            number("terminal_width", "Terminal Width"),
            number("terminal_height", "Terminal Height")
    )),

    RLOGIN("rlogin", "rlogin", "Rlogin", L4Type.TCP, MonitorType.ETHERNET_RLOGIN_SESSION, List.of(
            searchableText("client_user", "Client User"),
            searchableText("server_user", "Server User"),
            text("terminal_type", "Terminal Type"),
            number("terminal_speed", "Terminal Speed")
    )),

    WINRM("winrm", "WinRM", "WinRM", L4Type.TCP, MonitorType.ETHERNET_WINRM_SESSION, List.of(
            text("path", "Path"),
            searchableText("user_agent", "User Agent"),
            text("authentication_scheme", "Authentication Scheme"),
            searchableText("user_name", "User Name"),
            searchableText("user_domain", "User Domain"),
            searchableText("workstation", "Workstation"),
            searchableText("server_name", "Server Name"),
            searchableText("server_dns_name", "Server DNS Name"),
            authentication(),
            flag("message_encryption", "Message Encryption")
    )),

    IPMI("ipmi", "IPMI", "IPMI", L4Type.UDP, MonitorType.ETHERNET_IPMI_SESSION, List.of(
            text("version", "Version"),
            searchableText("user_name", "User Name"),
            text("privilege_level", "Privilege Level"),
            text("authentication_algorithm", "Authentication Algorithm"),
            text("integrity_algorithm", "Integrity Algorithm"),
            text("confidentiality_algorithm", "Confidentiality Algorithm"),
            flag("anonymous_login_enabled", "Anonymous Login Enabled"),
            authentication(),
            text("failure_reason", "Failure Reason")
    ));

    private final String id;
    private final String title;
    private final String tag;
    private final L4Type l4Type;
    private final MonitorType monitorType;
    private final List<RemoteAccessField> fields;

    RemoteAccessProtocol(String id,
                         String title,
                         String tag,
                         L4Type l4Type,
                         MonitorType monitorType,
                         List<RemoteAccessField> fields) {
        this.id = id;
        this.title = title;
        this.tag = tag;
        this.l4Type = l4Type;
        this.monitorType = monitorType;
        this.fields = fields;
    }

    // The name in tap reports, in the table and in paths of the API.
    public String id() {
        return id;
    }

    public String title() {
        return title;
    }

    // The tag the tap gives the sessions of the protocol.
    public String tag() {
        return tag;
    }

    public L4Type l4Type() {
        return l4Type;
    }

    public MonitorType monitorType() {
        return monitorType;
    }

    public List<RemoteAccessField> fields() {
        return fields;
    }

    public Optional<RemoteAccessField> field(String name) {
        return fields.stream().filter(field -> field.name().equals(name)).findFirst();
    }

    public static Optional<RemoteAccessProtocol> ofId(String id) {
        return Arrays.stream(values()).filter(protocol -> protocol.id.equals(id)).findFirst();
    }

    public static Optional<RemoteAccessProtocol> ofMonitorType(MonitorType type) {
        return Arrays.stream(values()).filter(protocol -> protocol.monitorType == type).findFirst();
    }

}
