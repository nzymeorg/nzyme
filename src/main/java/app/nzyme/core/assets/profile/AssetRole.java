package app.nzyme.core.assets.profile;

import javax.annotation.Nullable;

public enum AssetRole {

    GATEWAY,
    DHCP_SERVER,
    DNS_SERVER,
    NTP_SERVER,
    NAME_RESOLUTION_RESPONDER,
    SSH_SERVER,
    VNC_SERVER,
    RDP_SERVER,
    TELNET_SERVER,
    RLOGIN_SERVER,
    WINRM_SERVER,
    IPMI_CONTROLLER,
    TLS_SERVER,
    HTTP_SERVER,
    SOCKS_SERVER,
    RTSP_SERVER,
    VPN_SERVER;

    /*
     * Only for TCP sessions, where the SYN tells which side is the server. The source of a UDP conversation is
     * the best guess of the tap, and the tags of protocols on UDP say nothing about who serves: those roles come
     * from the tables of their protocols.
     */
    @Nullable
    public static AssetRole fromTcpServerSideTag(String tag) {
        if (tag == null) {
            return null;
        }

        switch (tag) {
            case "SSH": return SSH_SERVER;
            case "VNC": return VNC_SERVER;
            case "RDP": return RDP_SERVER;
            case "Telnet": return TELNET_SERVER;
            case "Rlogin": return RLOGIN_SERVER;
            case "WinRM": return WINRM_SERVER;
            case "TLS": return TLS_SERVER;
            case "HTTP": return HTTP_SERVER;
            case "SOCKS": return SOCKS_SERVER;
            case "RTSP": return RTSP_SERVER;
            default: return null;
        }
    }

}
